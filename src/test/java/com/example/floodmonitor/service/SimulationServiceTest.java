package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.repository.InMemoryMeasurementRepository;
import com.example.floodmonitor.repository.InMemoryStationRepository;
import com.example.floodmonitor.support.MutableClock;
import com.example.floodmonitor.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class SimulationServiceTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-05-01T10:00:00Z"));
    private final InMemoryStationRepository stations = new InMemoryStationRepository();
    private final InMemoryMeasurementRepository measurements = new InMemoryMeasurementRepository(10_000);
    private SimulationService simulation;

    @BeforeEach
    void setUp() {
        var calculator = new WarningLevelCalculator(clock, Duration.ofSeconds(30));
        simulation = new SimulationService(stations, measurements,
            new MeasurementSimulator(new Random(42), calculator), clock, false);
        stations.save(TestData.station("ST-001", "Donau", true));
        stations.save(TestData.station("ST-002", "Donau", true));
        stations.save(TestData.station("ST-003", "Mur", false));   // inaktiv
        var offline = TestData.station("ST-004", "Mur", true);
        offline.setStatus(StationStatus.OFFLINE);
        stations.save(offline);
    }

    @Test
    void generatesOnlyForActiveOperationalStationsAndUsesPreviousValue() {
        List<Measurement> first = simulation.tick();
        assertThat(first).extracting(Measurement::getStationId).containsExactly("ST-001", "ST-002");

        clock.advance(Duration.ofSeconds(10));
        simulation.tick();
        assertThat(measurements.findByStationId("ST-001")).hasSize(2);
        assertThat(measurements.findByStationId("ST-003")).isEmpty();
        assertThat(measurements.findByStationId("ST-004")).isEmpty();
        assertThat(measurements.findLatest("ST-001").orElseThrow().getTimestamp())
            .isEqualTo(Instant.parse("2026-05-01T10:00:10Z"));
    }

    @Test
    void stopsWhenStationIsDeactivated() {
        simulation.tick();
        stations.findById("ST-001").orElseThrow().setActive(false);
        simulation.tick();
        assertThat(measurements.findByStationId("ST-001")).hasSize(1);
        assertThat(measurements.findByStationId("ST-002")).hasSize(2);
    }

    @Test
    void notifiesListenersAfterStoringUntilRemoved() {
        List<Measurement> received = new ArrayList<>();
        MeasurementListener listener = m -> {
            assertThat(measurements.findLatest(m.getStationId())).contains(m); // schon gespeichert
            received.add(m);
        };
        simulation.addListener(listener);
        simulation.tick();
        assertThat(received).hasSize(2);

        simulation.removeListener(listener);
        assertThat(simulation.getListenerCount()).isZero();
        simulation.tick();
        assertThat(received).hasSize(2);
    }

    @Test
    void failingListenerDoesNotStopOthers() {
        List<Measurement> received = new ArrayList<>();
        simulation.addListener(m -> { throw new IllegalStateException("boom"); });
        simulation.addListener(received::add);
        simulation.tick();
        assertThat(received).hasSize(2);
    }
}
