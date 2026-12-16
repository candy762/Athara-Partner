#!/usr/bin/env bash
# =============================================================================
# setup-minio.sh - MinIO for the Athara backend, inside proot-distro Ubuntu on the phone
#
#   bash setup-minio.sh [install]   build MinIO if missing, create the keys, start it
#   bash setup-minio.sh start|stop|status
#
# Writes <project>/.athara-minio (chmod 600) with the S3_* settings; setup-backend.sh copies them into backend/.env.
# The bucket is created by the backend when it starts. MinIO listens on 127.0.0.1 only.
# The MinIO community edition is archived and ships no binaries, so it is built from source (slow the first time).
# NOT TESTED ON A PHONE YET. If a step fails, send me the output.
# =============================================================================
set -o pipefail
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
ACTION="${1:-install}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJ="${PROJECT_DIR:-$HERE}"
STATEFILE="$PROJ/.athara-minio"
DATA="${MINIO_DATA:-/root/athara-minio-data}"
PIDFILE="/root/.athara-minio.pid"
LOG="/root/athara-minio.log"
URL="http://127.0.0.1:9000"

say() { printf '%s\n' "$*"; }
die() { printf '[FAIL] %s\n' "$*" >&2; exit 1; }
healthy() { curl -fsS --max-time 2 "$URL/minio/health/live" >/dev/null 2>&1; }
random() { head -c 32 /dev/urandom | base64 | tr -dc 'A-Za-z0-9' | head -c "$1"; }
saved() { sed -n "s/^$1=//p" "$STATEFILE" 2>/dev/null | head -n1; }

do_start() {
  command -v minio >/dev/null 2>&1 || die "minio not found: run  bash setup-minio.sh install"
  [ -f "$STATEFILE" ] || die "$STATEFILE missing: run  bash setup-minio.sh install"
  if healthy; then
    say "[INFO] MinIO already answers on $URL (if it was started by hand, stop it: its keys may differ from $STATEFILE)"
    return 0
  fi
  mkdir -p "$DATA"
  MINIO_ROOT_USER="$(saved S3_ACCESS_KEY)" MINIO_ROOT_PASSWORD="$(saved S3_SECRET_KEY)" \
    nohup minio server "$DATA" --address 127.0.0.1:9000 --console-address 127.0.0.1:9001 >>"$LOG" 2>&1 &
  echo $! > "$PIDFILE"
  for i in $(seq 1 30); do healthy && { say "[PASS] MinIO is up (after ~${i}s), console: http://127.0.0.1:9001"; return 0; }; sleep 1; done
  say "[FAIL] MinIO did not come up. Last log lines:"; tail -n 30 "$LOG"
  return 1
}

do_stop() {
  local pid; pid="$(cat "$PIDFILE" 2>/dev/null)"
  if [ -n "$pid" ] && kill "$pid" 2>/dev/null; then say "[PASS] stopped"; else say "[INFO] no MinIO started by this script is running"; fi
  rm -f "$PIDFILE"
}

do_install() {
  command -v curl >/dev/null 2>&1 || { apt-get update && apt-get install -y curl ca-certificates; } || die "could not install curl"
  if ! command -v minio >/dev/null 2>&1; then
    say "[INFO] building MinIO from source (long; keep the phone charging, needs a few GB free)"
    apt-get update && apt-get install -y golang-go git ca-certificates || die "apt failed"
    GOTOOLCHAIN=auto CGO_ENABLED=0 go install -p "${JOBS:-2}" github.com/minio/minio@latest || die "build failed (if killed for memory: JOBS=1 bash setup-minio.sh)"
    cp "$(go env GOPATH)/bin/minio" /usr/local/bin/ || die "could not copy minio to /usr/local/bin"
  fi
  say "[PASS] $(minio --version | head -n1)"
  if [ ! -f "$STATEFILE" ]; then
    # Set MINIO_ROOT_USER / MINIO_ROOT_PASSWORD beforehand to choose your own keys.
    umask 077
    printf 'S3_ENDPOINT=%s\nS3_ACCESS_KEY=%s\nS3_SECRET_KEY=%s\nS3_BUCKET=athara-media\n' \
      "$URL" "${MINIO_ROOT_USER:-athara$(random 6)}" "${MINIO_ROOT_PASSWORD:-$(random 32)}" > "$STATEFILE"
    chmod 600 "$STATEFILE"
    say "[PASS] keys saved in $STATEFILE"
  fi
  do_start || exit 1
  say "Next: bash setup-backend.sh"
  say "After every new proot login:  bash setup-postgres.sh start && bash setup-minio.sh start"
}

case "$ACTION" in
  install) do_install;;
  start) do_start;;
  stop) do_stop;;
  status) healthy && say "MinIO is up on $URL" || { say "MinIO is not answering"; exit 1; };;
  *) die "usage: bash setup-minio.sh [install|start|stop|status]";;
esac
