package com.martin.aleksandrov.EVChargingStationAPI;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;

@TestConfiguration(proxyBeanMethods = false)
public class MySqlTestConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysql() {
        return newDatabase();
    }

    static MySQLContainer newDatabase() {
        return new MySQLContainer("mysql:8.4.11");
    }
}
