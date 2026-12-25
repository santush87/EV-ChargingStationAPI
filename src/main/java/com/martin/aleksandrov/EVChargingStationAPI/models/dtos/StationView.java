package com.martin.aleksandrov.EVChargingStationAPI.models.dtos;

import com.martin.aleksandrov.EVChargingStationAPI.models.entities.ChargingStationEntity;

public record StationView(String uniqueId, double latitude, double longitude, String zipcode, long version) {
    public static StationView from(ChargingStationEntity station) {
        return new StationView(station.getUniqueId(), station.getLatitude(), station.getLongitude(),
                station.getZipcode(), station.getVersion());
    }
}
