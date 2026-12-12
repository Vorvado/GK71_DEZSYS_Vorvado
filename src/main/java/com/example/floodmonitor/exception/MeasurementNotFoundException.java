package com.example.floodmonitor.exception;

public class MeasurementNotFoundException extends RuntimeException {
    public MeasurementNotFoundException(String stationId) {
        super("No measurement available for station " + stationId);
    }
}
