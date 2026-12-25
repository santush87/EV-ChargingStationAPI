-- Preserve existing UUIDs and the unique key, including its legacy Hibernate name.
ALTER TABLE charging_station
    MODIFY id VARCHAR(36) NOT NULL,
    MODIFY unique_id VARCHAR(255) NOT NULL,
    MODIFY point POINT NOT NULL SRID 4326,
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_station_lat CHECK (latitude BETWEEN -90 AND 90),
    ADD CONSTRAINT chk_station_lon CHECK (longitude > -180 AND longitude <= 180),
    ADD CONSTRAINT chk_station_id CHECK (CHAR_LENGTH(TRIM(unique_id)) > 0),
    ADD CONSTRAINT chk_station_zip CHECK (CHAR_LENGTH(TRIM(zipcode)) > 0),
    ADD INDEX idx_station_zip_id (zipcode, unique_id),
    ADD SPATIAL INDEX idx_station_point (point);
