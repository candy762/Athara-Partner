#!/usr/bin/env bash
# =============================================================================
# setup-postgres.sh - PostgreSQL for the Athara backend, inside proot-distro Ubuntu on the phone
#
# Usage (inside: Termux -> proot-distro login ubuntu):
#   bash setup-postgres.sh [install]   install packages, create the cluster, role "app" and database "app", start it
#   bash setup-postgres.sh start|stop|status
#   bash setup-postgres.sh backup      pg_dump to <project>/backups/app-<time>.dump
# Env: PROJECT_DIR (default: the folder of this script)   PGDB=app   PGUSER_APP=app
#
# Writes <project>/.athara-pg (chmod 600) with DATABASE_URL; setup-backend.sh copies it into backend/.env.
# NOT TESTED ON A PHONE YET: written from how Ubuntu's postgresql packages work. If a step fails, send me the output.
# proot has no systemd, so the cluster is started with pg_ctlcluster, and it must be started again after every
# proot login (run-backend.sh checks and tells you).
# =============================================================================
set -o pipefail
export PATH="/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
ACTION="${1:-install}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJ="${PROJECT_DIR:-$HERE}"
DB="${PGDB:-app}"; ROLE="${PGUSER_APP:-app}"
STATEFILE="$PROJ/.athara-pg"

say()  { printf '%s\n' "$*"; }
die()  { printf '[FAIL] %s\n' "$*" >&2; exit 1; }
need_root() { [ "$(id -u)" = 0 ] || die "run as root inside proot (you are uid $(id -u))"; }
pgver()  { pg_lsclusters -h 2>/dev/null | awk 'NR==1{print $1}'; }
pgname() { pg_lsclusters -h 2>/dev/null | awk 'NR==1{print $2}'; }
as_pg()  { runuser -u postgres -- "$@"; }

do_start() {
  local v n; v="$(pgver)"; n="$(pgname)"
  [ -n "$v" ] || die "no PostgreSQL cluster found: run  bash setup-postgres.sh install"
  if pg_isready -q -h 127.0.0.1 2>/dev/null; then say "[PASS] PostgreSQL already accepting connections"; return 0; fi
  # stale pid/socket dirs are common after proot was killed
  mkdir -p /var/run/postgresql && chown postgres:postgres /var/run/postgresql
  pg_ctlcluster "$v" "$n" start 2>&1 | tail -n 5
  for i in $(seq 1 30); do pg_isready -q -h 127.0.0.1 2>/dev/null && { say "[PASS] PostgreSQL $v/$n is up (after ~${i}s)"; return 0; }; sleep 1; done
  say "[FAIL] PostgreSQL did not come up. Last log lines:"; tail -n 30 "/var/log/postgresql/postgresql-$v-$n.log" 2>/dev/null
  return 1
}

do_stop() { local v n; v="$(pgver)"; n="$(pgname)"; [ -n "$v" ] && pg_ctlcluster "$v" "$n" stop -m fast 2>&1 | tail -n 3; say "[INFO] stopped (or was not running)"; }

do_status() {
  pg_lsclusters 2>/dev/null
  pg_isready -h 127.0.0.1 && return 0 || return 1
}

do_install() {
  need_root
  df -Pm / | awk 'NR==2{ if ($4 < 400) print "[WARN] only " $4 " MB free: the PostgreSQL packages need roughly 150-250 MB" }'
  if ! command -v pg_lsclusters >/dev/null 2>&1; then
    say "[INFO] installing PostgreSQL (apt)"
    export DEBIAN_FRONTEND=noninteractive
    apt-get update -y 2>&1 | tail -n 3
    # policy-rc.d: stop the package from trying to start a server through init scripts that do not exist in proot
    printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d && chmod +x /usr/sbin/policy-rc.d
    apt-get install -y --no-install-recommends postgresql postgresql-client 2>&1 | tail -n 8
    rm -f /usr/sbin/policy-rc.d
    command -v pg_lsclusters >/dev/null 2>&1 || die "apt did not install PostgreSQL (see output above)"
  fi
  local v n conf; v="$(pgver)"; n="$(pgname)"
  if [ -z "$v" ]; then
    local ver; ver="$(ls /usr/lib/postgresql | sort -V | tail -n1)"
    pg_createcluster "$ver" main 2>&1 | tail -n 3; v="$(pgver)"; n="$(pgname)"
  fi
  [ -n "$v" ] || die "no cluster could be created"
  conf="/etc/postgresql/$v/$n/conf.d"; mkdir -p "$conf"
  # Small-device settings. dynamic_shared_memory_type=mmap: proot often has no usable /dev/shm.
  cat > "$conf/10-phone.conf" <<CONF
listen_addresses = '127.0.0.1'
max_connections = 30
shared_buffers = 32MB
work_mem = 4MB
maintenance_work_mem = 32MB
dynamic_shared_memory_type = mmap
fsync = on
synchronous_commit = on
CONF
  do_start || exit 1

  local pass url
  if [ -f "$STATEFILE" ] && grep -q '^DATABASE_URL=' "$STATEFILE"; then
    url="$(sed -n 's/^DATABASE_URL=//p' "$STATEFILE" | head -n1)"
    pass="$(printf '%s' "$url" | sed -E 's#^[a-z+]+://[^:]+:([^@]*)@.*#\1#')"
    say "[INFO] reusing the password from $STATEFILE"
  else
    pass="$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')"   # hex only: safe inside a URL
    url="postgresql://$ROLE:$pass@127.0.0.1:5432/$DB"
  fi
  # role + database (idempotent). CREATEDB lets setup-backend.sh and backend-test.sh create throwaway databases.
  as_pg psql -v ON_ERROR_STOP=1 -qAt -d postgres <<SQL || die "could not create the role/database"
DO \$\$ BEGIN
  IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = '$ROLE') THEN
    CREATE ROLE "$ROLE" LOGIN CREATEDB PASSWORD '$pass';
  ELSE
    ALTER ROLE "$ROLE" LOGIN CREATEDB PASSWORD '$pass';
  END IF;
END \$\$;
SELECT 'CREATE DATABASE "$DB" OWNER "$ROLE"' WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = '$DB') \gexec
SQL
  umask 077; printf 'DATABASE_URL=%s\n' "$url" > "$STATEFILE"; chmod 600 "$STATEFILE"
  # verify over TCP with the password, the same way the backend connects
  PGPASSWORD="$pass" psql -h 127.0.0.1 -U "$ROLE" -d "$DB" -qAt -c "SELECT 'connected as ' || current_user || ' to ' || current_database() || ', ' || version()" \
    || die "TCP login failed (pg_hba.conf?): see /var/log/postgresql/"
  say "[PASS] PostgreSQL ready. DATABASE_URL saved in $STATEFILE"
  say "Next: bash setup-backend.sh      (copies DATABASE_URL into backend/.env and creates the tables)"
  say "After every new proot login:  bash setup-postgres.sh start   (then bash run-backend.sh)"
}

do_backup() {
  [ -f "$STATEFILE" ] || die "$STATEFILE missing"
  local url; url="$(sed -n 's/^DATABASE_URL=//p' "$STATEFILE" | head -n1)"
  mkdir -p "$PROJ/backups"; local out="$PROJ/backups/app-$(date +%Y%m%d-%H%M%S).dump"
  pg_dump -Fc -d "$url" -f "$out" && say "[PASS] wrote $out ($(du -h "$out" | cut -f1)). Photos are separate: copy backend/data/media" || die "pg_dump failed"
}

case "$ACTION" in
  install) do_install;; start) need_root; do_start;; stop) need_root; do_stop;; status) do_status;; backup) do_backup;;
  *) die "usage: bash setup-postgres.sh [install|start|stop|status|backup]";;
esac
