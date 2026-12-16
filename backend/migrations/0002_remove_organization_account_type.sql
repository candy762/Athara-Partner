-- ORGANIZATION accounts are no longer supported.
-- NOT VALID: new and updated rows must be PERSONAL or BUSINESS, but existing rows are not scanned or deleted.
-- Any legacy ORGANIZATION users keep their row; review or migrate them manually, then run:
--   ALTER TABLE users VALIDATE CONSTRAINT ck_users_account_type;
ALTER TABLE users DROP CONSTRAINT ck_users_account_type;
ALTER TABLE users
    ADD CONSTRAINT ck_users_account_type CHECK (account_type IN ('PERSONAL','BUSINESS')) NOT VALID;
