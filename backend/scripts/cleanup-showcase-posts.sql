-- One-time cleanup: posts that came from Showcase-list entries have no caption (real posts always have one).
-- Run on the Termux PostgreSQL:  psql -d app -f cleanup-showcase-posts.sql
BEGIN;
-- 1. Preview what will be deleted
SELECT id, partner_id, created_at, (SELECT count(*) FROM post_media m WHERE m.post_id = p.id) AS photos
FROM posts p WHERE caption IS NULL OR btrim(caption) = '';
-- 2. Delete (post_media rows go with them via ON DELETE CASCADE)
DELETE FROM posts WHERE caption IS NULL OR btrim(caption) = '';
COMMIT;
