#!/usr/bin/env bash
# Backs up the database (pg_dump) and the media volume into deploy/backups/, keeps the newest 14 of each.
# Usage: cd deploy && ./backup.sh        Cron (daily 03:15):  15 3 * * * cd /opt/athara/deploy && ./backup.sh >> backup.log 2>&1
set -euo pipefail
cd "$(dirname "$0")"
OUT="backups"; TS="$(date +%Y%m%d-%H%M%S)"; mkdir -p "$OUT"
docker compose exec -T db pg_dump -U app -Fc app > "$OUT/db-$TS.dump"
MEDIA_VOL="$(docker compose ps -q backend | xargs docker inspect -f '{{range .Mounts}}{{if eq .Destination "/data"}}{{.Name}}{{end}}{{end}}')"
docker run --rm -v "$MEDIA_VOL":/data:ro -v "$PWD/$OUT":/out debian:bookworm-slim tar czf "/out/media-$TS.tar.gz" -C /data .
ls -1t "$OUT"/db-*.dump 2>/dev/null | tail -n +15 | xargs -r rm --
ls -1t "$OUT"/media-*.tar.gz 2>/dev/null | tail -n +15 | xargs -r rm --
echo "backup ok: $OUT/db-$TS.dump  $OUT/media-$TS.tar.gz"
