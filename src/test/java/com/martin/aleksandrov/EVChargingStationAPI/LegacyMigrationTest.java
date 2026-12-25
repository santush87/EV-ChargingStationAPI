package com.martin.aleksandrov.EVChargingStationAPI;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.assertj.core.api.Assertions.*;

class LegacyMigrationTest {

    @Test
    void refusesUnknownSchemaThenUpgradesAnExplicitlyVerifiedLegacyCopy() {
        try (var mysql = MySqlTestConfiguration.newDatabase()) {
            mysql.start();
            var dataSource = new DriverManagerDataSource(mysql.getJdbcUrl(), mysql.getUsername(), mysql.getPassword());
            var jdbc = new JdbcTemplate(dataSource);
            new ResourceDatabasePopulator(new ClassPathResource("db/migration/V1__legacy_station_schema.sql"))
                    .execute(dataSource);
            jdbc.execute("ALTER TABLE charging_station RENAME INDEX uk_station_unique_id TO UKlqttjy1mwjf8xf0ugeqqjbken");
            jdbc.update("""
                    INSERT INTO charging_station (id, unique_id, latitude, longitude, zipcode, point)
                    VALUES ('8c563902-8338-48ef-a896-d5bd40117ed7', 'legacy', 60, 10.1, '0012',
                            ST_SRID(Point(10.1, 60), 4326))
                    """);
            var flyway = Flyway.configure().dataSource(dataSource).baselineVersion("1").load();
            assertThatThrownBy(flyway::migrate).isInstanceOf(FlywayException.class).hasMessageContaining("non-empty");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM charging_station", Integer.class)).isOne();

            // Only this disposable, known V1 fixture is explicitly marked as version 1.
            flyway.baseline();
            assertThat(flyway.migrate().migrationsExecuted).isOne();
            flyway.validate();
            assertThat(flyway.migrate().migrationsExecuted).isZero();
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM charging_station
                    WHERE id = '8c563902-8338-48ef-a896-d5bd40117ed7' AND unique_id = 'legacy'
                      AND zipcode = '0012' AND version = 0 AND ST_SRID(point) = 4326
                      AND ST_Distance_Sphere(point, ST_SRID(Point(10,60),4326)) BETWEEN 5559 AND 5561
                    """, Integer.class)).isOne();
        }
    }
}
