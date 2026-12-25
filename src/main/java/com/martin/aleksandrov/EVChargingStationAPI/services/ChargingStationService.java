package com.martin.aleksandrov.EVChargingStationAPI.services;

import com.martin.aleksandrov.EVChargingStationAPI.models.dtos.*;
import org.springframework.data.domain.Pageable;
import org.apache.coyote.BadRequestException;

import java.util.List;

public interface ChargingStationService {

    void createNewChargingStation(ChargingStationDto newChargingStation) throws BadRequestException;
    List<ChargingStationDto> getAllStations();
    ChargingStationDto getStationById(String uniqueId);
    ChargingStationDto getStationByZipcode(String zipcode);
    List<ChargingStationDto> getNearStationsByGeolocationAndDistance(double lat, double lon, int distanceInMeters);
    void deleteChargingStation(String uniqueId);

    StationView create(ChargingStationDto station);
    StationView get(String uniqueId);
    StationView update(String uniqueId, UpdateStation update);
    StationPage<StationView> list(String zipcode, Pageable pageable);
    StationPage<NearbyStation> search(double lat, double lon, int radius, int page, int size);
}
