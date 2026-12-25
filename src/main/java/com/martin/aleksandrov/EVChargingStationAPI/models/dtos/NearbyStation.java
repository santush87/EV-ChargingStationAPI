package com.martin.aleksandrov.EVChargingStationAPI.models.dtos;

import io.swagger.v3.oas.annotations.media.Schema;

public record NearbyStation(String uniqueId, double latitude, double longitude, String zipcode,
        @Schema(description = "Unrounded spherical distance in metres") double distanceInMeters) {

    public ChargingStationDto toLegacy() {
        var dto = new ChargingStationDto();
        dto.setUniqueId(uniqueId);
        dto.setLatitude(latitude);
        dto.setLongitude(longitude);
        dto.setZipcode(zipcode);
        return dto;
    }
}
