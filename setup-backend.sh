#!/usr/bin/env bash
# =============================================================================
# setup-backend.sh  -  Athara backend (Rust): setup + verification
#
# Run inside: Termux -> proot-distro login ubuntu   (or any Linux box)
# Usage:      bash setup-backend.sh [PROJECT_DIR]
# Options (environment variables):
#   PORT=8080                  port the server will use
#   PUBLIC_BASE_URL=...        default http://127.0.0.1:$PORT. Used only when a new backend/.env is created.
#   RUN_TESTS=1                run `cargo test` (0 = skip). Integration tests use DATABASE_URL_TEST.
#   DATABASE_URL_TEST=...      real PostgreSQL database for the integration tests. The database NAME MUST END IN
#                              "_test". Default: DATABASE_URL with "_test" appended to the database name
#                              (created if missing, needs the CREATEDB right that setup-postgres.sh grants).
#   SKIP_INSTALL=1             never install anything (no rustup); fail if cargo is missing
#   RECREATE_BUILD=1           run `cargo clean` first
#   JOBS=N                     cargo build jobs (default: half the CPUs, min 1; phones run out of RAM otherwise)
#   FEATURES=heif              extra cargo features (HEIC/HEIF/AVIF needs libheif >= 1.17)
#
# Stages (each is numbered in the log):
#   1 preflight   2 Rust toolchain   3 release build   4 cargo test   5 backend/.env
#   6 live server + end-to-end smoke test on a temporary database   7 state file
# PostgreSQL must already be running (bash setup-postgres.sh); it is NOT installed by this script.
# Result: a release binary + state file for run-backend.sh.
#
# Log: <project>/athara-logs/setup-<time>.log. [PASS]/[WARN]/[FAIL]/[INFO]/[FACT] lines, "$ cmd (rc=N)" transcripts
# with output after "| ". The log ends with "##[RESULT]" and "##[END]". No ##[END] = script was killed.
# Exit codes: 0 ready | 10 ready but cargo test has failures | 1 setup failed
# =============================================================================
set -o pipefail
SCRIPT_VERSION="2.0.0-rust"

PROJECT_DIR="${PROJECT_DIR:-${1:-}}"
PORT="${PORT:-8080}"
PUBLIC_BASE_URL_OPT="${PUBLIC_BASE_URL:-http://127.0.0.1:${PORT}}"
RUN_TESTS="${RUN_TESTS:-1}"
RECREATE_BUILD="${RECREATE_BUILD:-0}"
SKIP_INSTALL="${SKIP_INSTALL:-0}"
FEATURES="${FEATURES:-}"
NCPU="$(nproc 2>/dev/null || echo 2)"
JOBS="${JOBS:-$(( NCPU / 2 > 0 ? NCPU / 2 : 1 ))}"
MIN_RUST="1.80"                      # rust-version in Cargo.toml
TS="$(date +%Y%m%d-%H%M%S 2>/dev/null || echo now)"

# ---- sanitise the environment (log shows what was removed) --------------------
ORIG_PATH="$PATH"
export PATH="$HOME/.cargo/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
REMOVED_VARS=""
for v in RUSTFLAGS CARGO_BUILD_TARGET CARGO_TARGET_DIR RUSTC_WRAPPER RUST_LOG DATABASE_URL_TEST_UNUSED; do
  [ -n "${!v:-}" ] && { REMOVED_VARS="$REMOVED_VARS $v"; unset "$v"; }
done
export CARGO_TERM_COLOR=never CARGO_INCREMENTAL=0

# ---- project detection (silent; needed to place the log) ----------------------
PROJ=""
if [ -n "$PROJECT_DIR" ] && [ -f "$PROJECT_DIR/backend/Cargo.toml" ]; then PROJ="$(cd "$PROJECT_DIR" && pwd)"; fi
if [ -z "$PROJ" ]; then
  for base in "$PWD" "$PWD/.." "$HOME" /root /home /opt /srv; do
    [ -d "$base" ] || continue
    hit="$(timeout 20 find "$base" -maxdepth 4 -path '*/backend/Cargo.toml' -not -path '*/target/*' -print -quit 2>/dev/null)"
    [ -n "$hit" ] && { PROJ="$(cd "${hit%/backend/Cargo.toml}" && pwd)"; break; }
  done
fi
LOG_DIR="${LOG_DIR:-${PROJ:-$PWD}/athara-logs}"
mkdir -p "$LOG_DIR" 2>/dev/null || LOG_DIR="/tmp"
LOG="$LOG_DIR/setup-$TS.log"
: > "$LOG" || { echo "cannot write $LOG" >&2; exit 1; }

TMPD="$(mktemp -d 2>/dev/null || echo "/tmp/athara-setup-$$")"; mkdir -p "$TMPD"
SPID=""; PASS=0; WARN=0; FAIL=0; RESULTS=(); STAGE="0"; RUN_OUT=""; RUN_RC=0; TESTS_FAILED=0
FINAL_RC=0; SMOKE_DB=""; TEST_DB_CREATED=""

emit()  { printf '%s\n' "$*" | tee -a "$LOG"; }
blk()   { sed 's/^/    | /' | tee -a "$LOG"; }
fact()  { emit "[FACT] $1=$2"; }
stage() { STAGE="$1"; emit ""; emit "##[STAGE $1] $2"; }
rec() {
  local s="$1" id="$2"; shift 2
  case "$s" in PASS) PASS=$((PASS+1));; WARN) WARN=$((WARN+1));; FAIL) FAIL=$((FAIL+1));; esac
  RESULTS+=("$s|stage$STAGE|$id|$*"); emit "[$s] $id: $*"
}
have()  { command -v "$1" >/dev/null 2>&1; }
ver_ge(){ [ "$(printf '%s\n%s\n' "$2" "$1" | sort -V | head -n1)" = "$2" ]; }
redact(){ sed -E 's#(://[^:/@]*:)[^@]*@#\1***@#'; }
run() {   # run TIMEOUT cmd...  (RUN_MAX = max lines shown; head+tail kept)
  local t="$1"; shift; local s e n max="${RUN_MAX:-40}"
  s=$(date +%s)
  if have timeout; then RUN_OUT="$(timeout "$t" "$@" 2>&1)"; RUN_RC=$?; else RUN_OUT="$("$@" 2>&1)"; RUN_RC=$?; fi
  e=$(date +%s); emit "  \$ $* (rc=$RUN_RC, $((e-s))s)"
  if [ -n "$RUN_OUT" ]; then
    n=$(printf '%s\n' "$RUN_OUT" | wc -l)
    if [ "$n" -gt "$max" ]; then
      { printf '%s\n' "$RUN_OUT" | head -n 10; echo "... ($((n-max)) lines omitted) ..."; printf '%s\n' "$RUN_OUT" | tail -n $((max-10)); } | blk
    else printf '%s\n' "$RUN_OUT" | blk; fi
  fi
  [ "$RUN_RC" -eq 124 ] && emit "  (!) TIMED OUT after ${t}s"
  return 0
}
summary_and_exit() {
  FINAL_RC="$1"
  emit ""; emit "##[SUMMARY] PASS=$PASS WARN=$WARN FAIL=$FAIL"
  for r in "${RESULTS[@]}"; do case "$r" in FAIL*|WARN*) emit "  $r";; esac; done
  exit "$FINAL_RC"
}
fatal() {  # fatal "short reason" "what to do"
  rec FAIL "stage${STAGE}_fatal" "$1"
  emit "##[RESULT] FAILED at stage $STAGE"
  [ -n "${2:-}" ] && emit "WHAT TO TRY: $2"
  emit "Send me this log: $LOG"
  summary_and_exit 1
}

# ---- PostgreSQL helpers (psql only; no Python) --------------------------------
pg_norm() { printf '%s' "$1" | sed -E 's#^postgresql\+[a-z0-9]+://#postgresql://#; s#^postgres://#postgresql://#'; }
pg_dbname() { pg_norm "$1" | sed -E 's#^[^/]*//[^/]*/([^?]*).*#\1#'; }
pg_with_db() { pg_norm "$1" | sed -E "s#^([^/]*//[^/]*/)[^?]*#\1$2#"; }   # swap the database name
pg_ok() { have psql && psql "$(pg_norm "$1")" -Atqc 'SELECT 1' >/dev/null 2>&1; }
pg_exec() { psql "$(pg_with_db "$1" postgres)" -v ON_ERROR_STOP=1 -Atqc "$2" 2>&1; }
cleanup() {
  [ -n "$SPID" ] && kill "$SPID" 2>/dev/null && wait "$SPID" 2>/dev/null
  [ -n "$SMOKE_DB" ] && [ -n "${DATABASE_URL:-}" ] && pg_exec "$DATABASE_URL" "DROP DATABASE IF EXISTS \"$SMOKE_DB\" WITH (FORCE)" >/dev/null 2>&1
  rm -rf "$TMPD" 2>/dev/null
  emit "##[END] script finished rc=$FINAL_RC (log: $LOG)"
}
trap cleanup EXIT
trap 'FINAL_RC=130; emit "##[INTERRUPTED] by user/signal at stage $STAGE"; exit 130' INT TERM

emit "Athara backend (Rust) setup v$SCRIPT_VERSION  -  $(date -u +%FT%TZ)"
emit "Log: $LOG"
fact original_PATH "$ORIG_PATH"
fact clean_PATH "$PATH"
fact removed_env_vars "${REMOVED_VARS:-none}"
fact options "PORT=$PORT PUBLIC_BASE_URL=$PUBLIC_BASE_URL_OPT RUN_TESTS=$RUN_TESTS SKIP_INSTALL=$SKIP_INSTALL RECREATE_BUILD=$RECREATE_BUILD JOBS=$JOBS FEATURES=${FEATURES:-none}"

# =============================================================================
stage 1 "PREFLIGHT"
# =============================================================================
fact arch "$(uname -m)"; fact os "$(. /etc/os-release 2>/dev/null; echo "$PRETTY_NAME")"; fact cpus "$NCPU"
[ -n "$PROJ" ] || fatal "backend/Cargo.toml not found" "run:  bash $0 /path/to/project   (folder containing backend/)"
BACK="$PROJ/backend"; fact project_dir "$PROJ"
for f in Cargo.toml src/main.rs src/lib.rs scripts/smoke.sh; do
  [ -f "$BACK/$f" ] && rec PASS "file_$(basename "$f")" "backend/$f" || rec FAIL "file_$(basename "$f")" "backend/$f missing"
done
[ "$FAIL" -gt 0 ] && fatal "required backend files are missing" "re-extract the project zip"
DF_MB="$(df -Pm "$BACK" | awk 'NR==2{print $4}')"; fact disk_free_mb "$DF_MB"
# A release build needs ~1.5 GB for target/; the Rust toolchain itself ~1 GB.
if   [ "${DF_MB:-0}" -lt 2000 ]; then fatal "only ${DF_MB} MB free; a Rust build needs ~2 GB (toolchain + target/)" "free space (apt clean, ~/.cache, ~/.gradle, old target/ folders) and rerun"
elif [ "${DF_MB:-0}" -lt 4000 ]; then rec WARN disk "only ${DF_MB} MB free: enough for the build, but tight"
else rec PASS disk "${DF_MB} MB free"; fi
MEM_AV="$(awk '/^MemAvailable:/{printf "%d",$2/1024}' /proc/meminfo)"; fact mem_available_mb "$MEM_AV"
if   [ "${MEM_AV:-0}" -lt 1000 ]; then rec WARN memory "only ${MEM_AV} MB RAM available: linking can be killed by Android. JOBS=1 is used; close other apps"; JOBS=1
else rec PASS memory "${MEM_AV} MB available"; fi
for t in curl tar; do have $t && rec PASS "tool_$t" "$(command -v $t)" || fatal "$t is missing" "apt install -y $t"; done
# Rust needs a C compiler/linker (ring, libc glue). Check early: the error from cargo is cryptic.
if have cc || have gcc || have clang; then rec PASS tool_cc "$(command -v cc || command -v gcc || command -v clang)"
else fatal "no C compiler/linker (cc)" "apt install -y build-essential"; fi
have psql && rec PASS tool_psql "$(command -v psql)" || rec WARN tool_psql "psql missing: the temporary smoke-test database and DATABASE_URL_TEST cannot be created automatically (apt install -y postgresql-client)"
# network: crates.io index (only what setup needs)
CODE="$(curl -sS -o /dev/null -L -w '%{http_code}' --max-time 20 https://index.crates.io/config.json 2>&1 | tr "\n" " ")"
case "$CODE" in 2*|3*) rec PASS net_crates "crates.io reachable (HTTP $CODE)";; *) [ "$SKIP_INSTALL" = 1 ] && rec WARN net_crates "crates.io not reachable ($CODE)" || rec WARN net_crates "crates.io not reachable ($CODE): the build only works if dependencies are already in ~/.cargo";; esac
LAN_IP="$(ip -4 route get 203.0.113.1 2>/dev/null | sed -n 's/.* src \([0-9.]*\).*/\1/p' | head -n1)"
[ -z "$LAN_IP" ] && LAN_IP="$(hostname -I 2>/dev/null | awk '{print $1}')"
LAN_IF="$(ip -4 -o addr show 2>/dev/null | awk -v ip="$LAN_IP" '$0 ~ ip"/" {print $2}' | head -n1)"
fact lan_ip "${LAN_IP:-none} (interface ${LAN_IF:-unknown})"
case "$LAN_IF" in
  ccmni*|rmnet*|v4-rmnet*|ppp*) rec INFO lan_kind "interface $LAN_IF is MOBILE DATA: other devices cannot reach $LAN_IP. App on the same phone must use 127.0.0.1";;
  wlan*|eth*) rec INFO lan_kind "interface $LAN_IF is Wi-Fi: other devices on the same Wi-Fi can use http://$LAN_IP:$PORT";;
esac

# =============================================================================
stage 2 "RUST TOOLCHAIN"
# =============================================================================
CARGO="$(command -v cargo 2>/dev/null)"
if [ -z "$CARGO" ] && [ "$SKIP_INSTALL" != 1 ]; then
  emit "   cargo not found: installing the minimal stable toolchain with rustup (~1 GB, a few minutes) ..."
  RUN_MAX=30 run 900 bash -c 'curl --proto "=https" --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y --profile minimal --default-toolchain stable'
  [ "$RUN_RC" -ne 0 ] && fatal "rustup install failed" "check the network, or install Rust yourself (https://rustup.rs) and rerun"
  export PATH="$HOME/.cargo/bin:$PATH"; CARGO="$(command -v cargo 2>/dev/null)"
fi
[ -n "$CARGO" ] || fatal "cargo not found" "install Rust (https://rustup.rs) or rerun without SKIP_INSTALL=1"
RUSTC_V="$(rustc --version 2>/dev/null | awk '{print $2}')"; fact cargo "$CARGO"; fact rustc "$RUSTC_V"
if ! ver_ge "${RUSTC_V:-0}" "$MIN_RUST"; then
  if [ "$SKIP_INSTALL" != 1 ] && have rustup; then
    RUN_MAX=20 run 900 rustup update stable; RUSTC_V="$(rustc --version 2>/dev/null | awk '{print $2}')"; fact rustc_after_update "$RUSTC_V"
  fi
  ver_ge "${RUSTC_V:-0}" "$MIN_RUST" || fatal "rustc $RUSTC_V is older than $MIN_RUST (Cargo.toml rust-version)" "rustup update stable"
fi
rec PASS toolchain "rustc $RUSTC_V, $(cargo --version | awk '{print $2}')"
case "$FEATURES" in *heif*) have pkg-config && pkg-config --atleast-version=1.17 libheif 2>/dev/null && rec PASS libheif "libheif $(pkg-config --modversion libheif)" || fatal "FEATURES=heif needs libheif >= 1.17" "apt install -y libheif-dev pkg-config clang   (Ubuntu 24.04 or newer)";; esac

# =============================================================================
stage 3 "RELEASE BUILD"
# =============================================================================
[ "$RECREATE_BUILD" = 1 ] && { RUN_MAX=5 run 300 env -C "$BACK" cargo clean; }
BIN="$BACK/target/release/backend-rust"
FEAT_ARGS=(); [ -n "$FEATURES" ] && FEAT_ARGS=(--features "$FEATURES")
emit "   building (first build downloads and compiles ~200 crates: 5-30 minutes on a phone) ..."
RUN_MAX=60 run 5400 env -C "$BACK" cargo build --release --jobs "$JOBS" "${FEAT_ARGS[@]}"
if [ "$RUN_RC" -ne 0 ]; then
  grep -qiE 'killed|signal: 9|out of memory' <<<"$RUN_OUT" && emit "[DIAG] the compiler was killed for memory: JOBS=1 bash $0, close other apps, or add swap"
  grep -qiE 'linker .cc. not found|cc: not found' <<<"$RUN_OUT" && emit "[DIAG] apt install -y build-essential"
  grep -qiE 'failed to get|network|couldn.t resolve|spurious' <<<"$RUN_OUT" && emit "[DIAG] network problem while fetching crates: check Wi-Fi/DNS and rerun"
  rec FAIL build "cargo build --release failed (rc=$RUN_RC); error above"; fatal "the backend does not compile" "send me this log: it contains the compiler output"
fi
[ -x "$BIN" ] && rec PASS build "$BIN ($(du -h "$BIN" | cut -f1))" || fatal "build finished but $BIN is missing" "send me this log"
[ -f "$BACK/Cargo.lock" ] && rec INFO cargo_lock "Cargo.lock present: commit it so builds are reproducible" || rec WARN cargo_lock "no Cargo.lock was produced"

# =============================================================================
stage 4 "CARGO TEST (backend code check)"
# =============================================================================
# Unit tests need no database. Integration tests (tests/*.rs) use DATABASE_URL_TEST, a REAL PostgreSQL database whose
# name ends in _test (they truncate/recreate tables, so they refuse any other name).
# MinIO settings from setup-minio.sh (the integration and smoke tests need them too)
[ -f "$PROJ/.athara-minio" ] && { set -a; . "$PROJ/.athara-minio"; set +a; }
PG_SAVED=""; [ -f "$PROJ/.athara-pg" ] && PG_SAVED="$(sed -n 's/^DATABASE_URL=//p' "$PROJ/.athara-pg" | head -n1)"
if [ "$RUN_TESTS" = 1 ]; then
  BASE_URL="${DATABASE_URL:-$PG_SAVED}"; [ -z "$BASE_URL" ] && BASE_URL="postgresql://app:app@127.0.0.1:5432/app"
  TEST_URL="${DATABASE_URL_TEST:-}"
  if [ -z "$TEST_URL" ]; then
    n="$(pg_dbname "$BASE_URL")"; case "$n" in *_test) :;; *) n="${n}_test";; esac
    TEST_URL="$(pg_with_db "$BASE_URL" "$n")"
  fi
  TN="$(pg_dbname "$TEST_URL")"
  case "$TN" in
    *_test) :;;
    *) rec WARN test_db "refusing DATABASE_URL_TEST: database name '$TN' must end in _test. Integration tests are skipped"; TEST_URL="";;
  esac
  if [ -n "$TEST_URL" ] && have psql; then
    if ! pg_ok "$TEST_URL"; then
      OUT="$(pg_exec "$BASE_URL" "CREATE DATABASE \"$TN\"")" && { rec PASS test_db "created test database $TN"; TEST_DB_CREATED=1; } \
        || { rec WARN test_db "cannot create $TN: $(printf '%s' "$OUT" | tail -n1 | cut -c1-160). Integration tests are skipped"; TEST_URL=""; }
    else rec PASS test_db "test database $TN reachable"; fi
  elif [ -n "$TEST_URL" ]; then rec WARN test_db "psql missing: integration tests skipped"; TEST_URL=""; fi
  fact DATABASE_URL_TEST "$(printf '%s' "${TEST_URL:-<unset: integration tests skipped>}" | redact)"
  # --test-threads=1 is not forced: integration tests are expected to isolate themselves per test.
  RUN_MAX=200 run 3000 env -C "$BACK" ${TEST_URL:+DATABASE_URL_TEST="$TEST_URL"} cargo test --release --jobs "$JOBS" "${FEAT_ARGS[@]}"
  SUMLINE="$(grep -E '^test result:' <<<"$RUN_OUT" | awk '{p+=$4; f+=$6} END{printf "%d passed, %d failed", p, f}')"; fact cargo_test_summary "$SUMLINE"
  if [ "$RUN_RC" -eq 0 ]; then rec PASS cargo_test "$SUMLINE"
  elif [ "$RUN_RC" -eq 124 ]; then TESTS_FAILED=1; rec WARN cargo_test "cargo test did not finish in 3000s; setup continues"
  else TESTS_FAILED=1; rec WARN cargo_test "cargo test rc=$RUN_RC: $SUMLINE (failing tests are listed above; setup continues)"; fi
else rec INFO cargo_test "skipped (RUN_TESTS=0)"; fi

# =============================================================================
stage 5 "CONFIG FILE backend/.env"
# =============================================================================
ENV_FILE="$BACK/.env"
PG_URL_DEFAULT="postgresql://app:app@127.0.0.1:5432/app"
[ -n "$PG_SAVED" ] && PG_URL_DEFAULT="$PG_SAVED"
newsecret() { if have openssl; then openssl rand -base64 48 | tr '+/' '-_' | tr -d '=\n'; else head -c 48 /dev/urandom | base64 | tr '+/' '-_' | tr -d '=\n'; fi; }
if [ ! -f "$ENV_FILE" ]; then
  SECRET="$(newsecret)"
  cat > "$ENV_FILE" <<EOT
# Generated by setup-backend.sh on $(date -u +%FT%TZ). Never commit this file.
APP_ENV=development
DATABASE_URL=$PG_URL_DEFAULT
S3_ENDPOINT=${S3_ENDPOINT:-http://127.0.0.1:9000}
S3_ACCESS_KEY=${S3_ACCESS_KEY:-}
S3_SECRET_KEY=${S3_SECRET_KEY:-}
S3_BUCKET=${S3_BUCKET:-athara-media}
PUBLIC_BASE_URL=$PUBLIC_BASE_URL_OPT
JWT_SECRET=$SECRET
JWT_ISSUER=app-backend
ACCESS_TTL_SECONDS=900
REFRESH_TTL_DAYS=60
REFRESH_REUSE_GRACE_SECONDS=30
GOOGLE_CLIENT_IDS=
REQUIRE_PHONE_VERIFICATION_SIGNUP=false
OTP_SENDER=console
OTP_TTL_SECONDS=300
TRUST_PROXY=false
TOMBSTONE_RETENTION_DAYS=90
MAX_PHOTO_BYTES=8388608
BIND_ADDR=0.0.0.0:$PORT
EOT
  chmod 600 "$ENV_FILE" 2>/dev/null
  rec PASS env_file "created $ENV_FILE (JWT_SECRET set, APP_ENV=development, PUBLIC_BASE_URL=$PUBLIC_BASE_URL_OPT)"
else
  rec INFO env_file "existing $ENV_FILE kept"
  CUR_SECRET="$(sed -n 's/^JWT_SECRET=\([^ #]*\).*/\1/p' "$ENV_FILE" | head -n1)"
  if [ "${#CUR_SECRET}" -lt 32 ]; then
    cp "$ENV_FILE" "$ENV_FILE.bak-$TS"; SECRET="$(newsecret)"
    if grep -q '^JWT_SECRET=' "$ENV_FILE"; then sed -i "s|^JWT_SECRET=.*|JWT_SECRET=$SECRET|" "$ENV_FILE"; else echo "JWT_SECRET=$SECRET" >> "$ENV_FILE"; fi
    rec WARN jwt_secret "JWT_SECRET was empty/short: set a persistent random one (backup: $ENV_FILE.bak-$TS). Otherwise every restart invalidates all logins"
  else rec PASS jwt_secret "JWT_SECRET present (${#CUR_SECRET} chars)"; fi
  grep -q '^BIND_ADDR=' "$ENV_FILE" || { printf 'BIND_ADDR=0.0.0.0:%s\n' "$PORT" >> "$ENV_FILE"; rec INFO bind_addr "added BIND_ADDR=0.0.0.0:$PORT"; }
fi
if ! grep -q '^DATABASE_URL=' "$ENV_FILE"; then
  cp "$ENV_FILE" "$ENV_FILE.bak-$TS"; printf '\nDATABASE_URL=%s\n' "$PG_URL_DEFAULT" >> "$ENV_FILE"
  rec WARN database_url "no DATABASE_URL in $ENV_FILE: added $(printf '%s' "$PG_URL_DEFAULT" | redact) (backup: $ENV_FILE.bak-$TS)"
fi
# an older .env has no MinIO settings yet: add the ones setup-minio.sh saved
if [ -f "$PROJ/.athara-minio" ]; then
  while IFS= read -r line; do
    grep -q "^${line%%=*}=" "$ENV_FILE" || printf '\n%s\n' "$line" >> "$ENV_FILE"
  done < "$PROJ/.athara-minio"
fi
set -a; . "$ENV_FILE"; set +a
# setup-postgres.sh is the authority on the app role's password (.athara-pg). If .env holds a URL that no longer
# logs in, switch to the saved one. A backup is kept.
if have psql && [ -n "$PG_SAVED" ] && [ -n "${DATABASE_URL:-}" ] && [ "$DATABASE_URL" != "$PG_SAVED" ] && ! pg_ok "$DATABASE_URL" && pg_ok "$PG_SAVED"; then
  cp "$ENV_FILE" "$ENV_FILE.bak-$TS"
  sed -i "s|^DATABASE_URL=.*|DATABASE_URL=$PG_SAVED|" "$ENV_FILE"
  set -a; . "$ENV_FILE"; set +a
  rec WARN database_url "the DATABASE_URL in $ENV_FILE could not log in; replaced it with the one setup-postgres.sh saved in .athara-pg (backup: $ENV_FILE.bak-$TS)"
fi
fact env_DATABASE_URL "$(printf '%s' "${DATABASE_URL:-}" | redact)"; fact env_APP_ENV "${APP_ENV:-}"; fact env_PUBLIC_BASE_URL "${PUBLIC_BASE_URL:-}"; fact env_OTP_SENDER "${OTP_SENDER:-}"; fact env_BIND_ADDR "${BIND_ADDR:-}"
fact env_google_configured "$([ -n "${GOOGLE_CLIENT_IDS:-}" ] && echo yes || echo 'no (Google sign-in returns 503 - expected)')"
if [ "${APP_ENV:-}" = production ]; then
  case "${PUBLIC_BASE_URL:-}" in https://*) :;; *) fatal "APP_ENV=production needs an https PUBLIC_BASE_URL (server refuses to start)" "set APP_ENV=development in $ENV_FILE for local use";; esac
  [ "${#JWT_SECRET}" -lt 32 ] && fatal "APP_ENV=production needs JWT_SECRET of at least 32 characters" "set one in $ENV_FILE"
  [ "${OTP_SENDER:-console}" = console ] && fatal "production refuses OTP_SENDER=console" "set APP_ENV=development in $ENV_FILE"
fi
case "${PUBLIC_BASE_URL:-}" in *10.0.2.2*) rec WARN public_url "PUBLIC_BASE_URL uses 10.0.2.2 (emulator-only alias); on a real phone use http://127.0.0.1:$PORT";; esac
pg_ok "${DATABASE_URL:-}" && rec PASS database_login "DATABASE_URL logs in" || rec WARN database_login "DATABASE_URL does not log in (or psql is missing). Run: bash setup-postgres.sh"

# =============================================================================
stage 6 "LIVE SERVER + END-TO-END SMOKE TEST (temporary database)"
# =============================================================================
# The server creates its own tables on startup (db::init), so this stage is also the database-init check.
TP="$(awk 'BEGIN{srand(); print 20000+int(rand()*20000)}')"; fact test_port "$TP"
mkdir -p "$TMPD/live"
SMOKE_URL="${DATABASE_URL:-}"
if have psql; then
  SMOKE_DB="app_setup_smoke_$$"
  if OUT="$(pg_exec "$DATABASE_URL" "CREATE DATABASE \"$SMOKE_DB\"")"; then
    SMOKE_URL="$(pg_with_db "$DATABASE_URL" "$SMOKE_DB")"; rec PASS smoke_db "created temporary database $SMOKE_DB"
  else SMOKE_DB=""; rec WARN smoke_db "could not create a temporary database ($(printf '%s' "$OUT" | tail -n1 | cut -c1-160)); smoke test uses the real database"; fi
fi
env -C "$BACK" DATABASE_URL="$SMOKE_URL" S3_BUCKET=athara-smoke BIND_ADDR="0.0.0.0:$TP" RUST_LOG=info "$BIN" > "$TMPD/server.log" 2>&1 &
SPID=$!
UP=0
for i in $(seq 1 40); do
  kill -0 "$SPID" 2>/dev/null || break
  curl -fsS --max-time 2 "http://127.0.0.1:$TP/health" >/dev/null 2>&1 && { UP=1; break; }
  sleep 1
done
if [ "$UP" -eq 1 ]; then
  rec PASS server_start "backend-rust answered /health on 127.0.0.1:$TP after ~${i}s"
else
  emit "-- server did not become healthy; its output:"; tail -n 80 "$TMPD/server.log" | blk
  grep -qE 'cannot reach MinIO|MinIO refused|cannot create bucket' "$TMPD/server.log" && emit "[DIAG] MinIO is not running or rejected the keys: bash setup-minio.sh start"
  grep -q 'cannot connect to PostgreSQL' "$TMPD/server.log" && emit "[DIAG] PostgreSQL is not reachable or rejected the login: bash setup-postgres.sh"
  kill -0 "$SPID" 2>/dev/null && rec FAIL server_start "process alive but /health never answered in 40s" || rec FAIL server_start "server process exited during startup"
  fatal "server failed to start" "send me this log; the server output above shows why"
fi
if have psql; then
  NT="$(psql "$(pg_norm "$SMOKE_URL")" -Atqc "SELECT count(*) FROM pg_tables WHERE schemaname='public'" 2>/dev/null)"; fact tables_created "${NT:-?}"
  [ "${NT:-0}" -ge 21 ] 2>/dev/null && rec PASS schema "$NT tables created by the server (expected 21)" || rec FAIL schema "only ${NT:-?} tables found (expected 21)"
fi
[ -n "$LAN_IP" ] && { curl -fsS --max-time 4 "http://$LAN_IP:$TP/health" >/dev/null 2>&1 && rec PASS reach_lan "reachable via $LAN_IP:$TP (bound to 0.0.0.0)" || rec WARN reach_lan "not reachable via $LAN_IP (fine if the app uses 127.0.0.1)"; }
CODE="$(curl -sS -o "$TMPD/me.json" -w '%{http_code}' --max-time 5 "http://127.0.0.1:$TP/v1/me" 2>&1)"; fact unauthenticated_me "HTTP $CODE $(head -c 200 "$TMPD/me.json" 2>/dev/null)"
[ "$CODE" = 401 ] && rec PASS auth_guard "GET /v1/me without token -> 401" || rec WARN auth_guard "GET /v1/me without token returned $CODE (expected 401)"
CODE="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 5 "http://127.0.0.1:$TP/v1/nope" 2>&1)"
[ "$CODE" = 404 ] && rec PASS not_found "unknown path -> 404" || rec WARN not_found "unknown path returned $CODE (expected 404)"
RUN_MAX=40 run 120 env BASE="http://127.0.0.1:$TP" bash "$BACK/scripts/smoke.sh"
if [ "$RUN_RC" -eq 0 ]; then rec PASS smoke "signup -> /v1/me -> wallet -> sync push/pull -> account delete all worked"
else rec FAIL smoke "scripts/smoke.sh failed (rc=$RUN_RC)"; emit "-- server log (last 60 lines):"; tail -n 60 "$TMPD/server.log" | blk; fi
emit "-- server log during the test (last 25 lines):"; tail -n 25 "$TMPD/server.log" | blk
kill "$SPID" 2>/dev/null; wait "$SPID" 2>/dev/null; SPID=""
if [ -n "$SMOKE_DB" ]; then
  pg_exec "$DATABASE_URL" "DROP DATABASE IF EXISTS \"$SMOKE_DB\" WITH (FORCE)" >/dev/null 2>&1 && rec INFO smoke_db "dropped $SMOKE_DB" || rec WARN smoke_db "could not drop $SMOKE_DB (drop it manually)"
  SMOKE_DB=""
fi
[ "$FAIL" -gt 0 ] && fatal "smoke test failed" "send me this log"
# The real database gets its tables on the first start from run-backend.sh.

# =============================================================================
stage 7 "SAVE STATE + RESULT"
# =============================================================================
cat > "$PROJ/.athara-state" <<EOT
# written by setup-backend.sh (Rust) $TS
PROJ="$PROJ"
BIN="$BIN"
PORT="$PORT"
ENV_FILE="$ENV_FILE"
LAN_IP="$LAN_IP"
LAN_IF="$LAN_IF"
EOT
rec PASS state "saved $PROJ/.athara-state"
emit ""
emit "App must use as API base URL:  http://127.0.0.1:$PORT/   (same phone)"
[ -n "$LAN_IP" ] && case "$LAN_IF" in wlan*|eth*) emit "                        or:  http://$LAN_IP:$PORT/   (other device on the same Wi-Fi)";; esac
emit "NOTE: the debug build defaults to http://127.0.0.1:8080/ (backend on this same phone)."
emit "Next: bash run-backend.sh start"
if [ "$TESTS_FAILED" -eq 1 ]; then emit "##[RESULT] READY (server works) but cargo test has failures: send me this log"; summary_and_exit 10
else emit "##[RESULT] READY"; summary_and_exit 0; fi
