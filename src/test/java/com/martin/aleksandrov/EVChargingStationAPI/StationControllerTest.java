package com.martin.aleksandrov.EVChargingStationAPI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Import(MySqlTestConfiguration.class)
@Transactional
class StationControllerTest {
    private static final String BASE = "/api/v2/charging-stations";
    private static final String NEAR = BASE + "/search/nearby";
    private static final String UPDATE = """
            {"latitude":60,"longitude":10.1,"zipcode":"0012","version":0}
            """;
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;

    private ResultActions create(String id, String zip) throws Exception {
        return mvc.perform(post(BASE).contentType(APPLICATION_JSON).content("""
                {"uniqueId":"%s","latitude":0,"longitude":0,"zipcode":"%s"}
                """.formatted(id, zip)));
    }

    private ResultActions replace(String id, String body) throws Exception {
        return mvc.perform(put(BASE + "/{id}", id).contentType(APPLICATION_JSON).content(body));
    }

    private void problem(ResultActions result, int statusCode) throws Exception {
        result.andExpect(status().is(statusCode))
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(statusCode))
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @Test
    void createsReadsMovesAndDeletesAcrossApiVersions() throws Exception {
        create("ev 1", "0011").andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost" + BASE + "/ev%201"))
                .andExpect(jsonPath("$.version").value(0));
        mvc.perform(get(BASE + "/{id}", "ev 1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.zipcode").value("0011"));
        replace("ev 1", UPDATE).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.longitude").value(10.1));
        problem(replace("ev 1", UPDATE), 409);
        mvc.perform(get(NEAR + "?lat=60&lon=10&distanceInMeters=6000"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].distanceInMeters").value(closeTo(5560, 1)))
                .andExpect(jsonPath("$.content[0].uniqueId").value("ev 1"))
                .andExpect(jsonPath("$.content[0].zipcode").value("0012"));
        mvc.perform(get("/api/near-stations?lat=60&lon=10&distanceInMeters=6000"))
                .andExpect(jsonPath("$[0].uniqueId").value("ev 1"))
                .andExpect(jsonPath("$[0].distanceInMeters").doesNotExist())
                .andExpect(jsonPath("$[0].version").doesNotExist());
        mvc.perform(delete(BASE + "/{id}", "ev 1")).andExpect(status().isNoContent())
                .andExpect(content().string(""));
        problem(mvc.perform(get(BASE + "/{id}", "ev 1")), 404);
        problem(replace("ev 1", UPDATE), 404);
        problem(mvc.perform(delete(BASE + "/{id}", "ev 1")), 404);
    }

    @Test
    void listsAllPostalMatchesInStableOrderAndPaginatesTies() throws Exception {
        create("b", "0001").andExpect(status().isCreated());
        create("a", "0001").andExpect(status().isCreated());
        create("c", "1").andExpect(status().isCreated());
        mvc.perform(get(BASE + "?direction=desc"))
                .andExpect(jsonPath("$.size").value(20)).andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].uniqueId").value("c"));
        String query = BASE + "?zipcode=0001&size=1&sort=latitude&direction=desc&page=";
        mvc.perform(get(query + "0")).andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.totalPages").value(2)).andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false)).andExpect(jsonPath("$.content[0].uniqueId").value("a"));
        mvc.perform(get(query + "1")).andExpect(jsonPath("$.first").value(false))
                .andExpect(jsonPath("$.last").value(true)).andExpect(jsonPath("$.content[0].uniqueId").value("b"));
        mvc.perform(get(query + "2")).andExpect(jsonPath("$.page").value(2))
                .andExpect(jsonPath("$.content").isEmpty()).andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get(BASE + "?zipcode=unknown")).andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty()).andExpect(jsonPath("$.totalPages").value(0))
                .andExpect(jsonPath("$.last").value(true));
        mvc.perform(get(NEAR + "?lat=0&lon=0&distanceInMeters=0&size=1&page=2"))
                .andExpect(jsonPath("$.totalElements").value(3)).andExpect(jsonPath("$.last").value(true))
                .andExpect(jsonPath("$.content[0].distanceInMeters").value(0.0))
                .andExpect(jsonPath("$.content[0].uniqueId").value("c"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "page=2147483647", "size=0", "size=101", "size=text",
            "sort=point", "sort=id", "direction=up", "zipcode= "})
    void rejectsUnsupportedListParameters(String query) throws Exception {
        problem(mvc.perform(get(BASE + "?" + query)), 400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"lat=0&lon=1", "lon=0&distanceInMeters=1", "lat=0&distanceInMeters=1",
            "lat=NaN&lon=1&distanceInMeters=0", "lat=1&lon=Infinity&distanceInMeters=1",
            "lat=91&lon=1&distanceInMeters=1", "lat=1&lon=-180&distanceInMeters=1",
            "lat=1&lon=1&distanceInMeters=-1", "lat=1&lon=1&distanceInMeters=0.1",
            "lat=1&lon=1&distanceInMeters=1&sort=zipcode", "lat=1&lon=1&distanceInMeters=1&direction=desc",
            "lat=1&lon=1&distanceInMeters=1&size=101", "lat=1&lon=1&distanceInMeters=1&page=-1"})
    void rejectsInvalidSearch(String query) throws Exception {
        problem(mvc.perform(get(NEAR + "?" + query)), 400);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a/b", ".", "..", "a;b"})
    void rejectsUnaddressableIdentifiers(String id) throws Exception {
        problem(create(id, "123"), 400);
    }

    @Test
    void validatesRequestBodiesAndAllowsClosedCoordinateBounds() throws Exception {
        problem(create("blank", "  "), 400);
        problem(mvc.perform(post(BASE).contentType(APPLICATION_JSON).content("{")), 400);
        problem(replace("unknown", "{}"), 400);
        problem(replace("unknown", UPDATE.replace("10.1", "181")), 400);
        problem(replace("unknown", UPDATE.replace(":0}", ":-1}")), 400);
        problem(replace("unknown", UPDATE.replace(":0}", ":0.5}")), 400);
        mvc.perform(post(BASE).contentType(APPLICATION_JSON).content("""
                {"uniqueId":"pole","latitude":-90,"longitude":180,"zipcode":"00"}
                """)).andExpect(status().isCreated());
        mvc.perform(get(NEAR + "?lat=-90&lon=180&distanceInMeters=0"))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentCreatesAndUpdatesHaveOneWinnerPerVersion() throws Exception {
        try {
            race(201, i -> create("race", "001" + i));
            race(200, i -> replace("race", UPDATE.replace("0012", "002" + i)));
            mvc.perform(get(BASE + "/race")).andExpect(jsonPath("$.version").value(1))
                    .andExpect(jsonPath("$.zipcode").value(org.hamcrest.Matchers.oneOf("0020", "0021")));
        } finally {
            jdbc.update("DELETE FROM charging_station WHERE unique_id = 'race'");
        }
    }

    private interface Request {
        ResultActions send(int index) throws Exception;
    }

    private void race(int success, Request request) throws Exception {
        var barrier = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var results = executor.<ResultActions>invokeAll(List.of(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return request.send(0);
            }, () -> {
                barrier.await(10, TimeUnit.SECONDS);
                return request.send(1);
            }));
            var codes = new java.util.ArrayList<Integer>();
            for (var result : results) {
                var response = result.get();
                int code = response.andReturn().getResponse().getStatus();
                if (code == 409) {
                    problem(response, 409);
                }
                codes.add(code);
            }
            assertThat(codes).containsExactlyInAnyOrder(success, 409);
        }
    }

    @Test
    void documentsDistinctPageSchemasAndProblems() throws Exception {
        String paths = "$.paths['" + BASE;
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath(paths + "'].post.responses['201'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/StationView"))
                .andExpect(jsonPath(paths + "'].get.responses['400'].content['application/problem+json'].schema['$ref']")
                        .value("#/components/schemas/ProblemDetail"))
                .andExpect(jsonPath(paths + "/search/nearby'].get.responses['200'].content['application/json'].schema['$ref']")
                        .value("#/components/schemas/StationPageNearbyStation"))
                .andExpect(jsonPath("$.components.schemas.StationPageStationView.properties.content.items['$ref']")
                        .value("#/components/schemas/StationView"))
                .andExpect(jsonPath("$.components.schemas.ChargingStationDto.properties.uniqueId.minLength").value(1))
                .andExpect(jsonPath("$.components.schemas.ChargingStationDto.properties.zipcode.minLength").value(1))
                .andExpect(jsonPath("$.components.schemas.UpdateStation.properties.zipcode.minLength").value(1))
                .andExpect(jsonPath("$.components.schemas.NearbyStation.properties.distanceInMeters.type").value("number"));
    }
}
