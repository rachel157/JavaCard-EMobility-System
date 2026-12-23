-- Seed spare AVAILABLE cabinet batteries for ST-HN-02 (Hoan Kiem) and ST-HN-03 (My Dinh)
INSERT INTO batteries (battery_serial, station_id, soc, status, vehicle_id, cycle_count)
SELECT s_bat.serial, st.id, 100, 'AVAILABLE', NULL, 0
FROM stations st
CROSS JOIN (
    SELECT 'BAT-HK-0001' AS serial UNION ALL
    SELECT 'BAT-HK-0002' UNION ALL
    SELECT 'BAT-HK-0003' UNION ALL
    SELECT 'BAT-HK-0004'
) s_bat
WHERE st.code = 'ST-HN-02'
  AND NOT EXISTS (SELECT 1 FROM batteries b WHERE b.battery_serial = s_bat.serial);

INSERT INTO batteries (battery_serial, station_id, soc, status, vehicle_id, cycle_count)
SELECT s_bat.serial, st.id, 100, 'AVAILABLE', NULL, 0
FROM stations st
CROSS JOIN (
    SELECT 'BAT-MD-0001' AS serial UNION ALL
    SELECT 'BAT-MD-0002' UNION ALL
    SELECT 'BAT-MD-0003' UNION ALL
    SELECT 'BAT-MD-0004'
) s_bat
WHERE st.code = 'ST-HN-03'
  AND NOT EXISTS (SELECT 1 FROM batteries b WHERE b.battery_serial = s_bat.serial);
