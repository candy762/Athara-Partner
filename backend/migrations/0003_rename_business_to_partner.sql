-- BUSINESS accounts are now PARTNER accounts.
-- Existing rows are migrated in place; no data is deleted.

-- 1. Account type values and the check constraint.
ALTER TABLE users DROP CONSTRAINT IF EXISTS ck_users_account_type;
UPDATE users SET account_type = 'PARTNER' WHERE account_type = 'BUSINESS';
-- NOT VALID: new and updated rows must be PERSONAL or PARTNER; legacy rows of any other type are left untouched.
ALTER TABLE users
    ADD CONSTRAINT ck_users_account_type CHECK (account_type IN ('PERSONAL','PARTNER')) NOT VALID;

-- 2. Table and columns.
ALTER TABLE IF EXISTS business_views_daily RENAME TO partner_views_daily;
ALTER TABLE partner_views_daily RENAME COLUMN business_id TO partner_id;
ALTER TABLE bookings  RENAME COLUMN business_id TO partner_id;
ALTER TABLE orders    RENAME COLUMN business_id TO partner_id;
ALTER TABLE reviews   RENAME COLUMN business_id TO partner_id;
ALTER TABLE campaigns RENAME COLUMN business_id TO partner_id;
ALTER TABLE posts     RENAME COLUMN business_id TO partner_id;

-- 3. Indexes.
ALTER INDEX IF EXISTS idx_bookings_business_start   RENAME TO idx_bookings_partner_start;
ALTER INDEX IF EXISTS idx_bookings_business_created RENAME TO idx_bookings_partner_created;
ALTER INDEX IF EXISTS idx_orders_business_created    RENAME TO idx_orders_partner_created;
ALTER INDEX IF EXISTS idx_reviews_business_created   RENAME TO idx_reviews_partner_created;
ALTER INDEX IF EXISTS idx_campaigns_business_updated RENAME TO idx_campaigns_partner_updated;
ALTER INDEX IF EXISTS idx_posts_business_created     RENAME TO idx_posts_partner_created;

-- 4. Auto-named primary key and foreign keys (renamed only if present, so adopted databases don't fail).
DO $$
DECLARE r RECORD;
BEGIN
    FOR r IN
        SELECT c.conrelid::regclass::text AS tbl, c.conname
        FROM pg_constraint c
        WHERE c.conname LIKE '%business%'
          AND c.connamespace = current_schema()::regnamespace
    LOOP
        EXECUTE format('ALTER TABLE %s RENAME CONSTRAINT %I TO %I', r.tbl, r.conname, replace(r.conname, 'business', 'partner'));
    END LOOP;
END $$;
