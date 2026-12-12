package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.support.MutableClock;
import com.example.floodmonitor.support.TestData;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static com.example.floodmonitor.model.WarningLevel.*;
import static org.assertj.core.api.Assertions.assertThat;

class WarningLevelCalculatorTest {

    private static final Instant NOW = Instant.parse("2026-05-01T10:00:00Z");
    private final MutableClock clock = new MutableClock(NOW);
    private final WarningLevelCalculator calculator = new WarningLevelCalculator(clock, Duration.ofSeconds(30));
    private final Station station = TestData.station("ST-001", "Donau", true); // warning 450, critical 550

    @ParameterizedTest
    @CsvSource({
        "0,      NORMAL",
        "449.9,  NORMAL",
        "450,    WARNING",
        "549.9,  WARNING",
        "550,    CRITICAL",
        "900,    CRITICAL",
        "-1,     UNKNOWN",
        "NaN,    UNKNOWN"
    })
    void calculatesLevelIncludingThresholdBoundaries(double waterLevel, String expected) {
        assertThat(calculator.calculate(station, waterLevel).name()).isEqualTo(expected);
    }

    @Test
    void unknownWithoutMeasurement() {
        assertThat(calculator.effectiveLevel(Optional.empty())).isEqualTo(UNKNOWN);
    }

    @Test
    void measurementExactlyMaxAgeOldIsStillValidOneMillisecondMoreIsOutdated() {
        var m = TestData.measurement("ST-001", NOW.minusSeconds(30), 500, WARNING);
        assertThat(calculator.effectiveLevel(Optional.of(m))).isEqualTo(WARNING);
        clock.advance(Duration.ofMillis(1));
        assertThat(calculator.isOutdated(m)).isTrue();
        assertThat(calculator.effectiveLevel(Optional.of(m))).isEqualTo(UNKNOWN);
    }
}
