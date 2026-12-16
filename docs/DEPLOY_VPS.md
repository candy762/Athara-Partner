# Deploy on a VPS (Docker, HTTPS, Globe Labs SMS, backups)

One server runs three containers: **Caddy** (HTTPS, ports 80/443) -> **backend** (Rust) -> **PostgreSQL**.
Only Caddy is reachable from the internet. Run **one** backend container: the rate limiters live in memory.

## 1. What you need
- A VPS with 1 vCPU, 2 GB RAM, 25 GB disk or more (post media grows with use). Ubuntu 24.04 is assumed.
- A domain, for example `api.example.com`, with an **A record** pointing to the VPS IP.
- A Globe Labs app with a shortcode (section 5).

## 2. Prepare the server
```bash
ssh root@YOUR_IP
adduser deploy && usermod -aG sudo deploy          # then log in as deploy with an SSH key
sudo apt update && sudo apt -y upgrade
sudo apt -y install ufw unattended-upgrades git
sudo ufw allow OpenSSH && sudo ufw allow 80,443/tcp && sudo ufw allow 443/udp && sudo ufw enable
curl -fsSL https://get.docker.com | sudo sh && sudo usermod -aG docker $USER   # log out and in again
```
Disable SSH password login (`PasswordAuthentication no` in `/etc/ssh/sshd_config`) once your key works.

## 3. Get the code and configure
```bash
sudo mkdir -p /opt/athara && sudo chown $USER /opt/athara
git clone <your repo url> /opt/athara && cd /opt/athara/deploy
cp .env.example .env
echo "POSTGRES_PASSWORD=$(openssl rand -hex 24)"; echo "JWT_SECRET=$(openssl rand -base64 48)"   # paste into .env
nano .env        # DOMAIN, POSTGRES_PASSWORD, JWT_SECRET, GLOBELABS_SHORTCODE, GLOBELABS_ACCESS_TOKEN
```
**Keep `JWT_SECRET` stable**: changing it signs every user out. Back up `.env` somewhere safe.

## 4. Start
```bash
docker compose up -d --build        # first build takes several minutes
docker compose ps                   # all three "running", db and backend "healthy"
curl https://api.example.com/health # {"status":"ok"}
docker compose logs -f backend      # Ctrl+C to leave
```
The backend applies database migrations on start. Check the lock-down:
`curl -i -X PUT https://api.example.com/v1/wallet/test-balance` must answer 401 (and 404 once signed in): the test helpers are off in production.

## 5. Globe Labs SMS
1. Register at Globe Labs, create an app, and get a **shortcode** (the app must be live, not in sandbox, to reach real users).
2. Globe Labs only sends to numbers that **granted your app** (the subscriber consent workflow) unless Globe disables that workflow for your account. For sign-up codes to arbitrary new users **ask Globe to disable consent** for your app. Without that, sends fail (the API answers `502 SMS_FAILED`).
3. Put the shortcode suffix in `GLOBELABS_SHORTCODE` and the token Globe gives you in `GLOBELABS_ACCESS_TOKEN`, then `docker compose up -d`.
4. Test with a real Globe/TM number: call `POST /v1/auth/phone/send-code` `{"phone":"+639..."}` and watch `docker compose logs backend` for `Globe Labs answered HTTP ...` on failure.
5. Globe Labs serves **Globe/TM subscribers**. Numbers on Smart, Sun or DITO may not receive codes; check with Globe, or plan a second provider (the sender is one small struct in `backend/src/otp.rs`).
6. The request format (`/smsmessaging/v1/outbound/{shortcode}/requests`, JSON `outboundSMSMessageRequest`) follows Globe Labs' public docs but was **not tested against the live API** from this repo: verify step 4 first.

SMS abuse limits already in place: 30 s between codes per number, 5 per hour per number, 20 per hour per IP.

## 6. Point the apps at the server
Set the release `API_BASE_URL` of each Android client (`client-*/.../build.gradle.kts`) to `https://api.example.com/` and rebuild the APKs. Cleartext HTTP only works in debug builds.

## 7. Update
```bash
cd /opt/athara && git pull && cd deploy && docker compose up -d --build
docker image prune -f
```
New migrations in `backend/migrations/` run automatically. Take a backup first (section 8).

## 8. Backups and restore
```bash
cd /opt/athara/deploy && ./backup.sh                  # writes backups/db-*.dump and backups/media-*.tar.gz
crontab -e   # daily 03:15:  15 3 * * * cd /opt/athara/deploy && ./backup.sh >> backup.log 2>&1
```
Copy `deploy/backups/` off the server (another machine or object storage): a backup on the same disk is not a backup.

Restore into a stopped backend:
```bash
docker compose stop backend
docker compose exec -T db dropdb -U app app && docker compose exec -T db createdb -U app app
docker compose exec -T db pg_restore -U app -d app < backups/db-YYYYMMDD-HHMMSS.dump
docker run --rm -v deploy_media:/data -v "$PWD/backups":/in debian:bookworm-slim tar xzf /in/media-YYYYMMDD-HHMMSS.tar.gz -C /data
docker compose start backend
```
(The volume name is `<folder>_media`; run `docker volume ls` to see it.)

## 9. Day to day
| Task | Command |
|---|---|
| Logs | `docker compose logs -f backend` |
| Restart | `docker compose restart backend` |
| Stop everything | `docker compose down` (data stays in volumes; `down -v` deletes it) |
| Disk use | `docker system df`, `df -h` |
| Database shell | `docker compose exec db psql -U app app` |

## 10. Troubleshooting
| Symptom | Likely cause |
|---|---|
| Browser shows a certificate error | DNS not pointing at the VPS yet, or ports 80/443 blocked. `docker compose logs caddy` |
| `backend` restarts in a loop | the log names the missing setting (`JWT_SECRET`, `GLOBELABS_SHORTCODE`, ...) |
| `502` on every call | backend not healthy yet or crashed: `docker compose ps`, `logs backend` |
| `SMS_FAILED` on send-code | Globe Labs refused: consent workflow still on, wrong shortcode/token, or non-Globe number |
| Upload of a big video fails | Caddy limit is 260 MB; `MAX_POST_VIDEO_BYTES` is 100 MB by default |
| Users signed out after an update | `JWT_SECRET` in `.env` changed |

## 11. Known limits
- One backend instance (in-memory rate limits). Scaling out needs a shared limiter first.
- No metrics or alerting; use an uptime check on `/health` (for example UptimeRobot).
- No `Cargo.lock` in the repo yet: run `cd backend && cargo generate-lockfile`, commit it, so server builds are reproducible.
