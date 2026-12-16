#!/usr/bin/env bash
# =============================================================================
# run-backend.sh  -  Athara backend (Rust): start / stop / status / logs / build
#
# Run inside: Termux -> proot-distro login ubuntu   (after setup-backend.sh)
# Usage:      bash run-backend.sh [start|stop|restart|status|logs|fg|build] [PROJECT_DIR]
#   start    (default) start in the background, wait until /health answers, print URLs
#   stop     stop the server       restart  stop + start
#   status   is it running? healthy? which URLs?
#   logs     follow the server output (Ctrl+C to leave; server keeps running)
#   fg       run in the foreground (Ctrl+C stops it) - handy for live debugging
#   build    cargo build --release (after you changed the sources); `start` only warns when the binary is stale.
#            REBUILD=1 bash run-backend.sh start   builds first when the binary is missing or stale.
# Options (env vars): PORT=8080   HOST=0.0.0.0   WAIT=60 (seconds to wait for /health)   JOBS=N   FEATURES=heif
#
# Files (all under <project>/athara-logs/):
#   run-<time>.log      this script's own structured log (send me this one)
#   server.log          server output (appended; rotated at 5 MB)
#   server.pid          pid of the running server
# Log legend: [PASS]/[WARN]/[FAIL]/[INFO]/[FACT]/[DIAG]; "$ cmd (rc=N)" transcripts with output after "| ".
# A log without "##[END]" means the script was killed.
# Exit codes: 0 ok | 1 failed
# =============================================================================
set -o pipefail
SCRIPT_VERSION="2.0.0-rust"
ACTION="${1:-start}"
case "$ACTION" in start|stop|restart|status|logs|fg|build) shift;; *) ACTION="start";; esac
PROJECT_DIR="${PROJECT_DIR:-${1:-}}"
TS="$(date +%Y%m%d-%H%M%S 2>/dev/null || echo now)"

ORIG_PATH="$PATH"
export PATH="$HOME/.cargo/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
for v in RUSTFLAGS CARGO_BUILD_TARGET CARGO_TARGET_DIR RUSTC_WRAPPER; do unset "$v"; done
export CARGO_TERM_COLOR=never CARGO_INCREMENTAL=0

# ---- locate project + state ---------------------------------------------------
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
LOG="$LOG_DIR/run-$TS.log"; : > "$LOG" || { echo "cannot write $LOG" >&2; exit 1; }
SERVER_LOG="$LOG_DIR/server.log"; PIDFILE="$LOG_DIR/server.pid"
PASS=0; WARN=0; FAIL=0; RESULTS=(); FINAL_RC=0; RUN_OUT=""; RUN_RC=0

emit()  { printf '%s\n' "$*" | tee -a "$LOG"; }
blk()   { sed 's/^/    | /' | tee -a "$LOG"; }
fact()  { emit "[FACT] $1=$2"; }
rec() { local s="$1" id="$2"; shift 2
  case "$s" in PASS) PASS=$((PASS+1));; WARN) WARN=$((WARN+1));; FAIL) FAIL=$((FAIL+1));; esac
  RESULTS+=("$s|$id|$*"); emit "[$s] $id: $*"; }
have()  { command -v "$1" >/dev/null 2>&1; }
finish() { FINAL_RC="$1"; emit ""; emit "##[SUMMARY] PASS=$PASS WARN=$WARN FAIL=$FAIL"
  for r in "${RESULTS[@]}"; do case "$r" in FAIL*|WARN*) emit "  $r";; esac; done; exit "$FINAL_RC"; }
fatal() { rec FAIL "$1" "$2"; [ -n "${3:-}" ] && emit "WHAT TO TRY: $3"; emit "Send me this log: $LOG"; finish 1; }
TMPERR="$(mktemp 2>/dev/null || echo /tmp/athara-err-$$)"
trap 'rm -f "$TMPERR"; emit "##[END] action=$ACTION rc=$FINAL_RC (log: $LOG)"' EXIT

emit "Athara backend (Rust) runner v$SCRIPT_VERSION  action=$ACTION  $(date -u +%FT%TZ)"
emit "Log: $LOG"
fact path_cleaned "was: $ORIG_PATH"

[ -n "$PROJ" ] || fatal project "project not found" "run: bash $0 $ACTION /path/to/project"
STATE="$PROJ/.athara-state"
# The state file records where setup ran. If the project folder was copied or renamed its paths are stale: keep the
# folder we found and the caller's own ENV_FILE.
KEEP_PROJ="$PROJ"; KEEP_ENV_FILE="${ENV_FILE:-}"
if [ -f "$STATE" ]; then
  . "$STATE"; fact state_file "$STATE"
  [ "$PROJ" != "$KEEP_PROJ" ] && rec WARN state "$STATE was written for $PROJ, not $KEEP_PROJ: ignoring its paths. Run bash setup-backend.sh to refresh it"
  PROJ="$KEEP_PROJ"; ENV_FILE="$KEEP_ENV_FILE"; BIN=""
else
  rec WARN state "no $STATE (did setup-backend.sh finish?). Falling back to auto-detection"
fi
BACK="$PROJ/backend"; ENV_FILE="${ENV_FILE:-$BACK/.env}"; BIN="$BACK/target/release/backend-rust"
PORT="${PORT:-8080}"; HOST="${HOST:-0.0.0.0}"; WAIT="${WAIT:-60}"
NCPU="$(nproc 2>/dev/null || echo 2)"; JOBS="${JOBS:-$(( NCPU / 2 > 0 ? NCPU / 2 : 1 ))}"
fact project "$PROJ"; fact binary "$BIN"; fact port "$PORT"; fact host "$HOST"

# ---- helpers ------------------------------------------------------------------
health() { curl -fsS --max-time 3 "http://127.0.0.1:$PORT/health" 2>/dev/null; }
pid_alive() { [ -n "$1" ] && kill -0 "$1" 2>/dev/null; }
server_pids() {   # every process running OUR binary (works without ps/pgrep)
  local d exe
  for d in /proc/[0-9]*; do
    [ "${d#/proc/}" = "$$" ] && continue
    exe="$(readlink "$d/exe" 2>/dev/null)"; exe="${exe% (deleted)}"
    [ "$exe" = "$BIN" ] && echo "${d#/proc/}"
  done
}
port_free() {   # succeeds when nothing listens on $PORT
  if (exec 3<>"/dev/tcp/127.0.0.1/$PORT") 2>/dev/null; then echo "port $PORT is in use"; return 1; fi
  return 0
}
lan_ip() { local ip; ip="$(ip -4 route get 203.0.113.1 2>/dev/null | sed -n 's/.* src \([0-9.]*\).*/\1/p' | head -n1)"; [ -z "$ip" ] && ip="$(hostname -I 2>/dev/null | awk '{print $1}')"; echo "$ip"; }
lan_if() { ip -4 -o addr show 2>/dev/null | awk -v ip="$1" '$0 ~ ip"/" {print $2}' | head -n1; }
show_urls() {
  local ip ifc; ip="$(lan_ip)"; ifc="$(lan_if "$ip")"
  emit ""; emit "  ┌─ Backend URLs ───────────────────────────────────────"
  emit "  │ same phone (the app):  http://127.0.0.1:$PORT/"
  if [ -n "$ip" ]; then
    case "$ifc" in
      ccmni*|rmnet*|v4-rmnet*) emit "  │ $ip is on mobile data ($ifc): other devices can NOT reach it";;
      *) emit "  │ same Wi-Fi devices:    http://$ip:$PORT/   (interface ${ifc:-?})";;
    esac
  fi
  emit "  │ health check:          curl http://127.0.0.1:$PORT/health"
  emit "  └──────────────────────────────────────────────────────"
  emit "  The app's API_BASE_URL (compiled into the APK) must match one of these."
  emit "  The debug build defaults to http://127.0.0.1:8080/ (this phone). For an emulator use -PapiBaseUrl=http://10.0.2.2:8080/."
}
diagnose() {   # grep the server log for known failure signatures
  local f="$1" hit=0
  chk() { grep -qE "$1" "$f" 2>/dev/null && { emit "[DIAG] $2"; hit=1; }; }
  chk 'cannot bind|Address already in use|os error 98' "port $PORT is already used by another process -> '$0 stop' or use PORT=<other> (and match it in the app)"
  chk 'JWT_SECRET must be set' "production needs JWT_SECRET>=32 chars -> set it in $ENV_FILE or use APP_ENV=development"
  chk 'PUBLIC_BASE_URL must be https' "APP_ENV=production needs an https PUBLIC_BASE_URL -> use APP_ENV=development locally"
  chk 'DATABASE_URL must be' "DATABASE_URL is missing or not a PostgreSQL URL -> check $ENV_FILE"
  chk 'must be an integer' "a numeric setting in $ENV_FILE is not a number (the fatal line above names it)"
  chk 'cannot reach MinIO|MinIO refused|cannot create bucket' "MinIO is not running or rejected the keys -> bash setup-minio.sh start (check S3_* in $ENV_FILE)"
  chk 'cannot connect to PostgreSQL|Connection refused|connection refused|pool timed out' "PostgreSQL is not reachable -> start it: bash setup-postgres.sh start   (check DATABASE_URL in $ENV_FILE)"
  chk 'password authentication failed|role .* does not exist|database .* does not exist' "PostgreSQL rejected the login or database -> re-run: bash setup-postgres.sh   (it recreates the role/database from DATABASE_URL)"
  chk 'schema setup failed' "the tables could not be created: the database user needs CREATE on schema public (rerun bash setup-postgres.sh)"
  chk 'No space left|could not extend file|disk full' "disk full: free space (old athara-logs/*.log, apt clean) - PostgreSQL stops when the disk is full"
  chk 'Permission denied' "permission problem: run as root inside proot, check ownership of $BACK/data"
  chk 'Killed|memory allocation' "process was killed for memory: close other apps / stop other servers"
  chk 'GLIBC_[0-9.]+. not found|error while loading shared libraries' "the binary was built on a different system: rebuild here (bash $0 build)"
  [ "$hit" -eq 0 ] && emit "[DIAG] no known signature matched; the last server lines above are the evidence"
}
rotate_log() { [ -f "$SERVER_LOG" ] && [ "$(wc -c < "$SERVER_LOG")" -gt 5242880 ] && mv "$SERVER_LOG" "$SERVER_LOG.1"; }
stale_bin() { [ ! -x "$BIN" ] || [ -n "$(find "$BACK/src" "$BACK/Cargo.toml" -newer "$BIN" -print -quit 2>/dev/null)" ]; }

do_build() {
  have cargo || fatal toolchain "cargo not found" "run: bash setup-backend.sh (installs Rust), or: curl https://sh.rustup.rs | sh"
  local fa=(); [ -n "${FEATURES:-}" ] && fa=(--features "$FEATURES")
  emit "building (incremental builds are much faster than the first one) ..."
  local s e; s=$(date +%s)
  (cd "$BACK" && cargo build --release --jobs "$JOBS" "${fa[@]}" 2>&1) | tail -n 60 | blk
  [ "${PIPESTATUS[0]}" -eq 0 ] && [ -x "$BIN" ] || fatal build "cargo build failed (output above)" "JOBS=1 bash $0 build if the compiler was killed for memory"
  e=$(date +%s); rec PASS build "$BIN built in $((e-s))s"
}

do_stop() {
  local pids p n=0
  pids="$(cat "$PIDFILE" 2>/dev/null) $(server_pids | tr '\n' ' ')"
  pids="$(printf '%s\n' $pids | sort -u | tr '\n' ' ')"
  if [ -z "${pids// }" ]; then rec INFO stop "no server process found"; rm -f "$PIDFILE"; return 0; fi
  emit "stopping pid(s): $pids"
  for p in $pids; do kill "$p" 2>/dev/null; done       # SIGTERM; the server does not need more than that
  while [ $n -lt 15 ]; do
    local any=0; for p in $pids; do pid_alive "$p" && any=1; done
    [ $any -eq 0 ] && break; sleep 1; n=$((n+1))
  done
  for p in $pids; do pid_alive "$p" && { emit "pid $p did not exit, sending SIGKILL"; kill -9 "$p" 2>/dev/null; }; done
  rm -f "$PIDFILE"; rec PASS stop "server stopped"
}

preflight() {
  if stale_bin; then
    if [ "${REBUILD:-0}" = 1 ]; then do_build
    elif [ ! -x "$BIN" ]; then fatal binary "$BIN missing" "run: bash setup-backend.sh   (or: bash $0 build)"
    else rec WARN stale_binary "sources are newer than the binary: run 'bash $0 build' (or REBUILD=1 bash $0 start) to use your changes"; fi
  else rec PASS binary "$BIN is up to date"; fi
  [ -f "$ENV_FILE" ] || fatal env_file "$ENV_FILE missing" "run: bash setup-backend.sh"
  set -a; . "$ENV_FILE"; set +a
  fact APP_ENV "${APP_ENV:-development}"; fact PUBLIC_BASE_URL "${PUBLIC_BASE_URL:-}"
  fact DATABASE_URL "$(printf '%s' "${DATABASE_URL:-<unset: dev default>}" | sed -E 's#(://[^:/@]*:)[^@]*@#\1***@#')"
  # PostgreSQL must be up before the API starts (the API creates its tables on startup)
  if have pg_isready; then
    pg_isready -q -d "$(printf '%s' "${DATABASE_URL:-postgresql://app:app@127.0.0.1:5432/app}" | sed -E 's#^postgresql\+[a-z0-9]+://#postgresql://#')" 2>/dev/null && rec PASS postgres "PostgreSQL accepts connections" \
      || fatal postgres "PostgreSQL is not accepting connections" "start it: bash setup-postgres.sh start"
  else rec WARN postgres "pg_isready not found: cannot pre-check PostgreSQL (the server start below will fail if it is down)"; fi
  curl -fsS --max-time 3 "${S3_ENDPOINT:-http://127.0.0.1:9000}/minio/health/live" >/dev/null 2>&1 && rec PASS minio "MinIO is up" \
    || fatal minio "MinIO is not answering" "start it: bash setup-minio.sh start"
  [ "${#JWT_SECRET}" -lt 32 ] && rec WARN jwt "JWT_SECRET empty/short: tokens die on every restart (rerun setup-backend.sh to fix)" || rec PASS jwt "JWT_SECRET persistent (${#JWT_SECRET} chars)"
  # the same checks the server makes at startup, with a readable message instead of a one-line fatal
  if [ "${APP_ENV:-}" = production ]; then
    [ "${#JWT_SECRET}" -lt 32 ] && fatal config "APP_ENV=production needs JWT_SECRET of at least 32 characters" "set it in $ENV_FILE"
    case "${PUBLIC_BASE_URL:-}" in https://*) :;; *) fatal config "APP_ENV=production needs an https PUBLIC_BASE_URL" "use APP_ENV=development locally";; esac
    [ "${OTP_SENDER:-console}" = console ] && fatal config "production refuses OTP_SENDER=console" "set a real sender or APP_ENV=development"
  fi
  rec PASS config "configuration looks valid"
  df_mb="$(df -Pm "$BACK" | awk 'NR==2{print $4}')"; [ "${df_mb:-0}" -lt 100 ] && rec WARN disk "only ${df_mb} MB free (PostgreSQL/photos need space)" || rec PASS disk "${df_mb} MB free"
}

do_start() {
  local mode="${1:-bg}" pid h msg np
  pid="$(cat "$PIDFILE" 2>/dev/null)"
  if pid_alive "$pid" && h="$(health)"; then
    rec PASS already_running "server already running (pid $pid), /health -> $h"; show_urls; finish 0
  fi
  [ -n "$pid" ] && { rec WARN stale_pid "pid file points to $pid which is not serving; cleaning up"; do_stop; }
  if [ -n "$(server_pids)" ]; then rec WARN orphan "found a backend-rust process without a pid file: $(server_pids | tr '\n' ' ')"; do_stop; fi
  preflight
  if msg="$(port_free)"; then rec PASS port "port $PORT is free"
  else fatal port "cannot bind port $PORT: $msg" "something else uses it. Use PORT=8081 $0 start (and point the app there)"; fi

  rotate_log
  { echo; echo "===== server start $(date -u +%FT%TZ) host=$HOST port=$PORT ====="; } >> "$SERVER_LOG"
  export BIND_ADDR="$HOST:$PORT"; export RUST_LOG="${RUST_LOG:-info}"
  fact command "BIND_ADDR=$BIND_ADDR $BIN   (cwd: $BACK)"
  if [ "$mode" = fg ]; then
    emit "running in foreground; Ctrl+C stops the server. Output also goes to $SERVER_LOG"
    show_urls; cd "$BACK" && "$BIN" 2>&1 | tee -a "$SERVER_LOG"; finish 0
  fi
  cd "$BACK" || fatal cd "cannot cd to $BACK"
  if have setsid; then nohup setsid "$BIN" >> "$SERVER_LOG" 2>&1 < /dev/null &
  else nohup "$BIN" >> "$SERVER_LOG" 2>&1 < /dev/null & fi
  pid=$!; echo "$pid" > "$PIDFILE"; fact pid "$pid"
  # best effort: ask Termux not to sleep (works only if the Termux binary is visible from proot)
  for w in /data/data/com.termux/files/usr/bin/termux-wake-lock; do [ -x "$w" ] && { timeout 5 "$w" 2>/dev/null && rec INFO wakelock "termux-wake-lock acquired" || rec INFO wakelock "termux-wake-lock call failed (acquire it from the Termux session instead)"; }; done

  local i=0 up=0
  while [ $i -lt "$WAIT" ]; do
    if ! pid_alive "$pid"; then   # setsid may have forked: re-discover the real pid
      np="$(server_pids | head -n1)"; [ -n "$np" ] && { pid="$np"; echo "$pid" > "$PIDFILE"; } || break
    fi
    h="$(health)" && { up=1; break; }
    sleep 1; i=$((i+1))
  done
  if [ $up -eq 1 ]; then
    rec PASS health "server up after ~${i}s: /health -> $h"
    code="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 4 "http://127.0.0.1:$PORT/v1/me" 2>/dev/null)"
    [ "$code" = 401 ] && rec PASS routes "API routers answering (GET /v1/me without token -> 401)" || rec WARN routes "GET /v1/me returned $code (expected 401)"
    show_urls
    emit ""; emit "  Server log : $SERVER_LOG      (bash $0 logs)"
    emit "  Stop       : bash $0 stop"
    emit "  Keep it alive: keep Termux in the foreground or acquire its wake lock; Android may kill background processes."
    finish 0
  fi
  emit "-- server did not become healthy. Last server output:"; tail -n 60 "$SERVER_LOG" | blk
  tail -n 200 "$SERVER_LOG" > "$TMPERR"; diagnose "$TMPERR"
  if pid_alive "$pid"; then rec FAIL health "process alive but /health did not answer within ${WAIT}s (raise WAIT=120 if the phone is slow)"; kill "$pid" 2>/dev/null
  else rec FAIL health "server process exited during startup"; fi
  rm -f "$PIDFILE"; emit "Send me this log: $LOG"; finish 1
}

case "$ACTION" in
  start)   do_start bg;;
  fg)      do_start fg;;
  stop)    do_stop; finish 0;;
  restart) do_stop; sleep 1; do_start bg;;
  build)   do_build; finish 0;;
  status)
    pid="$(cat "$PIDFILE" 2>/dev/null)"; fact pidfile_pid "${pid:-none}"; fact server_pids "$(server_pids | tr '\n' ' ')"
    if h="$(health)"; then rec PASS status "RUNNING and healthy: /health -> $h"; show_urls
    elif pid_alive "$pid"; then rec WARN status "process $pid alive but /health not answering"
    else rec FAIL status "NOT running"; fi
    stale_bin && rec INFO binary "binary missing or older than the sources (bash $0 build)"
    emit "-- last 15 server log lines:"; tail -n 15 "$SERVER_LOG" 2>/dev/null | blk
    [ "$FAIL" -gt 0 ] && finish 1 || finish 0;;
  logs)    emit "following $SERVER_LOG (Ctrl+C to leave)"; tail -n 50 -f "$SERVER_LOG"; finish 0;;
esac
