CREATE TABLE batteries (
    battery_serial VARCHAR(20) PRIMARY KEY,
    station_id BIGINT NOT NULL REFERENCES stations(id),
    soc SMALLINT NOT NULL DEFAULT 100 CHECK (soc BETWEEN 0 AND 100),
    status VARCHAR(20) NOT NULL DEFAULT 'AVAILABLE',
    vehicle_id VARCHAR(20) REFERENCES vehicles(vehicle_id) ON DELETE SET NULL,
    cycle_count INT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_batteries_station_status ON batteries(station_id, status);

INSERT INTO batteries (battery_serial, station_id, soc, status, vehicle_id, cycle_count)
SELECT v.battery_serial, v.station_id, v.battery_soc, 'IN_USE', v.vehicle_id, 0
FROM vehicles v
WHERE v.battery_serial IS NOT NULL AND v.station_id IS NOT NULL;

INSERT INTO batteries (battery_serial, station_id, soc, status, vehicle_id, cycle_count)
SELECT s_bat.serial, st.id, 100, 'AVAILABLE', NULL, 0
FROM stations st
CROSS JOIN (
    SELECT 'BAT-CAB-0001' AS serial UNION ALL
    SELECT 'BAT-CAB-0002' UNION ALL
    SELECT 'BAT-CAB-0003' UNION ALL
    SELECT 'BAT-CAB-0004' UNION ALL
    SELECT 'BAT-CAB-0005' UNION ALL
    SELECT 'BAT-CAB-0006'
) s_bat
WHERE st.code = 'ST-HN-01';
