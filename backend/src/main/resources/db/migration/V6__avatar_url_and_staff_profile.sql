-- Xanh-SM E-Mobility Smart Card System: V6 Cloudflare R2 Avatar URL & Staff Profile Fields
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)

ALTER TABLE customers
    ADD COLUMN avatar_url VARCHAR(500) NULL;

ALTER TABLE staff_accounts
    ADD COLUMN staff_code VARCHAR(20) NULL;

ALTER TABLE staff_accounts
    ADD COLUMN dob VARCHAR(12) NULL;

ALTER TABLE staff_accounts
    ADD COLUMN phone VARCHAR(20) NULL;

ALTER TABLE staff_accounts
    ADD COLUMN email VARCHAR(120) NULL;

ALTER TABLE staff_accounts
    ADD COLUMN avatar_url VARCHAR(500) NULL;

UPDATE staff_accounts
SET staff_code = CASE
                     WHEN UPPER(role) = 'ADMIN' THEN 'ADM-'
                     ELSE 'NV-'
                 END || LPAD(CAST(id AS VARCHAR), 4, '0')
WHERE staff_code IS NULL;

ALTER TABLE staff_accounts
    ALTER COLUMN staff_code SET NOT NULL;

ALTER TABLE staff_accounts
    ADD CONSTRAINT uq_staff_accounts_staff_code UNIQUE (staff_code);
