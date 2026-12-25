package com.martin.aleksandrov.EVChargingStationAPI.models.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;

public record UpdateStation(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin(value = "-180", inclusive = false) @DecimalMax("180") Double longitude,
        @NotBlank @Size(min = 1, max = 255) @Schema(pattern = ".*\\S.*") String zipcode,
        @Schema(description = "Current version from the station resource")
        @NotNull @PositiveOrZero Long version) {}
