package com.martin.aleksandrov.EVChargingStationAPI.exceptions;

public class DuplicateStationException extends RuntimeException {
    public DuplicateStationException(Throwable cause) {
        super("Duplicate identifier", cause);
    }
}
