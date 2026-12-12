package com.example.floodmonitor.controller;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.WarningLevel;

/**
 * REST-Darstellung einer Station mit ihrer neuesten Messung. Die Feldnamen stationName, waterLevel (m),
 * waterflow, waterTemperature und unit bleiben aus dem Starter-Projekt erhalten, damit der bestehende
 * Webclient (index.html) ohne Änderung weiterläuft.
 * Annahme: waterTemperature zeigt die gemessene Lufttemperatur an (das Fachmodell kennt nur temperature).
 */
public record StationView(
    String id,
    String stationName,
    String river,
    double latitude,
    double longitude,
    boolean active,
    String status,
    String warningLevel,
    String timestamp,
    Double waterLevel,
    Double waterflow,
    Double waterTemperature,
    Double rainfall,
    Integer batteryLevel,
    String unit
) {
    static StationView of(Station s, Measurement latest, WarningLevel effectiveLevel) {
        return new StationView(
            s.getId(), s.getName(), s.getRiver(),
            s.getLocation().getLatitude(), s.getLocation().getLongitude(),
            s.isActive(), s.getStatus().name(), effectiveLevel.name(),
            latest != null ? latest.getTimestamp().toString() : null,
            latest != null ? latest.getWaterLevel() / 100.0 : null,
            latest != null ? latest.getFlowRate() : null,
            latest != null ? latest.getTemperature() : null,
            latest != null ? latest.getRainfall() : null,
            latest != null ? latest.getBatteryLevel() : null,
            "m");
    }
}
