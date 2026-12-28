-- Xanh-SM E-Mobility Smart Card System: V13 Security hardening (Part B1)
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)

-- B1-4: phiên bản token JWT (đăng xuất / đổi mật khẩu / đổi quyền -> tăng để thu hồi token cũ)
ALTER TABLE staff_accounts ADD COLUMN token_version INTEGER NOT NULL DEFAULT 0;
ALTER TABLE customers ADD COLUMN token_version INTEGER NOT NULL DEFAULT 0;

-- B1-11: mã kích hoạt ứng dụng dùng 1 lần (lưu BCrypt, hết hạn sau 7 ngày)
ALTER TABLE customers ADD COLUMN activation_code_hash VARCHAR(255) NULL;
ALTER TABLE customers ADD COLUMN activation_code_expires_at TIMESTAMP WITH TIME ZONE NULL;

-- B1-9: trạng thái đối soát giao dịch ví (COMPLETED | PENDING_RECONCILIATION)
ALTER TABLE wallet_transactions ADD COLUMN status VARCHAR(30) NOT NULL DEFAULT 'COMPLETED';

-- B1-10: thời điểm thẻ được thưởng Eco-Points gần nhất khi đổi pin (cooldown 10 phút)
ALTER TABLE cards ADD COLUMN last_eco_reward_at TIMESTAMP WITH TIME ZONE NULL;

-- B1-3: nhật ký đăng nhập / kích hoạt (thành công & thất bại)
CREATE TABLE auth_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    principal_type VARCHAR(20) NOT NULL,
    identifier VARCHAR(120) NULL,
    action VARCHAR(40) NOT NULL,
    success BOOLEAN NOT NULL,
    ip_address VARCHAR(64) NULL,
    details TEXT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_auth_audit_logs_created_at ON auth_audit_logs(created_at);
CREATE INDEX idx_auth_audit_logs_identifier ON auth_audit_logs(identifier, created_at);
