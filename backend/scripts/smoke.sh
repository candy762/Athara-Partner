#!/usr/bin/env bash
# End-to-end smoke test against a running server:  BASE=http://localhost:8080 backend/scripts/smoke.sh
# Needs only bash + curl (no Python).
set -euo pipefail
BASE="${BASE:-http://localhost:8080}"
U="smoke$RANDOM$RANDOM"
j() { curl -fsS -H 'Content-Type: application/json' "$@"; }
uuid() { cat /proc/sys/kernel/random/uuid 2>/dev/null || uuidgen; }
echo "health:   $(curl -fsS "$BASE/health")"
T=$(j -X POST "$BASE/v1/auth/signup" -d "{\"name\":\"Smoke\",\"password\":\"Passw0rdX\",\"accountType\":\"PERSONAL\",\"username\":\"$U\",\"birthday\":\"1990-01-01\"}")
ACCESS=$(printf '%s' "$T" | sed -n 's/.*"accessToken" *: *"\([^"]*\)".*/\1/p')
[ -n "$ACCESS" ] || { echo "signup: no accessToken in response: $T" >&2; exit 1; }
echo "signup:   ok ($U)"
j -H "Authorization: Bearer $ACCESS" "$BASE/v1/me" >/dev/null && echo "me:       ok"
j -H "Authorization: Bearer $ACCESS" "$BASE/v1/wallet" >/dev/null && echo "wallet:   ok"
j -H "Authorization: Bearer $ACCESS" -X POST "$BASE/v1/sync/teams/push" \
  -d "{\"mutations\":[{\"clientId\":\"$(uuid)\",\"baseVersion\":0,\"op\":\"upsert\",\"data\":{\"name\":\"Acme\"}}]}" | head -c 300; echo
j -H "Authorization: Bearer $ACCESS" "$BASE/v1/sync/teams?limit=10" | head -c 300; echo
j -H "Authorization: Bearer $ACCESS" -X DELETE "$BASE/v1/me" -o /dev/null -w "cleanup:  HTTP %{http_code}\n"
