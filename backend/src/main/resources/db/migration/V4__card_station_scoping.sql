-- Xanh-SM E-Mobility Smart Card System: Station Scoping for Issued Cards
-- Compatible with PostgreSQL 17/18 and H2 (MODE=PostgreSQL)

ALTER TABLE cards ADD COLUMN station_id BIGINT NULL REFERENCES stations(id);

UPDATE cards
SET station_id = (
    SELECT sa.station_id
    FROM staff_accounts sa
    WHERE sa.id = cards.issued_by
)
WHERE issued_by IS NOT NULL;

UPDATE cards
SET station_id = (
    SELECT s.id
    FROM stations s
    ORDER BY s.id ASC
    LIMIT 1
)
WHERE station_id IS NULL;

CREATE INDEX idx_cards_station_id ON cards(station_id);
