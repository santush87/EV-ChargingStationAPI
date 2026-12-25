package com.martin.aleksandrov.EVChargingStationAPI.repositories;

import com.martin.aleksandrov.EVChargingStationAPI.models.dtos.NearbyStation;
import com.martin.aleksandrov.EVChargingStationAPI.models.dtos.StationPage;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class NearbyStationRepository {
    private final NamedParameterJdbcTemplate jdbc;

    public StationPage<NearbyStation> search(double lat, double lon, int radius, int page, int size) {
        var query = NearbyQuery.within(lat, lon, radius);
        long total = jdbc.queryForObject(query.countSql(), query.parameters(), Long.class);
        return StationPage.of(rows(query, page, size), page, size, total);
    }

    public List<NearbyStation> nearest(double lat, double lon, int radius) {
        return rows(NearbyQuery.within(lat, lon, radius), 0, 100);
    }

    private List<NearbyStation> rows(NearbyQuery query, int page, int size) {
        return jdbc.query(query.rowsSql(), query.pageParameters(page, size), (rs, row) ->
                new NearbyStation(rs.getString("unique_id"), rs.getDouble("latitude"),
                        rs.getDouble("longitude"), rs.getString("zipcode"), rs.getDouble("metres")));
    }
}
