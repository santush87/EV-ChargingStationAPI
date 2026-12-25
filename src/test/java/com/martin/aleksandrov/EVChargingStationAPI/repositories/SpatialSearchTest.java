package com.martin.aleksandrov.EVChargingStationAPI.repositories;

import com.martin.aleksandrov.EVChargingStationAPI.MySqlTestConfiguration;
import com.martin.aleksandrov.EVChargingStationAPI.models.dtos.NearbyStation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(MySqlTestConfiguration.class)
@Transactional
class SpatialSearchTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private NearbyStationRepository repository;

    private void insert(String id, double lat, double lon) {
        jdbc.update("""
                INSERT INTO charging_station (id, unique_id, zipcode, latitude, longitude, point)
                VALUES (UUID(), ?, '0005', ?, ?, ST_SRID(Point(?, ?), 4326))
                """, id, lat, lon, lon, lat);
    }

    @Test
    void freshSchemaHasBothMigrationsAndRestrictedSpatialIndex() {
        assertThat(jdbc.queryForList("""
                SELECT version FROM flyway_schema_history
                WHERE type = 'SQL' AND success ORDER BY installed_rank
                """, String.class)).containsExactly("1", "2");
        assertThat(jdbc.queryForObject("""
                SELECT srs_id FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = 'charging_station'
                  AND column_name = 'point' AND data_type = 'point' AND is_nullable = 'NO'
                """, Integer.class)).isEqualTo(4326);
        assertThat(jdbc.queryForList("""
                SELECT DISTINCT index_name FROM information_schema.statistics
                WHERE table_schema = DATABASE() AND table_name = 'charging_station'
                  AND (index_type = 'SPATIAL' OR index_name = 'idx_station_zip_id')
                """, String.class)).containsExactlyInAnyOrder("idx_station_point", "idx_station_zip_id");
        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO charging_station (id, unique_id, zipcode, latitude, longitude, point)
                VALUES (UUID(), 'invalid', '0005', 0, 0, Point(0,0))
                """)).isInstanceOf(DataAccessException.class).hasMessageContaining("SRID");
    }

    @ParameterizedTest
    @CsvSource({
            "0, 0, 0", "0, 0, 1000", "60, 10, 6000", "89.99, 70, 800",
            "89.99, 70, 4000", "-89.99, -10, 4000", "90, 0, 2000", "-90, 180, 2000",
            "0, 179.99, 4000", "0, -179.99, 4000", "0, 180, 0",
            "10, -5, 8000000", "0, 0, 2147483647"
    })
    void matchesFullScanAtGeographicalExtremes(double lat, double lon, int radius) {
        insert("centre", lat, lon);
        insert("east", 0, 179.99);
        insert("west", 0, -179.99);
        insert("north", 89.99, -110);
        insert("south", -89.99, 170);
        insert("east-of-centre", 60, 10.1);
        insert("inside", 0, Math.toDegrees(999.9999 / 6371008.77141506));
        insert("outside", 0, Math.toDegrees(1000.0001 / 6371008.77141506));
        insert("high-latitude", 89.99, 110);
        insert("corner", 0.008, 0.008);
        var reference = jdbc.queryForList("""
                SELECT unique_id FROM charging_station
                WHERE ST_Distance_Sphere(point, ST_SRID(Point(?, ?), 4326)) <= ?
                ORDER BY ST_Distance_Sphere(point, ST_SRID(Point(?, ?), 4326)), unique_id
                """, String.class, lon, lat, radius, lon, lat);
        var page = repository.search(lat, lon, radius, 0, 100);
        assertThat(page.content()).extracting(NearbyStation::uniqueId).containsExactlyElementsOf(reference);
        assertThat(page.totalElements()).isEqualTo(reference.size());
        assertThat(page.content()).extracting(NearbyStation::distanceInMeters).isSorted();
    }

    @Test
    void farthestLongitudeOfASphericalCapIsNotAtTheCentreLatitude() {
        // A 1,000 km search at 70 degrees extends past the parallel-based approximation.
        // Construct a point just inside the cap at the tangent meridian.
        double centre = Math.toRadians(70);
        double angle = 999_999.0 / 6_371_008.77141506;
        double lat = Math.toDegrees(Math.asin(Math.sin(centre) / Math.cos(angle)));
        double lon = Math.toDegrees(Math.asin(Math.sin(angle) / Math.cos(centre)));
        assertThat(lon).isGreaterThan(Math.toDegrees(angle / Math.cos(centre)));
        insert("tangent", lat, lon);
        var page = repository.search(70, 0, 1_000_000, 0, 20);
        assertThat(page.content()).singleElement().satisfies(station ->
                assertThat(station.distanceInMeters()).isCloseTo(999_999.0, within(0.01)));
        assertThat(repository.search(70, 0, 999_998, 0, 20).content()).isEmpty();
    }

    @Test
    void exactFilterRejectsTheBoundingBoxCornerAndDoesNotRoundBeforeComparing() {
        double radius = 6_371_008.77141506;
        insert("inside", 0, Math.toDegrees(999.9999 / radius));
        insert("outside", 0, Math.toDegrees(1000.0001 / radius));
        insert("corner", 0.008, 0.008);
        var page = repository.search(0, 0, 1000, 0, 20);
        assertThat(page.content()).extracting(NearbyStation::uniqueId).containsExactly("inside");
        assertThat(page.totalElements()).isOne();
    }

    @Test
    void nearestHundredPrecedeFartherRowsAndEqualDistancesHaveStablePages() {
        for (int i = 0; i < 101; i++) {
            insert("far-%03d".formatted(i), 0, 0.01);
        }
        insert("nearest", 0, 0);
        insert("corner-outside-circle", 0.012, 0.012);
        var first = repository.search(0, 0, 1500, 0, 100);
        var last = repository.search(0, 0, 1500, 1, 100);
        assertThat(first.totalElements()).isEqualTo(102);
        assertThat(first.content()).hasSize(100).extracting(NearbyStation::uniqueId)
                .startsWith("nearest", "far-000").endsWith("far-098");
        assertThat(repository.nearest(0, 0, 1500)).isEqualTo(first.content());
        assertThat(last.content()).extracting(NearbyStation::uniqueId).containsExactly("far-099", "far-100");
        assertThat(last.totalPages()).isEqualTo(2);
        assertThat(last.last()).isTrue();
        var beyond = repository.search(0, 0, 1500, 2, 100);
        assertThat(beyond.content()).isEmpty();
        assertThat(beyond.totalElements()).isEqualTo(102);
    }
}
