package com.martin.aleksandrov.EVChargingStationAPI.api;

import com.martin.aleksandrov.EVChargingStationAPI.models.dtos.*;
import com.martin.aleksandrov.EVChargingStationAPI.services.ChargingStationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v2/charging-stations")
@Tag(name = "Charging stations v2")
@ApiResponse(responseCode = "400", description = "Invalid request",
        content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
public class StationController {
    private final ChargingStationService service;

    @PostMapping
    @Operation(summary = "Create a station and return its resource URL in Location")
    @ApiResponse(responseCode = "201", description = "Created", useReturnTypeSchema = true,
            headers = @Header(name = "Location", description = "Station URL", schema = @Schema(type = "string", format = "uri")))
    @ApiResponse(responseCode = "409", description = "Duplicate identifier",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<StationView> create(@Valid @RequestBody ChargingStationDto request) {
        String id = request.getUniqueId();
        if (id.matches("(?s).*[/\\\\;].*|\\.{1,2}")) {
            throw new IllegalArgumentException("Invalid resource identifier");
        }
        var location = ServletUriComponentsBuilder.fromCurrentRequestUri()
                .pathSegment("{id}").encode().buildAndExpand(id).toUri();
        return ResponseEntity.created(location).body(service.create(request));
    }

    @GetMapping("/{uniqueId}")
    @Operation(summary = "Get a station and its current version")
    @ApiResponse(responseCode = "200", description = "Station", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "Unknown station",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    public StationView get(@PathVariable @NotBlank String uniqueId) {
        return service.get(uniqueId);
    }

    @GetMapping
    @Operation(summary = "List stations, optionally filtered by zipcode")
    @ApiResponse(responseCode = "200", description = "Station page", useReturnTypeSchema = true)
    public StationPage<StationView> list(
            @RequestParam(required = false) @Size(min = 1, max = 255) @Pattern(regexp = ".*\\S.*") String zipcode,
            @RequestParam(defaultValue = "0") @Min(0) @Max(21474836) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
            @RequestParam(defaultValue = "uniqueId") @Pattern(regexp = "^(uniqueId|zipcode|latitude|longitude)$") String sort,
            @RequestParam(defaultValue = "asc") @Pattern(regexp = "^(asc|desc)$") String direction) {
        var order = Sort.by(Sort.Direction.fromString(direction), sort);
        if (!sort.equals("uniqueId")) {
            order = order.and(Sort.by("uniqueId"));
        }
        return service.list(zipcode, PageRequest.of(page, size, order));
    }

    @GetMapping("/search/nearby")
    @Operation(summary = "Find stations nearest first", description = "Inclusive radius in metres. Ties use uniqueId ascending.")
    @ApiResponse(responseCode = "200", description = "Distance page", useReturnTypeSchema = true)
    public StationPage<NearbyStation> nearby(
            @Parameter(example = "42.975938") @RequestParam @DecimalMin("-90") @DecimalMax("90") double lat,
            @Parameter(example = "25.126348") @RequestParam @DecimalMin(value = "-180", inclusive = false) @DecimalMax("180") double lon,
            @Parameter(example = "10000") @RequestParam @PositiveOrZero int distanceInMeters,
            @RequestParam(required = false) @Pattern(regexp = "^(distanceInMeters)$") String sort,
            @RequestParam(required = false) @Pattern(regexp = "^(asc)$") String direction,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.search(lat, lon, distanceInMeters, page, size);
    }

    @PutMapping("/{uniqueId}")
    @Operation(summary = "Replace coordinates and zipcode using the current version")
    @ApiResponse(responseCode = "200", description = "Updated station", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "Unknown station",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Stale version",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    public StationView update(@PathVariable @NotBlank String uniqueId, @Valid @RequestBody UpdateStation request) {
        return service.update(uniqueId, request);
    }

    @DeleteMapping("/{uniqueId}")
    @Operation(summary = "Delete a station")
    @ApiResponse(responseCode = "204", description = "Deleted")
    @ApiResponse(responseCode = "404", description = "Unknown station",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(responseCode = "409", description = "Concurrent modification",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<Void> delete(@PathVariable @NotBlank String uniqueId) {
        service.deleteChargingStation(uniqueId);
        return ResponseEntity.noContent().build();
    }
}
