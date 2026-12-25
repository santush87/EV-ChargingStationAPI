package com.martin.aleksandrov.EVChargingStationAPI.services.impl;

import com.martin.aleksandrov.EVChargingStationAPI.exceptions.ChargingStationNotFoundException;
import com.martin.aleksandrov.EVChargingStationAPI.exceptions.DuplicateStationException;
import com.martin.aleksandrov.EVChargingStationAPI.models.dtos.*;
import com.martin.aleksandrov.EVChargingStationAPI.models.entities.ChargingStationEntity;
import com.martin.aleksandrov.EVChargingStationAPI.repositories.ChargingStationRepository;
import com.martin.aleksandrov.EVChargingStationAPI.repositories.NearbyStationRepository;
import com.martin.aleksandrov.EVChargingStationAPI.services.ChargingStationService;
import lombok.AllArgsConstructor;
import org.apache.coyote.BadRequestException;
import org.hibernate.exception.ConstraintViolationException;
import org.modelmapper.ModelMapper;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Pageable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@AllArgsConstructor
public class ChargingStationServiceImpl implements ChargingStationService {

    private final ChargingStationRepository chargingStationRepository;
    private final NearbyStationRepository nearby;
    private final ModelMapper modelMapper;

    @Override
    public void createNewChargingStation(ChargingStationDto newChargingStation) throws BadRequestException {
        try {
            create(newChargingStation);
        } catch (DuplicateStationException ex) {
            throw new BadRequestException(ex.getMessage(), ex);
        }
    }

    @Override
    public StationView create(ChargingStationDto newChargingStation) {
        ChargingStationEntity chargingStation =
                this.modelMapper.map(newChargingStation, ChargingStationEntity.class);

        // Let MySQL arbitrate simultaneous inserts and surface the constraint before returning.
        try {
            return StationView.from(chargingStationRepository.saveAndFlush(chargingStation));
        } catch (DataIntegrityViolationException ex) {
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && violation.getKind() == ConstraintViolationException.ConstraintKind.UNIQUE) {
                throw new DuplicateStationException(ex);
            }
            throw ex;
        }
    }

    @Override
    public List<ChargingStationDto> getAllStations() {

        return this.chargingStationRepository.findAll()
                .stream()
                .map(station -> this.modelMapper.map(station, ChargingStationDto.class))
                .toList();
    }

    @Override
    public ChargingStationDto getStationById(String uniqueId) {
        return chargingStationRepository.findChargingStationEntityByUniqueId(uniqueId)
                .map(station -> modelMapper.map(station, ChargingStationDto.class))
                .orElse(null);
    }

    @Override
    public ChargingStationDto getStationByZipcode(String zipcode) {
        return chargingStationRepository.findChargingStationEntityByZipcode(zipcode)
                .map(station -> modelMapper.map(station, ChargingStationDto.class))
                .orElse(null);
    }

    @Override
    public List<ChargingStationDto> getNearStationsByGeolocationAndDistance(double lat, double lon, int distanceInMeters) {
        return nearby.nearest(lat, lon, distanceInMeters).stream().map(NearbyStation::toLegacy).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public StationPage<NearbyStation> search(double lat, double lon, int radius, int page, int size) {
        return nearby.search(lat, lon, radius, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public StationPage<StationView> list(String zipcode, Pageable pageable) {
        var stations = zipcode == null ? chargingStationRepository.findAll(pageable)
                : chargingStationRepository.findByZipcode(zipcode, pageable);
        return StationPage.of(stations.map(StationView::from).getContent(), pageable.getPageNumber(),
                pageable.getPageSize(), stations.getTotalElements());
    }

    @Override
    public StationView get(String uniqueId) {
        return StationView.from(requireStation(uniqueId));
    }

    @Override
    @Transactional
    public StationView update(String uniqueId, UpdateStation update) {
        var station = requireStation(uniqueId);
        if (station.getVersion() != update.version()) {
            throw new ObjectOptimisticLockingFailureException(ChargingStationEntity.class, station.getId());
        }
        station.setLatitude(update.latitude()).setLongitude(update.longitude()).setZipcode(update.zipcode());
        // Flush inside the transaction so the response contains the new version.
        chargingStationRepository.flush();
        return StationView.from(station);
    }

    private ChargingStationEntity requireStation(String uniqueId) {
        return chargingStationRepository.findChargingStationEntityByUniqueId(uniqueId)
                .orElseThrow(() -> new ChargingStationNotFoundException("Station not found"));
    }

    @Override
    @Transactional
    public void deleteChargingStation(String uniqueId) {
        if (chargingStationRepository.deleteByUniqueId(uniqueId) == 0) {
            throw new ChargingStationNotFoundException("Station not found");
        }
    }
}
