-- Xanh-SM E-Mobility Smart Card System: On-chip RSA Public Key & Encrypted PUK Storage
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)

ALTER TABLE cards ADD COLUMN public_key TEXT NULL;
ALTER TABLE cards ALTER COLUMN puk_code TYPE VARCHAR(255);
