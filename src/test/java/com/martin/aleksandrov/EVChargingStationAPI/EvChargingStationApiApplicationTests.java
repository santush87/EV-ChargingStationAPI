package com.martin.aleksandrov.EVChargingStationAPI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(MySqlTestConfiguration.class)
@Transactional
class EvChargingStationApiApplicationTests {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void documentsTheStationAndRadiusContracts() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("EV Charging Station API"))
                .andExpect(jsonPath("$.paths['/api/create'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/create'].post.responses['400']").exists())
                .andExpect(jsonPath("$.paths['/api/near-stations'].get.parameters.length()").value(3))
                .andExpect(jsonPath("$.paths['/api/charging-station'].get.responses['409']").exists())
                .andExpect(jsonPath("$.paths['/api/charging-station/delete'].delete.responses['404']").exists());
    }

    @Test
    void documentsJsonErrorsSeparatelyFromSearchResults() throws Exception {
        String responses = "$.paths['/api/near-stations'].get.responses";
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath(responses + "['200'].content['application/json'].schema.type").value("array"))
                .andExpect(jsonPath(responses + "['400'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/ApiError"))
                .andExpect(jsonPath("$.components.schemas.ApiError.properties.status.type").value("integer"));
    }

    @Test
    void servesSwaggerUi() throws Exception {
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("swagger-ui")));
    }

    @Test
    void longitudeAtSixtyDegreesLatitudeIsAboutHalfTheEquatorialDistance() throws Exception {
        create("60.0", "10.1").andExpect(status().isCreated()).andExpect(content().string(""));

        // The service flushes the write before the JDBC search reads MySQL's stored point.
        near("60", "10", 5000).andExpect(status().isOk()).andExpect(content().json("[]"));
        near("60", "10", 6000).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].uniqueId").value("station"))
                .andExpect(jsonPath("$[0].latitude").value(60.0))
                .andExpect(jsonPath("$[0].longitude").value(10.1));

        var stored = jdbc.queryForMap("""
                SELECT ST_SRID(point) AS srid, ST_Latitude(point) AS lat, ST_Longitude(point) AS lon
                FROM charging_station WHERE unique_id = 'station'
                """);
        assertThat(((Number) stored.get("srid")).intValue()).isEqualTo(4326);
        assertThat((Double) stored.get("lat")).isCloseTo(60.0, within(1e-8));
        assertThat((Double) stored.get("lon")).isCloseTo(10.1, within(1e-8));
    }

    @Test
    void publicIdentifierDoesNotOverrideGeneratedPrimaryKey() throws Exception {
        create("60", "10").andExpect(status().isCreated());
        mvc.perform(get("/api/all")).andExpect(jsonPath("$[0].uniqueId").value("station"))
                .andExpect(jsonPath("$[0].id").doesNotExist());
        String id = jdbc.queryForObject("SELECT id FROM charging_station WHERE unique_id = 'station'", String.class);
        assertThat(UUID.fromString(id).toString()).isEqualTo(id);
    }

    @Test
    void ambiguousZipcodeReturnsConflictInsteadOfChoosingAnArbitraryStation() throws Exception {
        create("60", "10").andExpect(status().isCreated());
        mvc.perform(post("/api/create").contentType(APPLICATION_JSON).content("""
                {"uniqueId":"second","latitude":61,"longitude":11,"zipcode":"1234"}
                """)).andExpect(status().isCreated());
        mvc.perform(get("/api/charging-station").param("zipcode", "1234"))
                .andExpect(status().isConflict());
    }

    @Test
    void zeroRadiusIncludesTheCentre() throws Exception {
        create("0", "0").andExpect(status().isCreated());
        near("0", "0", 0).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].uniqueId").value("station"));
    }

    @ParameterizedTest
    @CsvSource({"91, 10", "-91, 10", "60, 181", "60, -180", "null, 10", "60, null"})
    void rejectsInvalidStationCoordinates(String lat, String lon) throws Exception {
        create(lat, lon).andExpect(status().isBadRequest());
        mvc.perform(get("/api/all")).andExpect(content().json("[]"));
    }

    @ParameterizedTest
    @CsvSource({"91, 10, 1", "-91, 10, 1", "60, 181, 1", "60, -180, 1",
            "NaN, 10, 1", "60, Infinity, 1", "60, 10, -1"})
    void rejectsInvalidSearch(String lat, String lon, int radius) throws Exception {
        near(lat, lon, radius).andExpect(status().isBadRequest());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void rejectsDuplicateIdWithoutReplacingTheStation() throws Exception {
        try {
            create("60", "10").andExpect(status().isCreated());
            create("61", "11").andExpect(status().isBadRequest());
            mvc.perform(get("/api/charging-station/station")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.latitude").value(60.0));
        } finally {
            jdbc.update("DELETE FROM charging_station WHERE unique_id = 'station'");
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void simultaneousCreatesWithTheSameIdHaveOnlyOneWinner() throws Exception {
        var barrier = new CyclicBarrier(2);
        Callable<Integer> request = () -> {
            barrier.await(10, TimeUnit.SECONDS);
            return create("60", "10").andReturn().getResponse().getStatus();
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(request);
            var second = executor.submit(request);
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(201, 400);
        } finally {
            jdbc.update("DELETE FROM charging_station WHERE unique_id = 'station'");
        }
    }

    @Test
    void rejectsAnIdLongerThanTheDatabaseColumn() throws Exception {
        mvc.perform(post("/api/create").contentType(APPLICATION_JSON).content("""
                {"uniqueId":"%s","latitude":60,"longitude":10,"zipcode":"1234"}
                """.formatted("x".repeat(256)))).andExpect(status().isBadRequest());
    }

    @Test
    void lookupByZipcodeAndDeleteById() throws Exception {
        create("60", "10").andExpect(status().isCreated());
        mvc.perform(get("/api/charging-station").param("zipcode", "1234"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.uniqueId").value("station"));
        mvc.perform(delete("/api/charging-station/delete").param("uniqueId", "station"))
                .andExpect(status().isOk()).andExpect(content().string(""));
        mvc.perform(get("/api/all")).andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void rejectsMissingIdAndZipcode() throws Exception {
        mvc.perform(post("/api/create").contentType(APPLICATION_JSON).content("""
                {"latitude":60,"longitude":10}
                """)).andExpect(status().isBadRequest());
    }

    @Test
    void requiresAnIntegerRadius() throws Exception {
        mvc.perform(get("/api/near-stations").param("lat", "60").param("lon", "10"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/near-stations").param("lat", "60").param("lon", "10")
                        .param("distanceInMeters", "0.5"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingLookupsHaveEmptyBodiesAndMissingDeleteReturnsNotFound() throws Exception {
        mvc.perform(get("/api/charging-station/unknown"))
                .andExpect(status().isOk()).andExpect(content().string(""));
        mvc.perform(get("/api/charging-station").param("zipcode", "1234"))
                .andExpect(status().isOk()).andExpect(content().string(""));
        mvc.perform(delete("/api/charging-station/delete").param("uniqueId", "unknown"))
                .andExpect(status().isNotFound());
    }

    private ResultActions create(String lat, String lon) throws Exception {
        return mvc.perform(post("/api/create").contentType(APPLICATION_JSON).content("""
                {"uniqueId":"station","latitude":%s,"longitude":%s,"zipcode":"1234"}
                """.formatted(lat, lon)));
    }

    private ResultActions near(String lat, String lon, int radius) throws Exception {
        return mvc.perform(get("/api/near-stations").param("lat", lat).param("lon", lon)
                .param("distanceInMeters", Integer.toString(radius)));
    }
}
