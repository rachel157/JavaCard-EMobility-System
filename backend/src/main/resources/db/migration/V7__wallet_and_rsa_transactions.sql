-- Xanh-SM E-Mobility Smart Card System: V7 On-Card E-Wallet & RSA Signed Transactions
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)

ALTER TABLE cards
    ADD COLUMN wallet_balance BIGINT NOT NULL DEFAULT 0;

ALTER TABLE cards
    ADD COLUMN tx_counter BIGINT NOT NULL DEFAULT 0;

CREATE TABLE wallet_transactions (
    id BIGSERIAL PRIMARY KEY,
    card_uid VARCHAR(32) NOT NULL REFERENCES cards(card_uid),
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    station_id BIGINT NULL REFERENCES stations(id),
    actor_staff_id BIGINT NULL REFERENCES staff_accounts(id),
    rental_session_id BIGINT NULL REFERENCES rental_sessions(id),
    tx_type VARCHAR(20) NOT NULL,
    tx_counter BIGINT NOT NULL,
    amount INTEGER NOT NULL,
    balance_before BIGINT NOT NULL,
    balance_after BIGINT NOT NULL,
    tx_timestamp TIMESTAMP WITH TIME ZONE NOT NULL,
    server_nonce_hex VARCHAR(32) NOT NULL,
    rsa_signature_base64 TEXT NOT NULL,
    signature_verified BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_wallet_tx_card_uid ON wallet_transactions(card_uid, created_at DESC);
CREATE INDEX idx_wallet_tx_customer_id ON wallet_transactions(customer_id, created_at DESC);
