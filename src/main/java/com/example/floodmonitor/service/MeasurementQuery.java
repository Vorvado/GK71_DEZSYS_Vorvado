package com.example.floodmonitor.service;

import com.example.floodmonitor.model.WarningLevel;

import java.time.Instant;

/**
 * Filter für historische Messungen. Alle Felder außer stationId sind optional (null = nicht gesetzt).
 * from und to sind inklusiv. limit: Default 100, erlaubt 1..1000.
 */
public record MeasurementQuery(String stationId, Instant from, Instant to, Integer limit, WarningLevel warningLevel) {

    public static MeasurementQuery forStation(String stationId) {
        return new MeasurementQuery(stationId, null, null, null, null);
    }
}
