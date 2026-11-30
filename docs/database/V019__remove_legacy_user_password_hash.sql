-- Migration runners verify row counts and exact hashes between V018 and this DDL.
ALTER TABLE users DROP COLUMN IF EXISTS password_hash;
