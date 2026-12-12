package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.support.MutableClock;
import com.example.floodmonitor.support.TestData;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class MeasurementSimulatorTest {

    private static final Instant T0 = Instant.parse("2026-05-01T10:00:00Z");
    private final WarningLevelCalculator calculator =
        new WarningLevelCalculator(new MutableClock(T0), Duration.ofSeconds(30));

    @Test
    void firstMeasurementStartsAtNormalLevel() {
        var sim = new MeasurementSimulator(new Random(1), calculator);
        Station s = TestData.station("ST-001", "Donau", true);
        Measurement m = sim.next(s, null, T0);
        assertThat(m.getWaterLevel()).isBetween(290.0, 340.0);
        assertThat(m.getStationId()).isEqualTo("ST-001");
        assertThat(m.getTimestamp()).isEqualTo(T0);
    }

    @Test
    void valuesStayInRangeAndChangeGraduallyOverManySteps() {
        var sim = new MeasurementSimulator(new Random(42), calculator);
        Station s = TestData.station("ST-001", "Donau", true);
        Measurement prev = sim.next(s, null, T0);
        for (int i = 1; i < 5000; i++) {
            Measurement next = sim.next(s, prev, T0.plusSeconds(10L * i));
            s.setStatus(next.getStatus());
            assertThat(next.getWaterLevel()).isGreaterThanOrEqualTo(0);
            assertThat(next.getBatteryLevel()).isBetween(0, 100);
            assertThat(next.getRainfall()).isBetween(0.0, 100.0);
            // Rückgang/Rauschen begrenzt, Anstieg nur durch Regen: kein völlig zufälliger Sprung
            assertThat(next.getWaterLevel() - prev.getWaterLevel())
                .isLessThanOrEqualTo(next.getRainfall() * 1.2 + 6)
                .isGreaterThanOrEqualTo(-(prev.getWaterLevel() - s.getNormalWaterLevel()) * 0.03 - 6);
            assertThat(next.getWarningLevel()).isEqualTo(calculator.calculate(s, next.getWaterLevel()));
            prev = next;
        }
    }

    @Test
    void heavyRainRaisesWaterLevelAndHigherLevelMeansHigherFlow() {
        var sim = new MeasurementSimulator(new Random(7), calculator);
        Station s = TestData.station("ST-001", "Donau", true);
        Measurement rainy = new Measurement("ST-001", T0, 300, 1000, 40, 10, 80, StationStatus.ONLINE,
            calculator.calculate(s, 300));
        Measurement next = sim.next(s, rainy, T0.plusSeconds(10));
        assertThat(next.getWaterLevel()).isGreaterThan(300 + 20);
        assertThat(next.getFlowRate()).isGreaterThan(1000);
    }

    @Test
    void lowBatterySwitchesToMaintenanceAndRechargingBringsStationOnlineAgain() {
        var sim = new MeasurementSimulator(new Random(3), calculator);
        Station s = TestData.station("ST-001", "Donau", true);
        Measurement low = new Measurement("ST-001", T0, 300, 1000, 0, 10, 10, StationStatus.ONLINE,
            calculator.calculate(s, 300));
        Measurement m = sim.next(s, low, T0.plusSeconds(10));
        assertThat(m.getStatus()).isEqualTo(StationStatus.MAINTENANCE);

        s.setStatus(StationStatus.MAINTENANCE);
        for (int i = 2; i < 20 && s.getStatus() == StationStatus.MAINTENANCE; i++) {
            m = sim.next(s, m, T0.plusSeconds(10L * i));
            s.setStatus(m.getStatus());
        }
        assertThat(m.getStatus()).isEqualTo(StationStatus.ONLINE);
        assertThat(m.getBatteryLevel()).isGreaterThanOrEqualTo(95);
    }
}
