-- Media now lives in MinIO. Brand images get version columns (they used the file's mtime before).
ALTER TABLE users ADD COLUMN IF NOT EXISTS logo_etag TEXT;
ALTER TABLE users ADD COLUMN IF NOT EXISTS label_etag TEXT;

CREATE TABLE showcase_images (
    id TEXT NOT NULL PRIMARY KEY,
    partner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    size_bytes INTEGER NOT NULL,
    created_at BIGINT NOT NULL
);

CREATE INDEX idx_showcase_images_partner ON showcase_images (partner_id);

-- card_id is chosen by the app and is unique per partner. image_ids is a JSON array of showcase_images ids.
CREATE TABLE showcase_cards (
    partner_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    card_id BIGINT NOT NULL,
    data JSONB NOT NULL,
    cover_image_id TEXT,
    image_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
    updated_at BIGINT NOT NULL,
    PRIMARY KEY (partner_id, card_id)
);
