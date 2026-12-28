-- Xanh-SM E-Mobility Smart Card System: V14 R2-3 mã hóa PII khách hàng (bước 1/3)
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)
-- id_number_enc / dob_enc: AES-256-GCM ("enc:" + Base64) do tầng ứng dụng (PiiCryptoService) ghi.
-- id_number_hmac: chỉ mục mù HMAC-SHA256 (hex 64) để kiểm tra trùng & tra cứu khi kích hoạt App.
-- V15 (Java, com.xanhsm.config.migration.V15__EncryptCustomerPii) mã hóa các dòng cũ; V16 xóa cột bản rõ.

ALTER TABLE customers ADD COLUMN id_number_enc TEXT NULL;
ALTER TABLE customers ADD COLUMN dob_enc TEXT NULL;
ALTER TABLE customers ADD COLUMN id_number_hmac VARCHAR(64) NULL;
