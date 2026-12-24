-- Xanh-SM E-Mobility Smart Card System: V16 R2-3 mã hóa PII khách hàng (bước 3/3)
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)
-- Sau khi V15 đã mã hóa mọi dòng: bắt buộc cột mới, UNIQUE trên chỉ mục mù, xóa cột bản rõ.

ALTER TABLE customers ALTER COLUMN id_number_enc SET NOT NULL;
ALTER TABLE customers ALTER COLUMN dob_enc SET NOT NULL;
ALTER TABLE customers ALTER COLUMN id_number_hmac SET NOT NULL;
CREATE UNIQUE INDEX ux_customers_id_number_hmac ON customers(id_number_hmac);

ALTER TABLE customers DROP COLUMN id_number;
ALTER TABLE customers DROP COLUMN dob;
