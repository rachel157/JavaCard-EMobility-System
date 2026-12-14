-- V3: Seed additional Hanoi stations with real coordinates and EVs (idempotent on PostgreSQL & H2)

INSERT INTO stations (code, name, address, latitude, longitude, status)
SELECT 'ST-HN-02', 'Trạm Xanh-SM Hoàn Kiếm', '75 Đinh Tiên Hoàng, Hoàn Kiếm, Hà Nội', 21.0285, 105.8542, 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM stations WHERE code = 'ST-HN-02');

INSERT INTO stations (code, name, address, latitude, longitude, status)
SELECT 'ST-HN-03', 'Trạm Xanh-SM Mỹ Đình', '18 Phạm Hùng, Nam Từ Liêm, Hà Nội', 21.0288, 105.7785, 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM stations WHERE code = 'ST-HN-03');

INSERT INTO stations (code, name, address, latitude, longitude, status)
SELECT 'ST-HN-04', 'Trạm Xanh-SM Đống Đa', '54 Nguyễn Chí Thanh, Đống Đa, Hà Nội', 21.0235, 105.8096, 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM stations WHERE code = 'ST-HN-04');

INSERT INTO stations (code, name, address, latitude, longitude, status)
SELECT 'ST-HN-05', 'Trạm Xanh-SM Hồ Tây', '614 Lạc Long Quân, Tây Hồ, Hà Nội', 21.0725, 105.8148, 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM stations WHERE code = 'ST-HN-05');

INSERT INTO vehicles (vehicle_id, station_id, model, battery_serial, battery_soc, status)
SELECT 'EV-HN-005', (SELECT id FROM stations WHERE code = 'ST-HN-02'), 'VinFast Evo200', 'BAT-2026-0005', 95, 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM vehicles WHERE vehicle_id = 'EV-HN-005');

INSERT INTO vehicles (vehicle_id, station_id, model, battery_serial, battery_soc, status)
SELECT 'EV-HN-006', (SELECT id FROM stations WHERE code = 'ST-HN-02'), 'VinFast Feliz S', 'BAT-2026-0006', 88, 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM vehicles WHERE vehicle_id = 'EV-HN-006');

INSERT INTO vehicles (vehicle_id, station_id, model, battery_serial, battery_soc, status)
SELECT 'EV-HN-007', (SELECT id FROM stations WHERE code = 'ST-HN-03'), 'VinFast Klara S', 'BAT-2026-0007', 94, 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM vehicles WHERE vehicle_id = 'EV-HN-007');

INSERT INTO vehicles (vehicle_id, station_id, model, battery_serial, battery_soc, status)
SELECT 'EV-HN-008', (SELECT id FROM stations WHERE code = 'ST-HN-03'), 'Dat Bike Quantum', 'BAT-2026-0008', 91, 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM vehicles WHERE vehicle_id = 'EV-HN-008');

INSERT INTO vehicles (vehicle_id, station_id, model, battery_serial, battery_soc, status)
SELECT 'EV-HN-009', (SELECT id FROM stations WHERE code = 'ST-HN-04'), 'VinFast Evo200', 'BAT-2026-0009', 97, 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM vehicles WHERE vehicle_id = 'EV-HN-009');

INSERT INTO vehicles (vehicle_id, station_id, model, battery_serial, battery_soc, status)
SELECT 'EV-HN-010', (SELECT id FROM stations WHERE code = 'ST-HN-05'), 'VinFast Feliz S', 'BAT-2026-0010', 86, 'AVAILABLE'
WHERE NOT EXISTS (SELECT 1 FROM vehicles WHERE vehicle_id = 'EV-HN-010');
