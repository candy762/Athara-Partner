# Build:  docker build -t athara-backend backend          (context is backend/)
# Run:    see ../docker-compose.yml (PostgreSQL + backend). APP_ENV=production, the default here, refuses to start
#         without JWT_SECRET (32+ chars), an https PUBLIC_BASE_URL, DATABASE_URL and a real OTP sender.
#
# HEIC/HEIF/AVIF uploads need the `heif` feature and libheif >= 1.17 (Debian trixie / Ubuntu 24.04 or newer):
#   docker build --build-arg FEATURES=heif \
#     --build-arg RUST_IMAGE=rust:1-slim-trixie --build-arg RUNTIME_IMAGE=debian:trixie-slim backend
ARG RUST_IMAGE=rust:1-slim-bookworm
ARG RUNTIME_IMAGE=debian:bookworm-slim

FROM ${RUST_IMAGE} AS build
ARG FEATURES=""
WORKDIR /src
RUN if echo "$FEATURES" | grep -q heif; then \
      apt-get update && apt-get install -y --no-install-recommends libheif-dev pkg-config clang \
      && rm -rf /var/lib/apt/lists/*; \
    fi
# Dependencies first: this layer is rebuilt only when Cargo.toml / Cargo.lock change.
COPY Cargo.toml Cargo.lock* ./
RUN mkdir src && echo "" > src/lib.rs && echo "fn main() {}" > src/main.rs \
    && cargo build --release ${FEATURES:+--features "$FEATURES"} \
    && rm -rf src
COPY build.rs ./build.rs
COPY migrations ./migrations
COPY src ./src
RUN touch src/lib.rs src/main.rs build.rs && cargo build --release ${FEATURES:+--features "$FEATURES"}

FROM ${RUNTIME_IMAGE}
ARG FEATURES=""
RUN apt-get update && apt-get install -y --no-install-recommends ca-certificates curl \
      $(echo "$FEATURES" | grep -q heif && echo libheif1 || true) \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --system --uid 10001 app && mkdir -p /data/media && chown -R app /data
COPY --from=build /src/target/release/backend-rust /usr/local/bin/backend-rust
USER app
ENV MEDIA_DIR=/data/media APP_ENV=production BIND_ADDR=0.0.0.0:8080
VOLUME /data
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD curl -fsS "http://127.0.0.1:${BIND_ADDR##*:}/health" || exit 1
# One process: the in-memory rate limiter is per process. The server handles SIGTERM (graceful stop).
CMD ["backend-rust"]
