-- A post can carry the places the partner picked on the map: the first is the main one (location + latitude/longitude),
-- all of them (including the first) are kept in `places` as [{name, latitude, longitude}].
ALTER TABLE posts ADD COLUMN IF NOT EXISTS location TEXT;
ALTER TABLE posts ADD COLUMN IF NOT EXISTS latitude DOUBLE PRECISION;
ALTER TABLE posts ADD COLUMN IF NOT EXISTS longitude DOUBLE PRECISION;
ALTER TABLE posts ADD COLUMN IF NOT EXISTS places JSONB NOT NULL DEFAULT '[]'::jsonb;
