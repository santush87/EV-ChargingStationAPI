package com.martin.aleksandrov.EVChargingStationAPI.repositories;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static java.lang.Math.*;

/** The same WHERE clause is used for the page and its exact total. */
record NearbyQuery(String where, Map<String, Object> parameters) {
    private static final String DISTANCE =
            "ST_Distance_Sphere(point, ST_SRID(Point(:lon, :lat), 4326))";
    private static final String CANDIDATES = """
            MBRIntersects(point, ST_GeomFromText(:bounds, 4326, 'axis-order=long-lat')) AND
            """;

    static NearbyQuery within(double lat, double lon, int metres) {
        var parameters = new HashMap<String, Object>();
        parameters.put("lat", lat);
        parameters.put("lon", lon);
        parameters.put("radius", metres);
        bounds(lat, lon, metres).ifPresent(box -> parameters.put("bounds", box));
        String prefilter = parameters.containsKey("bounds") ? CANDIDATES : "";
        return new NearbyQuery(" FROM charging_station WHERE " + prefilter + DISTANCE + " <= :radius",
                Map.copyOf(parameters));
    }

    private static Optional<String> bounds(double lat, double lon, int metres) {
        // A slightly smaller radius than MySQL's WGS84 mean (~6,371,009 m)
        // enlarges the spherical cap. Pad zero and boundary cases against roundoff.
        double angle = metres / 6_370_000.0 + 1e-9;
        double phi = toRadians(lat);
        if (abs(phi) + angle >= PI / 2) {
            return Optional.empty();
        }
        double dLon = toDegrees(asin(min(1.0, sin(angle) / cos(phi))));
        double west = lon - dLon;
        double east = lon + dLon;
        if (west <= -180 || east >= 180) {
            return Optional.empty();
        }
        double dLat = toDegrees(angle);
        // Only the envelope matters. Two corners avoid geodesic polygon edges.
        return Optional.of("MULTIPOINT((" + west + " " + (lat - dLat) + "),("
                + east + " " + (lat + dLat) + "))");
    }

    String rowsSql() {
        return "SELECT unique_id, latitude, longitude, zipcode, " + DISTANCE + " AS metres" + where
                + " ORDER BY metres, unique_id LIMIT :limit OFFSET :offset";
    }

    String countSql() {
        return "SELECT COUNT(*)" + where;
    }

    Map<String, Object> pageParameters(int page, int size) {
        var args = new HashMap<>(parameters);
        args.put("limit", size);
        args.put("offset", (long) page * size);
        return args;
    }
}
