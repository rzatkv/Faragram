-- Run once on an existing Faragram MySQL 9 database (fresh installs use init.sql).
ALTER TABLE users ADD COLUMN public_key TEXT NULL, ADD COLUMN key_alg VARCHAR(32) NULL;
ALTER TABLE messages ADD COLUMN encrypted BOOLEAN DEFAULT FALSE, ADD COLUMN nonce VARCHAR(64) NULL;
ALTER TABLE otp_codes ADD COLUMN invite_code VARCHAR(64) NULL;
