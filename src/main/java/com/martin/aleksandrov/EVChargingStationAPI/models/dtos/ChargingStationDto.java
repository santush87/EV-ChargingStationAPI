package com.martin.aleksandrov.EVChargingStationAPI.models.dtos;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class ChargingStationDto {

    @NotBlank
    @Size(min = 1, max = 255)
    @Schema(example = "id_1", pattern = ".*\\S.*", description = "Nonblank public ID. Use one URL path segment for v2.")
    private String uniqueId;

    @NotNull
    @DecimalMin("-90")
    @DecimalMax("90")
    @Schema(example = "43.026859")
    private Double latitude;

    @NotNull
    @DecimalMin(value = "-180", inclusive = false)
    @DecimalMax("180")
    @Schema(example = "25.099304")
    private Double longitude;

    @NotBlank
    @Size(min = 1, max = 255)
    @Schema(example = "5400", pattern = ".*\\S.*", description = "Nonblank postal code, including any leading zeros")
    private String zipcode;
}
