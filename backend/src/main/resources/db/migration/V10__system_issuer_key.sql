CREATE TABLE system_keys (
    key_name VARCHAR(64) PRIMARY KEY,
    public_key_b64 TEXT NOT NULL,
    private_key_enc TEXT NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);
