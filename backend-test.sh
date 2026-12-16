#!/usr/bin/env bash
# =============================================================================
# backend-test.sh  -  Athara backend (Rust): cargo test + live smoke tests, one log file
#
# Usage:  bash backend-test.sh [PROJECT_DIR]       (PostgreSQL must already be running: bash setup-postgres.sh start)
# CHECK AND REPORT ONLY: installs nothing. The only thing it changes is a throwaway TEST database whose name
# ends in "_test": it is dropped and recreated on every run (needs psql and the CREATEDB right).
#
# Options (environment variables):
#   TEST_DATABASE_URL=...   test database (name must end in _test). Default: DATABASE_URL of backend/.env + "_test"
#   PORT=8099               port of the temporary server (127.0.0.1 only)
#   SKIP_SMOKE=1            only run cargo test
#   FEATURES=heif           extra cargo features
#
# Stages: 1 project   2 test database   3 cargo test (unit + integration)   4 temporary server   5 curl smoke tests (core + posts)
# Log: <project>/athara-logs/backend-test-<time>.log   Exit: 0 ok | 10 cargo test failed | 20 smoke failed | 30 both | 1 setup
# =============================================================================
set -o pipefail
PROJECT_DIR="${PROJECT_DIR:-${1:-}}"; PORT="${PORT:-8099}"; SKIP_SMOKE="${SKIP_SMOKE:-0}"
export PATH="$HOME/.cargo/bin:$PATH"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" 2>/dev/null && pwd)"
PROJ="${PROJECT_DIR:-$HERE}"; BACK="$PROJ/backend"
[ -f "$BACK/Cargo.toml" ] || { echo "backend/Cargo.toml not found under $PROJ (usage: bash $0 /path/to/project)" >&2; exit 1; }
mkdir -p "$PROJ/athara-logs"; LOG="$PROJ/athara-logs/backend-test-$(date +%Y%m%d-%H%M%S).log"
TMPD="$(mktemp -d)"; SPID=""; TESTS_FAILED=0; SMOKE_FAILED=0; ADMIN_URL=""; TEST_DB=""
emit() { printf '%s\n' "$*" | tee -a "$LOG"; }
ok()   { emit "[PASS] $1: $2"; }
bad()  { emit "[FAIL] $1: $2"; SMOKE_FAILED=1; }
stage(){ emit ""; emit "=== STAGE $1: $2"; }
have() { command -v "$1" >/dev/null 2>&1; }
cleanup() {
  [ -n "$SPID" ] && kill "$SPID" 2>/dev/null
  [ -n "$ADMIN_URL" ] && psql "$ADMIN_URL" -qc "DROP DATABASE IF EXISTS \"$TEST_DB\" WITH (FORCE)" >/dev/null 2>&1
  rm -rf "$TMPD"; emit "##[END] (log: $LOG)"
}
trap cleanup EXIT
redact() { sed -E 's#(://[^:/@]*:)[^@]*@#\1***@#'; }
norm()   { sed -E 's#^postgres(ql)?\+[a-z0-9]+://#postgresql://#; s#^postgres://#postgresql://#'; }

[ -f "$PROJ/.athara-minio" ] && { set -a; . "$PROJ/.athara-minio"; set +a; }
stage 1 "project"
emit "project=$PROJ  cargo=$(have cargo && cargo --version || echo MISSING)"
have cargo || { emit "[FAIL] cargo not found: run bash setup-backend.sh"; exit 1; }
FEAT=(); [ -n "${FEATURES:-}" ] && FEAT=(--features "$FEATURES")

stage 2 "test database"
for t in psql curl; do have $t || { emit "[FAIL] $t missing (apt install postgresql-client curl)"; exit 1; }; done
BASE_URL="${TEST_DATABASE_URL:-}"
if [ -z "$BASE_URL" ]; then
  [ -f "$BACK/.env" ] && DATABASE_URL="$(sed -n 's/^DATABASE_URL=//p' "$BACK/.env" | head -n1)"
  [ -n "$DATABASE_URL" ] || { emit "[FAIL] no DATABASE_URL: run bash setup-backend.sh or set TEST_DATABASE_URL"; exit 1; }
  BASE_URL="$(printf '%s' "$DATABASE_URL" | norm)"; BASE_URL="${BASE_URL%%\?*}"
  case "${BASE_URL##*/}" in *_test) :;; *) BASE_URL="${BASE_URL}_test";; esac
fi
BASE_URL="$(printf '%s' "$BASE_URL" | norm)"; TEST_DB="${BASE_URL##*/}"; TEST_DB="${TEST_DB%%\?*}"
case "$TEST_DB" in *_test) :;; *) emit "[FAIL] refusing database '$TEST_DB': the name must end in _test"; exit 1;; esac
ADMIN_URL="${BASE_URL%/*}/postgres"
emit "test database: $(printf '%s' "$BASE_URL" | redact)"
recreate_db() {
  psql "$ADMIN_URL" -qc "DROP DATABASE IF EXISTS \"$TEST_DB\" WITH (FORCE)" >>"$LOG" 2>&1 \
    && psql "$ADMIN_URL" -qc "CREATE DATABASE \"$TEST_DB\"" >>"$LOG" 2>&1
}
recreate_db && ok test_db "recreated $TEST_DB" || { emit "[FAIL] cannot (re)create $TEST_DB (needs CREATEDB: bash setup-postgres.sh)"; ADMIN_URL=""; exit 1; }

stage 3 "cargo test (unit tests + integration tests in backend/tests, run against $TEST_DB)"
(cd "$BACK" && DATABASE_URL_TEST="$BASE_URL" cargo test "${FEAT[@]}" 2>&1) | tee -a "$LOG" | tail -n 30
[ "${PIPESTATUS[0]}" -eq 0 ] && ok cargo_test "all tests passed" || { bad cargo_test "see output above"; TESTS_FAILED=1; SMOKE_FAILED=0; }
[ "$SKIP_SMOKE" = 1 ] && { [ $TESTS_FAILED -eq 0 ] && exit 0 || exit 10; }
recreate_db && ok test_db_reset "fresh $TEST_DB for the smoke test" || { emit "[FAIL] cannot recreate $TEST_DB"; exit 1; }

stage 4 "temporary server on 127.0.0.1:$PORT"
B="http://127.0.0.1:$PORT"
curl -s -m 2 "$B/health" >/dev/null 2>&1 && { emit "[FAIL] port $PORT already answers: use PORT=<free port>"; exit 1; }
(cd "$BACK" && cargo build --release "${FEAT[@]}" 2>&1) | tail -n 5 | tee -a "$LOG"
[ -x "$BACK/target/release/backend-rust" ] || { emit "[FAIL] release build failed"; exit 1; }
( cd "$BACK" && exec env APP_ENV=development DATABASE_URL="$BASE_URL" S3_BUCKET=athara-smoke BIND_ADDR="127.0.0.1:$PORT" \
    PUBLIC_BASE_URL="$B" JWT_SECRET="$(head -c 48 /dev/urandom | base64 | tr -d '\n=+/')" TEST_BALANCE_ENABLED=true \
    ./target/release/backend-rust ) >"$TMPD/server.log" 2>&1 &
SPID=$!
up=0; for i in $(seq 1 60); do kill -0 "$SPID" 2>/dev/null || break; curl -s -m 2 "$B/health" 2>/dev/null | grep -q '"ok"' && { up=1; break; }; sleep 1; done
[ $up -eq 1 ] && ok server "healthy after ~${i}s" || { emit "[FAIL] server did not start"; tail -n 30 "$TMPD/server.log" | tee -a "$LOG"; exit 20; }

stage 5 "curl smoke tests"
printf 'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/q842iQAAAABJRU5ErkJggg==' | base64 -d >"$TMPD/a.png" 2>/dev/null
printf '\x00\x00\x00\x18ftypmp42%064d' 0 >"$TMPD/v.mp4"; echo "definitely not an image" >"$TMPD/fake.jpg"
RND="$RANDOM$RANDOM"; J='Content-Type: application/json'
jstr() { sed -n "s/.*\"$1\" *: *\"\([^\"]*\)\".*/\1/p" "$TMPD/body" | head -n1; }
call() { local n="$1" want="$2"; shift 2
  CODE="$(curl -sS -m 60 -o "$TMPD/body" -w '%{http_code}' "$@" 2>"$TMPD/err")"
  [ "$CODE" = "$want" ] && ok "$n" "HTTP $CODE" || bad "$n" "expected $want, got ${CODE:-none}: $(head -c 200 "$TMPD/body") $(cat "$TMPD/err")"; }
call health 200 "$B/health"
call signup_partner 200 -X POST "$B/v1/auth/signup" -H "$J" -d "{\"name\":\"Smoke Cafe\",\"password\":\"Passw0rdX\",\"accountType\":\"PARTNER\",\"username\":\"smoke_b$RND\",\"identifier\":\"+63917${RND:0:7}\",\"details\":{\"industry\":\"Food\"}}"
BT="$(jstr accessToken)"
call signup_personal 200 -X POST "$B/v1/auth/signup" -H "$J" -d "{\"name\":\"Smoke Pat\",\"password\":\"Passw0rdX\",\"accountType\":\"PERSONAL\",\"username\":\"smoke_p$RND\",\"identifier\":\"+63918${RND:0:7}\",\"birthday\":\"1990-05-01\"}"
PT="$(jstr accessToken)"; PR="$(jstr refreshToken)"
if [ -z "$BT" ] || [ -z "$PT" ]; then bad tokens "no access token from sign-up; skipping the rest"
else
  BA="Authorization: Bearer $BT"; PA="Authorization: Bearer $PT"
  call me 200 "$B/v1/me" -H "$PA"
  call me_no_token 401 "$B/v1/me"
  call refresh 200 -X POST "$B/v1/auth/refresh" -H "$J" -d "{\"refreshToken\":\"$PR\"}"
  call refresh_reuse 401 -X POST "$B/v1/auth/refresh" -H "$J" -d "{\"refreshToken\":\"$PR\"}"
  call wallet 200 "$B/v1/wallet" -H "$PA"
  call dashboard 200 "$B/v1/partner/dashboard?range=30d" -H "$BA"
  call dashboard_as_personal 403 "$B/v1/partner/dashboard" -H "$PA"
  call dashboard_bad_range 400 "$B/v1/partner/dashboard?range=999999999" -H "$BA"
  call recent_empty 200 "$B/v1/partner/posts/recent" -H "$BA"
  call post_needs_auth 401 -X POST "$B/v1/partner/posts" -F caption=hi
  call post_as_personal 403 -X POST "$B/v1/partner/posts" -H "$PA" -F caption=hi
  call post_empty 400 -X POST "$B/v1/partner/posts" -H "$BA" -F caption=
  call post_bad_image 400 -X POST "$B/v1/partner/posts" -H "$BA" -F caption=bad -F "media=@$TMPD/fake.jpg"
  call post_text 201 -X POST "$B/v1/partner/posts" -H "$BA" -F "caption=Smoke text post"
  call post_media 201 -X POST "$B/v1/partner/posts" -H "$BA" -F "caption=Smoke with media" -F "media=@$TMPD/a.png;type=image/png" -F "media=@$TMPD/v.mp4;type=video/mp4"
  IMG="$(grep -o '"url" *: *"[^"]*"' "$TMPD/body" | head -n1 | sed 's/.*: *"//; s/"$//')"; IMG="${IMG#$B}"
  CT="$(curl -s -m 30 -o /dev/null -w '%{content_type}' -H "$PA" "$B$IMG")"
  [ "$CT" = image/jpeg ] && ok image_served "image/jpeg" || bad image_served "content-type '$CT'"
  call media_needs_auth 401 "$B$IMG"
  call feed 200 "$B/v1/feed/posts?limit=10" -H "$PA"
  grep -o '"caption"' "$TMPD/body" | wc -l | grep -qx 2 && ok feed_count "2 posts" || bad feed_count "expected 2 posts"
  call feed_bad_cursor 400 "$B/v1/feed/posts?before=nonsense" -H "$PA"
  call demo_data_conflict 409 -X POST "$B/v1/partner/demo-data" -H "$BA"
  call logout 204 -X POST "$B/v1/auth/logout" -H "$J" -d "{\"refreshToken\":\"$PR\"}"
  call delete_account 204 -X DELETE "$B/v1/me" -H "$PA"
fi
emit ""; emit "##[RESULT] cargo_test_failed=$TESTS_FAILED smoke_failed=$SMOKE_FAILED"
rc=0; [ $TESTS_FAILED -eq 1 ] && rc=10; [ $SMOKE_FAILED -eq 1 ] && rc=$((rc+20)); exit $rc
