package com.martin.aleksandrov.EVChargingStationAPI;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@OpenAPIDefinition(info = @Info(title = "EV Charging Station API", version = "2.0"))
public class EvChargingStationApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(EvChargingStationApiApplication.class, args);
	}

}
