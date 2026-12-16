# Run from the repository root. The backend is Rust (backend/, Axum + sqlx + PostgreSQL).
# Needs a Rust toolchain (https://rustup.rs) and a running PostgreSQL (bash setup-postgres.sh).
FEATURES ?=
CARGO_FEATURES := $(if $(FEATURES),--features $(FEATURES),)

.PHONY: deploy-up deploy-backup docker-up docker-down backend-build backend-run backend-test backend-smoke backend-check client-build client-build-personal client-build-partner

deploy-up:          ## production stack on a server (see docs/DEPLOY_VPS.md)
	cd deploy && docker compose up -d --build

deploy-backup:
	cd deploy && ./backup.sh

docker-up:          ## PostgreSQL + backend in Docker (needs JWT_SECRET in the environment)
	docker compose up --build -d

docker-down:
	docker compose down

backend-build:      ## release build (FEATURES=heif adds HEIC/HEIF/AVIF uploads, needs libheif >= 1.17)
	cd backend && cargo build --release $(CARGO_FEATURES)

backend-run:        ## dev server on :8080 (reads backend/.env; copy backend/.env.example first)
	cd backend && cargo run --release $(CARGO_FEATURES)

backend-test:       ## unit tests; add DATABASE_URL_TEST=postgresql://.../app_test to run the integration tests too
	cd backend && cargo test $(CARGO_FEATURES)

backend-check:      ## what CI should run: format, lints, tests
	cd backend && cargo fmt --check && cargo clippy --all-targets -- -D warnings && cargo test

backend-smoke:      ## end-to-end check, needs a running server (BASE=http://localhost:8080)
	./backend/scripts/smoke.sh

# Two independent Android codebases, one backend.
client-build-personal:       ## needs the Android SDK and a Gradle wrapper (see client-personal/README.md)
	cd client-personal && ./gradlew assembleDebug

client-build-partner:
	cd client-partner && ./gradlew assembleDebug

client-build: client-build-personal client-build-partner
