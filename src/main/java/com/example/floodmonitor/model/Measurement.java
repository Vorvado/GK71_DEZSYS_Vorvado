package com.example.floodmonitor.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Eine einzelne, unveränderliche Messung einer Station.
 * Einheiten: waterLevel cm, flowRate m³/s, rainfall mm/h, temperature °C, batteryLevel %.
 * {@code warningLevel} ist die beim Speichern berechnete Warnstufe (NORMAL/WARNING/CRITICAL).
 * Ob die Messung inzwischen veraltet ist (-> UNKNOWN), entscheidet der WarningLevelCalculator.
 */
public final class Measurement {

    private final String stationId;
    private final Instant timestamp;
    private final double waterLevel;
    private final double flowRate;
    private final double rainfall;
    private final double temperature;
    private final int batteryLevel;
    private final StationStatus status;
    private final WarningLevel warningLevel;

    public Measurement(String stationId, Instant timestamp, double waterLevel, double flowRate,
                       double rainfall, double temperature, int batteryLevel,
                       StationStatus status, WarningLevel warningLevel) {
        this.stationId = Objects.requireNonNull(stationId, "stationId is required");
        this.timestamp = Objects.requireNonNull(timestamp, "timestamp is required");
        if (waterLevel < 0) throw new IllegalArgumentException("waterLevel must not be negative");
        if (flowRate < 0) throw new IllegalArgumentException("flowRate must not be negative");
        if (rainfall < 0) throw new IllegalArgumentException("rainfall must not be negative");
        if (batteryLevel < 0 || batteryLevel > 100) throw new IllegalArgumentException("batteryLevel must be 0..100");
        this.waterLevel = waterLevel;
        this.flowRate = flowRate;
        this.rainfall = rainfall;
        this.temperature = temperature;
        this.batteryLevel = batteryLevel;
        this.status = Objects.requireNonNull(status, "status is required");
        this.warningLevel = Objects.requireNonNull(warningLevel, "warningLevel is required");
    }

    public String getStationId() { return stationId; }
    public Instant getTimestamp() { return timestamp; }
    public double getWaterLevel() { return waterLevel; }
    public double getFlowRate() { return flowRate; }
    public double getRainfall() { return rainfall; }
    public double getTemperature() { return temperature; }
    public int getBatteryLevel() { return batteryLevel; }
    public StationStatus getStatus() { return status; }
    public WarningLevel getWarningLevel() { return warningLevel; }

    @Override
    public String toString() {
        return "Measurement[" + stationId + " @ " + timestamp + ", waterLevel=" + waterLevel
            + "cm, warningLevel=" + warningLevel + "]";
    }
}
