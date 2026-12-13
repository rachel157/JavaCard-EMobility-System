-- Xanh-SM E-Mobility Smart Card System: Default Seed Data

INSERT INTO stations (code, name, address, latitude, longitude, status)
VALUES ('ST-HN-01', 'Trạm Xanh-SM Cầu Giấy', '144 Xuân Thủy, Cầu Giấy, Hà Nội', 21.0368, 105.7826, 'ACTIVE');

-- Default accounts:
--   admin    / Admin@123 (ADMIN)
--   nhanvien / Staff@123 (STAFF, ST-HN-01)
INSERT INTO staff_accounts (username, password_hash, full_name, role, station_id, active)
VALUES (
    'admin',
    '$2a$10$8axxp2Lb4FZ8PgCCmSuwy.YrEVs/33RlLOU7fWfnauTqSOlaILH8W',
    'Quản trị viên Xanh-SM',
    'ADMIN',
    NULL,
    TRUE
);

INSERT INTO staff_accounts (username, password_hash, full_name, role, station_id, active)
VALUES (
    'nhanvien',
    '$2a$10$2KQm6oA3fiyqB1eiueLv/.Ru9EIlUFKQzdyzYLTUgqJJg7HMVVhES',
    'Nhân viên Quầy Cầu Giấy',
    'STAFF',
    (SELECT id FROM stations WHERE code = 'ST-HN-01'),
    TRUE
);

INSERT INTO vehicles (vehicle_id, station_id, model, battery_serial, battery_soc, status)
VALUES
    ('EV-HN-001', (SELECT id FROM stations WHERE code = 'ST-HN-01'), 'VinFast Evo200', 'BAT-2026-0001', 96, 'AVAILABLE'),
    ('EV-HN-002', (SELECT id FROM stations WHERE code = 'ST-HN-01'), 'VinFast Feliz S', 'BAT-2026-0002', 92, 'AVAILABLE'),
    ('EV-HN-003', (SELECT id FROM stations WHERE code = 'ST-HN-01'), 'Dat Bike Quantum', 'BAT-2026-0003', 89, 'AVAILABLE'),
    ('EV-HN-004', (SELECT id FROM stations WHERE code = 'ST-HN-01'), 'VinFast Klara S', 'BAT-2026-0004', 98, 'AVAILABLE');
