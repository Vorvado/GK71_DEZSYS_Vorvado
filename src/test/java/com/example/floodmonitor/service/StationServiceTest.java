package com.example.floodmonitor.service;

import com.example.floodmonitor.exception.InvalidRequestException;
import com.example.floodmonitor.exception.MeasurementNotFoundException;
import com.example.floodmonitor.exception.StationNotFoundException;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.repository.InMemoryMeasurementRepository;
import com.example.floodmonitor.repository.InMemoryStationRepository;
import com.example.floodmonitor.support.MutableClock;
import com.example.floodmonitor.support.TestData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static com.example.floodmonitor.model.WarningLevel.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StationServiceTest {

    private static final Instant NOW = Instant.parse("2026-05-01T12:00:00Z");
    private final MutableClock clock = new MutableClock(NOW);
    private final InMemoryStationRepository stations = new InMemoryStationRepository();
    private final InMemoryMeasurementRepository measurements = new InMemoryMeasurementRepository(10_000);
    private StationService service;

    @BeforeEach
    void setUp() {
        service = new StationService(stations, measurements, new WarningLevelCalculator(clock, Duration.ofSeconds(30)));
        stations.save(TestData.station("ST-001", "Donau", true));
        stations.save(TestData.station("ST-002", "Donau", true));
        stations.save(TestData.station("ST-003", "Mur", false));
        // ST-001: Verlauf, aktuell CRITICAL
        measurements.save(TestData.measurement("ST-001", Instant.parse("2026-05-01T08:00:00Z"), 300, NORMAL));
        measurements.save(TestData.measurement("ST-001", Instant.parse("2026-05-01T10:00:00Z"), 460, WARNING));
        measurements.save(TestData.measurement("ST-001", Instant.parse("2026-05-01T11:00:00Z"), 470, WARNING));
        measurements.save(TestData.measurement("ST-001", NOW.minusSeconds(5), 560, CRITICAL));
        // ST-002: aktuell WARNING
        measurements.save(TestData.measurement("ST-002", NOW.minusSeconds(5), 455, WARNING));
        // ST-003: nur veraltete Messung -> UNKNOWN
        measurements.save(TestData.measurement("ST-003", NOW.minusSeconds(3600), 500, WARNING));
    }

    @Test
    void listsAllStationsSortedById() {
        assertThat(service.listStations(null, null, null)).extracting(Station::getId)
            .containsExactly("ST-001", "ST-002", "ST-003");
    }

    @Test
    void omittedIsActiveFilterDiffersFromFalse() {
        assertThat(service.listStations(null, null, null)).hasSize(3);
        assertThat(service.listStations(null, false, null)).extracting(Station::getId).containsExactly("ST-003");
        assertThat(service.listStations(null, true, null)).extracting(Station::getId).containsExactly("ST-001", "ST-002");
    }

    @Test
    void filtersStationsByRiverAndEffectiveWarningLevel() {
        assertThat(service.listStations("donau", null, null)).hasSize(2);
        assertThat(service.listStations(null, null, CRITICAL)).extracting(Station::getId).containsExactly("ST-001");
        assertThat(service.listStations(null, null, UNKNOWN)).extracting(Station::getId).containsExactly("ST-003");
    }

    @Test
    void getStationValidatesIdAndReportsUnknownStation() {
        assertThat(service.getStation("ST-002").getRiver()).isEqualTo("Donau");
        assertThatThrownBy(() -> service.getStation(" ")).isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.getStation("ST-999")).isInstanceOf(StationNotFoundException.class);
    }

    @Test
    void latestMeasurementAndCurrentWarningLevel() {
        assertThat(service.getLatestMeasurement("ST-001").getWaterLevel()).isEqualTo(560);
        assertThat(service.getCurrentWarningLevel("ST-001")).isEqualTo(CRITICAL);
        assertThat(service.getCurrentWarningLevel("ST-003")).isEqualTo(UNKNOWN);
        stations.save(TestData.station("ST-004", "Inn", true));
        assertThatThrownBy(() -> service.getLatestMeasurement("ST-004")).isInstanceOf(MeasurementNotFoundException.class);
    }

    @Test
    void filtersMeasurementsByPeriodInclusiveNewestFirst() {
        var result = service.listMeasurements(new MeasurementQuery("ST-001",
            Instant.parse("2026-05-01T10:00:00Z"), Instant.parse("2026-05-01T11:00:00Z"), null, null));
        assertThat(result).extracting(Measurement::getWaterLevel).containsExactly(470.0, 460.0);
    }

    @Test
    void rejectsFromAfterTo() {
        assertThatThrownBy(() -> service.listMeasurements(new MeasurementQuery("ST-001",
            Instant.parse("2026-05-01T11:00:00Z"), Instant.parse("2026-05-01T10:00:00Z"), null, null)))
            .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void appliesDefaultLimitAndRejectsLimitsOutsideRange() {
        for (int i = 0; i < 150; i++) {
            measurements.save(TestData.measurement("ST-002", NOW.minusSeconds(10_000 + i), 300, NORMAL));
        }
        assertThat(service.listMeasurements(MeasurementQuery.forStation("ST-002"))).hasSize(StationService.DEFAULT_LIMIT);
        assertThat(service.listMeasurements(new MeasurementQuery("ST-002", null, null, 1000, null))).hasSize(151);
        assertThat(service.listMeasurements(new MeasurementQuery("ST-002", null, null, 1, null))).hasSize(1);
        assertThatThrownBy(() -> service.listMeasurements(new MeasurementQuery("ST-002", null, null, 0, null)))
            .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> service.listMeasurements(new MeasurementQuery("ST-002", null, null, 1001, null)))
            .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void returnsEmptyListWhenNothingMatchesAndFiltersByWarningLevel() {
        assertThat(service.listMeasurements(new MeasurementQuery("ST-001",
            Instant.parse("2020-01-01T00:00:00Z"), Instant.parse("2020-01-02T00:00:00Z"), null, null))).isEmpty();
        assertThat(service.listMeasurements(new MeasurementQuery("ST-001", null, null, null, WARNING))).hasSize(2);
    }

    @Test
    void alertsContainOnlyCurrentWarningsCriticalFirst() {
        assertThat(service.listAlerts(null, null)).extracting(Measurement::getStationId)
            .containsExactly("ST-001", "ST-002");
        assertThat(service.listAlerts(null, WARNING)).extracting(Measurement::getStationId).containsExactly("ST-002");
        assertThat(service.listAlerts("Mur", null)).isEmpty();
        assertThatThrownBy(() -> service.listAlerts(null, NORMAL)).isInstanceOf(InvalidRequestException.class);
    }

    @Test
    void createStationAssignsNextIdAndValidatesThresholds() {
        var created = service.createStation("Krems", "Donau", new com.example.floodmonitor.model.Location(48.4, 15.6),
            250, 400, 500, 1800);
        assertThat(created.getId()).isEqualTo("ST-004");
        assertThatThrownBy(() -> service.createStation("X", "Donau", new com.example.floodmonitor.model.Location(48, 15),
            500, 400, 600, 100)).isInstanceOf(InvalidRequestException.class);
    }
}
