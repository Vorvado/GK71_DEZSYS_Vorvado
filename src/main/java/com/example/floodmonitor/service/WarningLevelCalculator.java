package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.WarningLevel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Serverseitige Berechnung der Warnstufe.
 *
 * Regeln (nur Wasserstand, keine Zusatzregeln für Niederschlag/Anstieg):
 *   waterLevel <  warningWaterLevel                       -> NORMAL
 *   warningWaterLevel <= waterLevel < criticalWaterLevel  -> WARNING
 *   waterLevel >= criticalWaterLevel                      -> CRITICAL
 *   keine Messung, ungültiger Wert oder veraltet          -> UNKNOWN
 *
 * Veraltet: Eine Messung ist veraltet, wenn sie älter als {@code measurement.max-age} ist
 * (Default 30 s = 3 x Standard-Simulationsintervall, also drei verpasste Messungen).
 */
@Component
public class WarningLevelCalculator {

    private final Clock clock;
    private final Duration maxAge;

    public WarningLevelCalculator(Clock clock, @Value("${measurement.max-age:30s}") Duration maxAge) {
        if (maxAge.isNegative() || maxAge.isZero()) {
            throw new IllegalArgumentException("measurement.max-age must be positive");
        }
        this.clock = clock;
        this.maxAge = maxAge;
    }

    /** Warnstufe für einen Wasserstand an einer Station (ohne Alterscheck). */
    public WarningLevel calculate(Station station, double waterLevel) {
        if (Double.isNaN(waterLevel) || Double.isInfinite(waterLevel) || waterLevel < 0) {
            return WarningLevel.UNKNOWN;
        }
        if (waterLevel >= station.getCriticalWaterLevel()) {
            return WarningLevel.CRITICAL;
        }
        if (waterLevel >= station.getWarningWaterLevel()) {
            return WarningLevel.WARNING;
        }
        return WarningLevel.NORMAL;
    }

    /** true, wenn die Messung älter als die erlaubte maximale Dauer ist. */
    public boolean isOutdated(Measurement measurement) {
        Instant oldestAllowed = clock.instant().minus(maxAge);
        return measurement.getTimestamp().isBefore(oldestAllowed);
    }

    /** Effektive (aktuelle) Warnstufe einer Station anhand ihrer neuesten Messung. */
    public WarningLevel effectiveLevel(Optional<Measurement> latest) {
        return latest
            .filter(m -> !isOutdated(m))
            .map(Measurement::getWarningLevel)
            .orElse(WarningLevel.UNKNOWN);
    }

    public Duration getMaxAge() {
        return maxAge;
    }
}
