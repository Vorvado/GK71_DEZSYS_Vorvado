package com.example.floodmonitor.model;

import java.util.Objects;

/**
 * Messstation. Stammdaten (id, name, river, location, Schwellwerte) sind unveränderlich.
 * {@code active} und {@code status} ändern sich zur Laufzeit und sind volatile, damit
 * Simulator-Thread und Request-Threads (REST/gRPC) immer den aktuellen Wert sehen.
 *
 * Alle Wasserstände in cm, Durchfluss in m³/s.
 */
public final class Station {

    private final String id;
    private final String name;
    private final String river;
    private final Location location;
    private final double normalWaterLevel;
    private final double warningWaterLevel;
    private final double criticalWaterLevel;
    /** Annahme: typischer Durchfluss bei normalWaterLevel, Basis für die Simulation. */
    private final double normalFlowRate;

    private volatile boolean active;
    private volatile StationStatus status;

    public Station(String id, String name, String river, Location location,
                   double normalWaterLevel, double warningWaterLevel, double criticalWaterLevel,
                   double normalFlowRate, boolean active, StationStatus status) {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("id is required");
        if (name == null || name.isBlank()) throw new IllegalArgumentException("name is required");
        if (river == null || river.isBlank()) throw new IllegalArgumentException("river is required");
        Objects.requireNonNull(location, "location is required");
        if (normalWaterLevel < 0 || !(normalWaterLevel < warningWaterLevel) || !(warningWaterLevel < criticalWaterLevel)) {
            throw new IllegalArgumentException(
                "thresholds must satisfy 0 <= normalWaterLevel < warningWaterLevel < criticalWaterLevel");
        }
        if (normalFlowRate <= 0) throw new IllegalArgumentException("normalFlowRate must be > 0");
        this.id = id;
        this.name = name;
        this.river = river;
        this.location = location;
        this.normalWaterLevel = normalWaterLevel;
        this.warningWaterLevel = warningWaterLevel;
        this.criticalWaterLevel = criticalWaterLevel;
        this.normalFlowRate = normalFlowRate;
        this.active = active;
        this.status = Objects.requireNonNull(status, "status is required");
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getRiver() { return river; }
    public Location getLocation() { return location; }
    public double getNormalWaterLevel() { return normalWaterLevel; }
    public double getWarningWaterLevel() { return warningWaterLevel; }
    public double getCriticalWaterLevel() { return criticalWaterLevel; }
    public double getNormalFlowRate() { return normalFlowRate; }
    public boolean isActive() { return active; }
    public StationStatus getStatus() { return status; }

    public void setActive(boolean active) { this.active = active; }
    public void setStatus(StationStatus status) { this.status = Objects.requireNonNull(status); }

    /** true, wenn der Simulator für diese Station Messungen erzeugen darf. */
    public boolean isOperational() {
        return active && status != StationStatus.OFFLINE;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof Station other && id.equals(other.id));
    }

    @Override
    public int hashCode() { return id.hashCode(); }

    @Override
    public String toString() { return "Station[" + id + ", " + name + ", " + river + "]"; }
}
