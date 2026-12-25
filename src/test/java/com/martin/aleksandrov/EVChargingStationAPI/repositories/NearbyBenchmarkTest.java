package com.martin.aleksandrov.EVChargingStationAPI.repositories;

import com.martin.aleksandrov.EVChargingStationAPI.MySqlTestConfiguration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

@Tag("benchmark")
@SpringBootTest
@Import(MySqlTestConfiguration.class)
class NearbyBenchmarkTest {
    private static final String DISTANCE = "ST_Distance_Sphere(point, ST_SRID(Point(:lon, :lat), 4326))";
    private static final String EXACT = " FROM charging_station WHERE " + DISTANCE + " <= :radius";
    private static final String ORIGINAL = "SELECT *" + EXACT + " LIMIT 100";
    private static final String REFERENCE = "SELECT unique_id, latitude, longitude, zipcode, " + DISTANCE
            + " AS metres" + EXACT + " ORDER BY metres, unique_id LIMIT :limit OFFSET :offset";
    private static final int RUNS = 30;
    private static final int WARMUP = 5;
    private final Random random = new Random(4326);
    private final NearbyQuery query = NearbyQuery.within(42.975938, 25.126348, 10_000);

    @Autowired private JdbcTemplate jdbc;
    @Autowired private NamedParameterJdbcTemplate named;

    @Test
    void compare() {
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM charging_station", Long.class)).isZero();
        int loaded = 0;
        for (int size : List.of(1_000, 10_000, 100_000)) {
            if (size == 100_000 && !Boolean.getBoolean("largeBenchmark")) {
                break;
            }
            while (loaded < size) {
                insertBatch(loaded);
                loaded += 500;
            }
            jdbc.queryForList("ANALYZE TABLE charging_station");
            var all = query.pageParameters(0, size);
            var expected = named.queryForList(REFERENCE, all);
            assertThat(named.queryForList(query.rowsSql(), all)).isEqualTo(expected);
            assertThat(named.queryForObject(query.countSql(), all, Long.class)).isEqualTo((long) expected.size());
            System.out.printf("DATASET %,d MATCHES %d%n", size, expected.size());

            var args = query.pageParameters(0, 20);
            for (String sql : List.of(ORIGINAL, REFERENCE, query.rowsSql(), "SELECT COUNT(*)" + EXACT, query.countSql())) {
                System.out.println(named.queryForObject("EXPLAIN ANALYZE " + sql, args, String.class));
            }
            measure("page", REFERENCE, query.rowsSql(), args);
            measure("count", "SELECT COUNT(*)" + EXACT, query.countSql(), args);
        }
    }

    private void measure(String label, String reference, String optimized, Map<String, Object> args) {
        long[] full = new long[RUNS];
        long[] indexed = new long[RUNS];
        for (int i = -WARMUP; i < RUNS; i++) {
            int slot = Math.max(i, 0);
            if (i % 2 == 0) {
                full[slot] = time(reference, args);
                indexed[slot] = time(optimized, args);
            } else {
                indexed[slot] = time(optimized, args);
                full[slot] = time(reference, args);
            }
        }
        report(label + " reference", full);
        report(label + " optimized", indexed);
    }

    private long time(String sql, Map<String, Object> args) {
        long start = System.nanoTime();
        named.queryForList(sql, args);
        return System.nanoTime() - start;
    }

    private void report(String label, long[] times) {
        Arrays.sort(times);
        double median = (times[RUNS / 2 - 1] + times[RUNS / 2]) / 2e6;
        double p95 = times[(int) Math.ceil(RUNS * 0.95) - 1] / 1e6;
        System.out.printf(Locale.ROOT, "LATENCY %s median %.3f ms p95 %.3f ms%n", label, median, p95);
    }

    private void insertBatch(int start) {
        List<Object[]> rows = new ArrayList<>();
        for (int i = start; i < start + 500; i++) {
            boolean clustered = i % 5 == 0;
            double lat = clustered ? 42.975938 + random.nextDouble() - 0.5 : random.nextDouble() * 178 - 89;
            double lon = clustered ? 25.126348 + random.nextDouble() - 0.5 : random.nextDouble() * 358 - 179;
            rows.add(new Object[]{new UUID(0, i).toString(), "s" + i, lat, lon, lon, lat});
        }
        jdbc.batchUpdate("""
                INSERT INTO charging_station (id, unique_id, zipcode, latitude, longitude, point)
                VALUES (?, ?, '0001', ?, ?, ST_SRID(Point(?, ?), 4326))
                """, rows);
    }
}
