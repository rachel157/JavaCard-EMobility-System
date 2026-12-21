-- Xanh-SM E-Mobility Smart Card System: V8 Staff Avatar PostgreSQL Fallback
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)

ALTER TABLE staff_accounts
    ADD COLUMN avatar_bytes BYTEA NULL;
