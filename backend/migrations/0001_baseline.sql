-- Baseline schema (everything the server created at startup before migrations existed).
-- Idempotent on purpose: databases made by the Python backend or by older Rust builds already have these tables
-- and are adopted without changes.

CREATE TABLE IF NOT EXISTS users (
        id TEXT NOT NULL PRIMARY KEY,
        identifier TEXT,
        display_name TEXT NOT NULL,
        provider TEXT NOT NULL DEFAULT 'password',
        account_type TEXT NOT NULL,
        industry TEXT,
        phone TEXT,
        registration_id TEXT,
        username TEXT,
        email TEXT,
        birthday TEXT,
        about TEXT,
        location TEXT,
        password_hash TEXT,
        photo_etag TEXT,
        cover_etag TEXT,
        created_at BIGINT NOT NULL,
        updated_at BIGINT NOT NULL,
        CONSTRAINT ck_users_account_type CHECK (account_type IN ('PERSONAL','BUSINESS','ORGANIZATION')),
        CONSTRAINT uq_users_identifier UNIQUE (identifier),
        CONSTRAINT uq_users_username UNIQUE (username),
        CONSTRAINT uq_users_email UNIQUE (email)
    );

CREATE TABLE IF NOT EXISTS social_identities (
        provider TEXT NOT NULL,
        subject TEXT NOT NULL,
        user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        PRIMARY KEY (provider, subject)
    );

CREATE INDEX IF NOT EXISTS idx_social_user ON social_identities (user_id);

CREATE TABLE IF NOT EXISTS refresh_tokens (
        token_hash TEXT NOT NULL PRIMARY KEY,
        user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        family_id TEXT NOT NULL,
        created_at BIGINT NOT NULL,
        expires_at BIGINT NOT NULL,
        used_at BIGINT,
        revoked_at BIGINT
    );

CREATE INDEX IF NOT EXISTS idx_refresh_user ON refresh_tokens (user_id);

CREATE INDEX IF NOT EXISTS idx_refresh_family ON refresh_tokens (family_id);

CREATE TABLE IF NOT EXISTS phone_codes (
        phone TEXT NOT NULL PRIMARY KEY,
        code_hash TEXT NOT NULL,
        expires_at BIGINT NOT NULL,
        attempts INTEGER NOT NULL DEFAULT 0,
        sent_at BIGINT NOT NULL,
        send_count INTEGER NOT NULL DEFAULT 1,
        window_start BIGINT NOT NULL
    );

CREATE TABLE IF NOT EXISTS phone_proofs (
        token_hash TEXT NOT NULL PRIMARY KEY,
        phone TEXT NOT NULL,
        expires_at BIGINT NOT NULL,
        used_at BIGINT
    );

CREATE TABLE IF NOT EXISTS sync_counter (
        id INTEGER NOT NULL PRIMARY KEY,
        value BIGINT NOT NULL,
        CONSTRAINT ck_sync_counter_single_row CHECK (id = 1)
    );

CREATE TABLE IF NOT EXISTS sync_records (
        server_id TEXT NOT NULL PRIMARY KEY,
        owner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        resource TEXT NOT NULL,
        client_id TEXT NOT NULL,
        version INTEGER NOT NULL,
        deleted BOOLEAN NOT NULL DEFAULT false,
        data JSONB NOT NULL,
        seq BIGINT NOT NULL,
        updated_at BIGINT NOT NULL,
        CONSTRAINT uq_sync_owner_resource_client UNIQUE (owner_id, resource, client_id)
    );

CREATE INDEX IF NOT EXISTS idx_sync_pull ON sync_records (owner_id, resource, seq);

CREATE INDEX IF NOT EXISTS idx_sync_tombstones ON sync_records (updated_at) WHERE deleted;

CREATE TABLE IF NOT EXISTS wallets (
        user_id TEXT NOT NULL PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
        currency TEXT NOT NULL DEFAULT 'PHP',
        balance_minor BIGINT NOT NULL,
        updated_at BIGINT NOT NULL,
        CONSTRAINT ck_wallets_non_negative CHECK (balance_minor >= 0)
    );

CREATE TABLE IF NOT EXISTS ledger_entries (
        id BIGSERIAL PRIMARY KEY,
        session_id TEXT,
        user_id TEXT NOT NULL,
        delta_minor BIGINT NOT NULL,
        balance_after_minor BIGINT NOT NULL,
        kind TEXT NOT NULL,
        created_at BIGINT NOT NULL
    );

CREATE INDEX IF NOT EXISTS idx_ledger_user ON ledger_entries (user_id, id);

CREATE TABLE IF NOT EXISTS merchant_beacons (
        id BIGSERIAL PRIMARY KEY,
        merchant_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        handle TEXT NOT NULL,
        nonce_hash TEXT NOT NULL,
        issued_at BIGINT NOT NULL,
        expires_at BIGINT NOT NULL
    );

CREATE INDEX IF NOT EXISTS idx_beacon_lookup ON merchant_beacons (handle, nonce_hash);

CREATE INDEX IF NOT EXISTS idx_beacon_merchant ON merchant_beacons (merchant_id, expires_at);

CREATE TABLE IF NOT EXISTS proximity_intents (
        id TEXT NOT NULL PRIMARY KEY,
        payer_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        merchant_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        amount_minor BIGINT NOT NULL,
        currency TEXT NOT NULL DEFAULT 'PHP',
        status TEXT NOT NULL,
        beacon_hash TEXT,
        reduced_mode BOOLEAN NOT NULL DEFAULT false,
        payer_rssi INTEGER,
        merchant_rssi INTEGER,
        proximity TEXT,
        expires_at BIGINT NOT NULL,
        claim_expires_at BIGINT,
        created_at BIGINT NOT NULL,
        updated_at BIGINT NOT NULL,
        completed_at BIGINT,
        CONSTRAINT ck_prox_status CHECK (status IN ('CREATED','CLAIMED','COMPLETED','CANCELLED','EXPIRED')),
        CONSTRAINT ck_prox_amount_positive CHECK (amount_minor > 0)
    );

CREATE INDEX IF NOT EXISTS idx_prox_payer ON proximity_intents (payer_id, status);

CREATE INDEX IF NOT EXISTS idx_prox_merchant ON proximity_intents (merchant_id, status);

CREATE INDEX IF NOT EXISTS idx_prox_beacon ON proximity_intents (beacon_hash);

CREATE TABLE IF NOT EXISTS business_views_daily (
        business_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        day INTEGER NOT NULL,
        views INTEGER NOT NULL DEFAULT 0,
        PRIMARY KEY (business_id, day)
    );

CREATE TABLE IF NOT EXISTS bookings (
        id TEXT NOT NULL PRIMARY KEY,
        business_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        customer_id TEXT REFERENCES users(id) ON DELETE SET NULL,
        title TEXT NOT NULL,
        starts_at BIGINT NOT NULL,
        guests INTEGER NOT NULL,
        status TEXT NOT NULL,
        created_at BIGINT NOT NULL,
        CONSTRAINT ck_bookings_status CHECK (status IN ('PENDING','CONFIRMED','CANCELLED','COMPLETED')),
        CONSTRAINT ck_bookings_guests_positive CHECK (guests > 0)
    );

CREATE INDEX IF NOT EXISTS idx_bookings_business_start ON bookings (business_id, starts_at);

CREATE INDEX IF NOT EXISTS idx_bookings_business_created ON bookings (business_id, created_at);

CREATE TABLE IF NOT EXISTS orders (
        id TEXT NOT NULL PRIMARY KEY,
        business_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        customer_id TEXT REFERENCES users(id) ON DELETE SET NULL,
        amount_minor BIGINT NOT NULL,
        status TEXT NOT NULL,
        created_at BIGINT NOT NULL,
        CONSTRAINT ck_orders_status CHECK (status IN ('PLACED','COMPLETED','CANCELLED')),
        CONSTRAINT ck_orders_amount_non_negative CHECK (amount_minor >= 0)
    );

CREATE INDEX IF NOT EXISTS idx_orders_business_created ON orders (business_id, created_at);

CREATE TABLE IF NOT EXISTS reviews (
        id TEXT NOT NULL PRIMARY KEY,
        business_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        reviewer_id TEXT REFERENCES users(id) ON DELETE SET NULL,
        rating INTEGER NOT NULL,
        created_at BIGINT NOT NULL,
        CONSTRAINT ck_reviews_rating CHECK (rating BETWEEN 1 AND 5)
    );

CREATE INDEX IF NOT EXISTS idx_reviews_business_created ON reviews (business_id, created_at);

CREATE TABLE IF NOT EXISTS campaigns (
        id TEXT NOT NULL PRIMARY KEY,
        business_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        name TEXT NOT NULL,
        status TEXT NOT NULL,
        reach INTEGER NOT NULL DEFAULT 0,
        engagement_permille INTEGER NOT NULL DEFAULT 0,
        created_at BIGINT NOT NULL,
        updated_at BIGINT NOT NULL,
        CONSTRAINT ck_campaigns_status CHECK (status IN ('DRAFT','ACTIVE','ENDED'))
    );

CREATE INDEX IF NOT EXISTS idx_campaigns_business_updated ON campaigns (business_id, updated_at);

CREATE TABLE IF NOT EXISTS posts (
        id TEXT NOT NULL PRIMARY KEY,
        business_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
        caption TEXT,
        created_at BIGINT NOT NULL
    );

CREATE INDEX IF NOT EXISTS idx_posts_business_created ON posts (business_id, created_at);

CREATE INDEX IF NOT EXISTS idx_posts_created ON posts (created_at, id);

CREATE TABLE IF NOT EXISTS post_media (
        id TEXT NOT NULL PRIMARY KEY,
        post_id TEXT NOT NULL REFERENCES posts(id) ON DELETE CASCADE,
        position INTEGER NOT NULL,
        kind TEXT NOT NULL,
        mime TEXT NOT NULL,
        size_bytes INTEGER NOT NULL,
        CONSTRAINT ck_post_media_kind CHECK (kind IN ('IMAGE','VIDEO')),
        CONSTRAINT uq_post_media_position UNIQUE (post_id, position)
    );

CREATE INDEX IF NOT EXISTS ix_post_media_post_id ON post_media (post_id);

INSERT INTO sync_counter (id, value) VALUES (1, 0) ON CONFLICT (id) DO NOTHING;
