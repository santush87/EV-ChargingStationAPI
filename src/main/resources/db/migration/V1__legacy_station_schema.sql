-- Layout created by the original Hibernate application on MySQL 8.4.
CREATE TABLE charging_station (
    id VARCHAR(255) NOT NULL,
    latitude DOUBLE NOT NULL,
    longitude DOUBLE NOT NULL,
    point GEOMETRY NOT NULL,
    unique_id VARCHAR(255),
    zipcode VARCHAR(255) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_station_unique_id (unique_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
