# Radius search on MySQL 8.4.11

## Reproduce

Run from the repository root with JDK 25 and Docker running. Each invocation starts an isolated MySQL Testcontainer, applies the production Flyway migrations and discards its synthetic data on exit. The benchmark is opt-in and excluded from `test` and `build`.

```sh
./gradlew benchmark --max-workers=2
# Include 100,000 rows only with enough free disk and memory
./gradlew benchmark -PlargeBenchmark --max-workers=2
```

[NearbyBenchmarkTest](../src/test/java/com/martin/aleksandrov/EVChargingStationAPI/repositories/NearbyBenchmarkTest.java) prints the plans, match counts and timings. The measured run used a MacBook Air M4, 16 GiB RAM, macOS arm64, Docker Desktop with Engine 29.8.1, the native arm64 MySQL image, Java 25.0.3 and Gradle 9.3.1 with two workers.

## Method

The table grows in batches of 500 using Java `Random(4326)` and deterministic UUIDs. Every fifth row falls within ±0.5° of (42.975938, 25.126348). Other rows use independent uniform coordinates in latitude [−89, 89) and longitude [−179, 179). Each stage runs `ANALYZE TABLE`, then searches a 10,000 m radius around that centre.

The original query uses only `ST_Distance_Sphere(...) <= :radius LIMIT 100`. It can stop after any 100 matches. Its plan is useful context, but its results are unsuitable for a nearest-page latency comparison.

The timed reference scans using the same exact distance predicate, projection, ordering by distance and ID, offset 0 and limit 20 as the [production query](../src/main/java/com/martin/aleksandrov/EVChargingStationAPI/repositories/NearbyQuery.java). Only the production query prefilters by an indexed bounding rectangle. The benchmark verifies **every** ordered result including its distance and the exact total before timing. It measures the page and count separately, alternating execution order for five warm-up pairs and 30 measured pairs each. Elapsed time includes JDBC, local Docker networking and row mapping. Median averages the middle two samples. P95 uses nearest rank.

## Measurements

Times in milliseconds are median / P95. Rows are actual scan iterator outputs from `EXPLAIN ANALYZE`. They indicate how many candidates reached the filter, not a separate server-wide rows-examined counter.

| Stations | Matches | Full scan → index candidates | Page, scan | Page, indexed | Count, scan | Count, indexed |
| ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| 1,000 | 10 | 1,000 → 10 | 4.820 / 5.407 | 0.842 / 1.237 | 4.312 / 4.695 | 0.506 / 1.365 |
| 10,000 | 61 | 10,000 → 89 | 42.023 / 63.284 | 2.332 / 5.217 | 40.196 / 59.259 | 1.574 / 2.951 |
| 100,000 | 685 | 100,000 → 883 | 410.709 / 541.639 | 16.686 / 25.054 | 401.453 / 463.109 | 11.139 / 14.105 |

### Execution plans

Condensed `EXPLAIN ANALYZE` for 100,000 stations. Each iterator ran once. Times here are individual plan measurements, separate from the JDBC samples.

```text
Original, unordered
  Limit 100 (65.7 ms)
    Exact filter (100 rows)
      Table scan (14,781 rows before early stop)
Ordered reference
  Limit 20 (453 ms)
    Sort by metres, unique_id
      Exact filter (685 rows)
        Table scan (100,000 rows)
Ordered with bounding box
  Limit 20 (16.1 ms)
    Sort by metres, unique_id
      MBRIntersects and exact filter (685 rows)
        Index range scan using idx_station_point (883 rows)
```

Both count plans used the corresponding scan and filter without a sort. MySQL estimated only one spatial candidate at 100,000 rows, far below the observed 883. The spatial range scan reduced work for this selective query even with that estimation error. MySQL still sorts matches and the API also pays for an exact count.

These are single-client warm measurements on synthetic data. They exclude HTTP, concurrent writes, cold starts and deep pages. Larger radii or denser clusters can reduce selectivity. Searches touching a pole or crossing the antimeridian deliberately use the exact scan. Index maintenance also adds write cost. Recheck plans on the target distribution before extrapolating.
