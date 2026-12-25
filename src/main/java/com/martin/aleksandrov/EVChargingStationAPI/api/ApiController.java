package com.martin.aleksandrov.EVChargingStationAPI.api;

import com.martin.aleksandrov.EVChargingStationAPI.exceptions.ChargingStationNotFoundException;
import com.martin.aleksandrov.EVChargingStationAPI.models.dtos.ChargingStationDto;
import com.martin.aleksandrov.EVChargingStationAPI.services.ChargingStationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.PositiveOrZero;
import lombok.AllArgsConstructor;
import org.apache.coyote.BadRequestException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;

@RestController
@AllArgsConstructor
@RequestMapping("/api")
@Tag(name = "Charging stations")
public class ApiController {

    private final ChargingStationService service;

    // Document Spring Boot's default JSON error response without overriding its error handling.
    private record ApiError(Instant timestamp, int status, String error, String path) {}

    @GetMapping("/all")
    @Operation(summary = "List all stations")
    public List<ChargingStationDto> getAll() {
        return this.service.getAllStations();
    }

    @PostMapping("/create")
    @Operation(summary = "Create a station")
    @ApiResponse(responseCode = "201", description = "Station created")
    @ApiResponse(responseCode = "400", description = "Invalid station or duplicate ID",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ResponseStatus(HttpStatus.CREATED)
    public void newStation(@Valid @RequestBody ChargingStationDto chargingStationDto) {
        try {
            this.service.createNewChargingStation(chargingStationDto);
        } catch (BadRequestException exc) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, exc.getMessage(), exc);
        }
    }

    @GetMapping("/near-stations")
    @Operation(summary = "Find stations within a radius in metres",
            description = "Includes the boundary. Returns the nearest 100 at most, with ties ordered by uniqueId.")
    @ApiResponse(responseCode = "200", description = "Matching stations", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Invalid coordinates or radius",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public List<ChargingStationDto> getNearStations(
            @Parameter(example = "42.975938")
            @RequestParam @DecimalMin("-90") @DecimalMax("90") Double lat,
            @Parameter(example = "25.126348")
            @RequestParam @DecimalMin(value = "-180", inclusive = false) @DecimalMax("180") Double lon,
            @Parameter(example = "10000")
            @RequestParam @PositiveOrZero int distanceInMeters) {

        return this.service.getNearStationsByGeolocationAndDistance(lat, lon, distanceInMeters);
    }

    @GetMapping("/charging-station/{uniqueId}")
    @Operation(summary = "Look up a station by ID")
    @ApiResponse(responseCode = "200", description = "Station or empty body if missing", useReturnTypeSchema = true)
    public ChargingStationDto getStationByUniqueId(@PathVariable String uniqueId) {
        return this.service.getStationById(uniqueId);
    }

    @GetMapping("/charging-station")
    @Operation(summary = "Look up a single station by zipcode")
    @ApiResponse(responseCode = "200", description = "Station or empty body if missing", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "Missing zipcode",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "Multiple stations share this zipcode",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public ChargingStationDto getStationByZipcode(@RequestParam String zipcode) {
        try {
            return this.service.getStationByZipcode(zipcode);
        } catch (IncorrectResultSizeDataAccessException exc) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Multiple stations share this zipcode", exc);
        }
    }

    @DeleteMapping("/charging-station/delete")
    @Operation(summary = "Delete a station by ID")
    @ApiResponse(responseCode = "200", description = "Station deleted")
    @ApiResponse(responseCode = "400", description = "Missing station ID",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Station not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public void deleteStation(@RequestParam String uniqueId) {
        try {
            this.service.deleteChargingStation(uniqueId);
        } catch (ChargingStationNotFoundException exc) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND, exc.getMessage(), exc);
        }
    }
}
