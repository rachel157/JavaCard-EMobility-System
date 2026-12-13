-- Xanh-SM E-Mobility Smart Card System: Initial 7-Table Schema
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)

CREATE TABLE stations (
    id BIGSERIAL PRIMARY KEY,
    code VARCHAR(32) UNIQUE NOT NULL,
    name VARCHAR(120) NOT NULL,
    address VARCHAR(255) NOT NULL,
    latitude DOUBLE PRECISION NULL,
    longitude DOUBLE PRECISION NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE staff_accounts (
    id BIGSERIAL PRIMARY KEY,
    username VARCHAR(50) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    role VARCHAR(20) NOT NULL,
    station_id BIGINT NULL REFERENCES stations(id),
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE customers (
    id BIGSERIAL PRIMARY KEY,
    customer_code VARCHAR(20) UNIQUE NOT NULL,
    full_name VARCHAR(100) NOT NULL,
    dob VARCHAR(12) NOT NULL,
    id_number VARCHAR(20) UNIQUE NOT NULL,
    phone VARCHAR(20) UNIQUE NULL,
    email VARCHAR(120) UNIQUE NULL,
    password_hash VARCHAR(255) NULL,
    avatar_bytes BYTEA NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE cards (
    card_uid VARCHAR(32) PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    tier SMALLINT NOT NULL DEFAULT 0,
    puk_code VARCHAR(8) NOT NULL,
    has_pin BOOLEAN NOT NULL DEFAULT FALSE,
    pin_locked BOOLEAN NOT NULL DEFAULT FALSE,
    pin_tries SMALLINT NOT NULL DEFAULT 3,
    has_avatar BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    issued_by BIGINT NULL REFERENCES staff_accounts(id),
    issued_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE vehicles (
    vehicle_id VARCHAR(20) PRIMARY KEY,
    station_id BIGINT NOT NULL REFERENCES stations(id),
    model VARCHAR(100) NOT NULL,
    battery_serial VARCHAR(20) UNIQUE NOT NULL,
    battery_soc SMALLINT NOT NULL DEFAULT 100,
    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
    current_card_uid VARCHAR(32) NULL REFERENCES cards(card_uid),
    rented_at TIMESTAMP WITH TIME ZONE NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE rental_sessions (
    id BIGSERIAL PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES customers(id),
    card_uid VARCHAR(32) NOT NULL REFERENCES cards(card_uid),
    vehicle_id VARCHAR(20) NOT NULL REFERENCES vehicles(vehicle_id),
    battery_serial VARCHAR(20) NOT NULL,
    start_station_id BIGINT NOT NULL REFERENCES stations(id),
    end_station_id BIGINT NULL REFERENCES stations(id),
    checkout_at TIMESTAMP WITH TIME ZONE NOT NULL,
    return_at TIMESTAMP WITH TIME ZONE NULL,
    duration_sec INTEGER NULL,
    billed_minutes INTEGER NULL,
    tier_at_return SMALLINT NULL,
    discount_percent SMALLINT NULL,
    gross_fee INTEGER NULL,
    discount_amount INTEGER NULL,
    final_fee INTEGER NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE'
);

CREATE TABLE card_audit_logs (
    id BIGSERIAL PRIMARY KEY,
    card_uid VARCHAR(32) NULL REFERENCES cards(card_uid),
    actor_staff_id BIGINT NULL REFERENCES staff_accounts(id),
    actor_role VARCHAR(20) NOT NULL,
    action VARCHAR(50) NOT NULL,
    details TEXT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_cards_customer_id ON cards(customer_id);
CREATE INDEX idx_vehicles_station_id ON vehicles(station_id);
CREATE INDEX idx_rental_sessions_vehicle_status ON rental_sessions(vehicle_id, status);
CREATE INDEX idx_rental_sessions_checkout_at ON rental_sessions(checkout_at DESC);
CREATE INDEX idx_card_audit_logs_created_at ON card_audit_logs(created_at DESC);
