# EV Charging Station API

Register EV charging stations, update their locations and find the nearest stations within a radius. A driver can search from a map position, page through stations in distance order or look up a postal code. MySQL performs the geographical filtering, distance calculation, count and ordering.

## Quick start

Use Docker with Compose v2.20 or newer. From a clean checkout with ports 8080 and 3307 available, run

```sh
docker compose up --build
```

Compose starts a MySQL 8.4.11 database, waits for a successful SQL health check and starts the Java 25 API. Flyway initializes an empty database. No local JDK or seed data is required. Wait for `Started EvChargingStationApiApplication`, then run the following in a second terminal. The first call should return `[]` on an empty database.

```sh
base=http://127.0.0.1:8080/api
curl -fsS "$base/all"
```

[Swagger UI](http://127.0.0.1:8080/swagger-ui/index.html) and [OpenAPI JSON](http://127.0.0.1:8080/v3/api-docs) describe both versions. For an automated walkthrough, import the [Postman collection](docs/Charging%20stations%20API.postman_collection.json) and run it in order on an empty demo database. It checks responses and deletes its own sample stations.

### Reproduce the original search

Keep using the same shell and an empty demo database. The legacy POSTs return `201` with empty bodies.

```sh
curl -i -H 'Content-Type: application/json' -d '{"uniqueId":"id_1","latitude":43.026859,"longitude":25.099304,"zipcode":"5400"}' "$base/create"
curl -i -H 'Content-Type: application/json' -d '{"uniqueId":"id_Gabrovo","latitude":42.873499,"longitude":25.318237,"zipcode":"5300"}' "$base/create"

for radius in 2000 10000 20000; do
  printf '%s m: ' "$radius"
  curl -fsS "$base/near-stations?lat=42.975938&lon=25.126348&distanceInMeters=$radius"
  echo
done
```

The [original integration test](src/test/java/com/martin/aleksandrov/EVChargingStationAPI/services/impl/ChargingStationServiceImplTest.java) verifies the IDs at each radius.

| Radius (m) | Count | Matching IDs |
| ---: | ---: | --- |
| 2,000 | 0 | none |
| 10,000 | 1 | `id_1` |
| 20,000 | 2 | `id_1`, `id_Gabrovo` |

### Use the versioned API

Read the same data with distances, then create, read, move and delete a third station. Its initial version is 0. The PUT returns version 1. The last two calls remove the original examples. Run deletes only for stations you created.

```sh
v2="$base/v2/charging-stations"
curl -fsS "$v2/search/nearby?lat=42.975938&lon=25.126348&distanceInMeters=20000&page=0&size=20"
curl -i -H 'Content-Type: application/json' -d '{"uniqueId":"east","latitude":60,"longitude":10.1,"zipcode":"0012"}' "$v2"
curl -fsS "$v2/east"
curl -fsS "$v2?zipcode=0012&sort=latitude&direction=desc&page=0&size=5"
curl -fsS "$v2/search/nearby?lat=60&lon=10&distanceInMeters=6000"
curl -i -X PUT -H 'Content-Type: application/json' -d '{"latitude":60,"longitude":10.2,"zipcode":"0013","version":0}' "$v2/east"
curl -i -X DELETE "$v2/east"
curl -i -X DELETE "$base/charging-station/delete?uniqueId=id_1"
curl -i -X DELETE "$base/charging-station/delete?uniqueId=id_Gabrovo"
```

## HTTP contract

Coordinates are decimal degrees. Latitude is in `[-90, 90]` and longitude in `(-180, 180]`. Use 180 for the antimeridian. Radius is an integer from 0 to 2,147,483,647 metres. Creation requires `uniqueId`, `latitude`, `longitude` and `zipcode`. IDs and postal codes are nonblank strings up to 255 characters. Send postal codes as strings to preserve leading zeros. ID uniqueness and postal code comparison follow MySQL's case- and accent-insensitive `utf8mb4_0900_ai_ci` collation.

### [Version 2](src/main/java/com/martin/aleksandrov/EVChargingStationAPI/api/StationController.java)

Paths below are relative to `/api/v2/charging-stations`. A station resource includes the four creation fields and its integer `version`. IDs are immutable and must fit one URL path segment. V2 rejects slashes, backslashes, semicolons and the dot segments `.` and `..`.

| Method and path | Success | Other outcomes |
| --- | --- | --- |
| `POST` collection root | 201, station and Location header | 409 duplicate ID |
| `GET /{uniqueId}` | 200, station | 404 missing |
| `GET` collection root | 200, station page, optionally filtered with `zipcode` | All matches included across pages, empty content if none |
| `GET /search/nearby?lat=60&lon=10&distanceInMeters=6000` | 200, page of stations with `distanceInMeters` in place of `version` | All three search parameters required |
| `PUT /{uniqueId}` | 200, station after replacing latitude, longitude and zipcode | Send current version too. 404 missing, 409 stale or competing update |
| `DELETE /{uniqueId}` | 204, no body | 404 missing, 409 concurrent modification |

Invalid fields or parameters return 400. V2 uses Spring `ProblemDetail` with `application/problem+json` for 400, 404 and 409. On an update conflict, fetch the station and reconcile changes before retrying. Hibernate checks the version on writes. A no-op replacement can keep the current version.

Both collection queries return `content`, `page`, `size`, `totalElements`, `totalPages`, `first` and `last`. Pages start at 0. Size defaults to 20 and must be 1–100. Out-of-range pages have empty content and retain the total. For ordinary lists, use `sort=uniqueId|zipcode|latitude|longitude` and `direction=asc|desc`. The default is `uniqueId` ascending. Other fields break ties by ascending ID. List page numbers are capped at 21,474,836 to keep JPA offsets in range. Nearby pages always sort by ascending distance then ascending ID. Only `sort=distanceInMeters&direction=asc` is supported there.

### [Legacy API](src/main/java/com/martin/aleksandrov/EVChargingStationAPI/api/ApiController.java)

Paths below start with `/api`. Station JSON retains the four original fields. Legacy errors keep Spring Boot's JSON error format.

| Request | Response |
| --- | --- |
| `POST /create` | 201 empty body, 400 for invalid input or duplicate ID |
| `GET /all` | 200 array of all stations |
| `GET /near-stations?lat=60&lon=10&distanceInMeters=6000` | 200 array of at most 100 matches, now nearest first. Invalid or missing search parameters return 400 |
| `GET /charging-station/{uniqueId}` | 200 station or empty body if missing |
| `GET /charging-station?zipcode=5400` | 200 station or empty body if missing, 409 for multiple matches, 400 for missing parameter |
| `DELETE /charging-station/delete?uniqueId=id_1` | 200 empty body, 404 if missing, 400 for missing parameter |

## How search works

Spring Boot 4 MVC controllers share one [service](src/main/java/com/martin/aleksandrov/EVChargingStationAPI/services/impl/ChargingStationServiceImpl.java). Spring Data JPA and Hibernate Spatial handle station persistence. A [JDBC repository](src/main/java/com/martin/aleksandrov/EVChargingStationAPI/repositories/NearbyStationRepository.java) binds parameters to the [spatial SQL](src/main/java/com/martin/aleksandrov/EVChargingStationAPI/repositories/NearbyQuery.java) for explicit control of the query plan.

```mermaid
flowchart TD
    A["HTTP latitude, longitude and radius"] --> B["Validate and compute conservative bounds"]
    B --> C{"Box clear of poles and date line?"}
    C -->|Yes| D["MySQL MBRIntersects with spatial index available"]
    C -->|No| E["All rows are candidates"]
    D --> F["ST_Distance_Sphere at most radius"]
    E --> F
    F --> G["Order by distance and ID, then LIMIT and OFFSET"]
    F --> H["Exact count for v2"]
    G --> I["Response DTO"]
    H --> I
```

The [entity](src/main/java/com/martin/aleksandrov/EVChargingStationAPI/models/entities/ChargingStationEntity.java) constructs a JTS point with longitude as X and latitude as Y. MySQL stores it with SRID 4326. The query constructs the centre as `ST_SRID(Point(lon, lat), 4326)` and specifies longitude first for WKT bounds.

A spherical cap bounds latitude by its angular radius and longitude by `asin(sin(angle) / cos(latitude))`. Using a slightly smaller Earth radius and a small angular pad expands the box conservatively, including at zero radius. Searches touching a pole or crossing the antimeridian skip the box. In both paths MySQL applies the inclusive `ST_Distance_Sphere(...) <= radius` predicate, including for the v2 count. Results use unrounded double-precision metres. Round only for display. Spherical distance does not account for roads.

The [performance evaluation](docs/PERFORMANCE.md) compares equivalent queries on 1,000 to 100,000 synthetic stations with `EXPLAIN ANALYZE`. Wide searches can scan the entire table. Exact counts add a second query. Deep offsets are expensive and concurrent changes can shift rows between page requests. The legacy all-stations endpoint is unbounded.

## Schema and upgrades

[Flyway migrations](src/main/resources/db/migration) run before Hibernate validates mappings. V1 reproduces the original table layout. V2 narrows the internal UUID primary key to `VARCHAR(36)`, makes the public unique ID mandatory, adds coordinate and nonblank checks, an optimistic lock version and a `POINT NOT NULL SRID 4326` column. A unique key arbitrates simultaneous creates. The composite `(zipcode, unique_id)` index supports filtered lists and `idx_station_point` is the spatial index. The application updates numerical coordinates and the point together. Direct SQL writers must keep them consistent.

**Existing databases:** automatic baselining is disabled. Never attach the demo to a live schema. Back up the legacy database, verify a restore and rehearse on a disposable copy.

1. Compare the copy's `SHOW CREATE TABLE charging_station` with [V1](src/main/resources/db/migration/V1__legacy_station_schema.sql). The legacy generated unique key can have a different name. Verify valid UUID strings, unique nonblank public IDs, nonblank postal codes, coordinate ranges and SRID 4326 points matching the numeric columns.
2. Only for a verified V1 copy without Flyway history, explicitly baseline that copy at version 1 using Flyway. Then run the application against the copy to apply V2. The [migration test](src/test/java/com/martin/aleksandrov/EVChargingStationAPI/LegacyMigrationTest.java) demonstrates this procedure on synthetic data. For a different schema, migrate validated rows into a separate fresh schema instead.
3. Check Flyway history, row counts, IDs, coordinates and representative searches before any cutover. Retain the untouched original for rollback. MySQL DDL can commit independently. Resolve failed rehearsals on a fresh restore.

## Build and test

With JDK 25 and Docker running, use the Gradle 9.9.4 Wrapper on macOS or Linux.

```sh
./gradlew clean build --max-workers=2
```

Testcontainers starts fresh MySQL 8.4.11 instances on dynamic ports and runs the actual migrations. Missing Docker access fails the suite. No Compose services or existing data are needed. See the [coordinate-order regression](src/test/java/com/martin/aleksandrov/EVChargingStationAPI/EvChargingStationApiApplicationTests.java), [spatial edge cases](src/test/java/com/martin/aleksandrov/EVChargingStationAPI/repositories/SpatialSearchTest.java) and [v2 and concurrency tests](src/test/java/com/martin/aleksandrov/EVChargingStationAPI/StationControllerTest.java). The separate benchmark is opt-in.

The build generates local test results at `build/reports/tests/test/index.html`. Run `./gradlew jacocoTestReport --max-workers=2` to request coverage directly. JaCoCo writes `build/reports/jacoco/test/html/index.html` and `build/reports/jacoco/test/jacocoTestReport.xml`.

[GitHub Actions](.github/workflows/build.yml) runs the build on pushes and pull requests. Automated [Dependabot version update PRs](.github/dependabot.yml) are disabled. Security alerts are managed separately in GitHub. Keep the Compose MySQL tag and [Testcontainers configuration](src/test/java/com/martin/aleksandrov/EVChargingStationAPI/MySqlTestConfiguration.java) in sync.

## Configuration and shutdown

The demo is unauthenticated. Both Compose ports bind to loopback. Before first startup you can copy [.env.example](.env.example) to `.env` and override ports and the local demo password. Change the curl URL and Postman `baseUrl` when changing `APP_PORT`. MySQL initializes credentials only on an empty volume.

To run the executable JAR with default settings, stop the containerized app first and use a completed build.

```sh
docker compose up -d --wait mysql
SERVER_ADDRESS=127.0.0.1 java -jar build/libs/EV-ChargingStationAPI.jar
```

The JAR defaults to MySQL at `127.0.0.1:3307`. Compose connects internally to `mysql:3306`. Export `DB_PORT` and `MYSQL_PASSWORD` for the host JVM if you changed them in `.env`. Stop the foreground process with Ctrl+C, then run `docker compose down`. The project's named volume retains its data.
