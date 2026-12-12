package com.example.floodmonitor.service;

import com.example.floodmonitor.exception.InvalidRequestException;
import com.example.floodmonitor.exception.MeasurementNotFoundException;
import com.example.floodmonitor.exception.StationNotFoundException;
import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.repository.MeasurementRepository;
import com.example.floodmonitor.repository.StationRepository;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;

/**
 * Fachliche Abfragen mit Filtern und Validierung. Wird von REST und gRPC gemeinsam verwendet.
 * Fehler werden als StationNotFoundException, MeasurementNotFoundException oder
 * InvalidRequestException geworfen; das Mapping auf HTTP/gRPC-Status passiert in der jeweiligen Schicht.
 */
@Service
public class StationService {

    public static final int DEFAULT_LIMIT = 100;
    public static final int MAX_LIMIT = 1000;

    private final StationRepository stationRepository;
    private final MeasurementRepository measurementRepository;
    private final WarningLevelCalculator calculator;

    public StationService(StationRepository stationRepository,
                          MeasurementRepository measurementRepository,
                          WarningLevelCalculator calculator) {
        this.stationRepository = stationRepository;
        this.measurementRepository = measurementRepository;
        this.calculator = calculator;
    }

    /**
     * @param river        optional, Vergleich ohne Groß-/Kleinschreibung
     * @param isActive     optional; null = nicht filtern (unterscheidet sich von false!)
     * @param warningLevel optional, vergleicht mit der effektiven Warnstufe (inkl. UNKNOWN)
     */
    public List<Station> listStations(String river, Boolean isActive, WarningLevel warningLevel) {
        return stationRepository.findAll().stream()
            .filter(s -> isBlank(river) || s.getRiver().equalsIgnoreCase(river.trim()))
            .filter(s -> isActive == null || s.isActive() == isActive)
            .filter(s -> warningLevel == null || getEffectiveWarningLevel(s) == warningLevel)
            .toList();
    }

    public Station getStation(String stationId) {
        requireStationId(stationId);
        return stationRepository.findById(stationId)
            .orElseThrow(() -> new StationNotFoundException(stationId));
    }

    public Measurement getLatestMeasurement(String stationId) {
        getStation(stationId);
        return measurementRepository.findLatest(stationId)
            .orElseThrow(() -> new MeasurementNotFoundException(stationId));
    }

    /** Effektive Warnstufe: Warnstufe der neuesten Messung, UNKNOWN wenn keine oder veraltet. */
    public WarningLevel getEffectiveWarningLevel(Station station) {
        return calculator.effectiveLevel(measurementRepository.findLatest(station.getId()));
    }

    /** Effektive Warnstufe einer Station per ID (UNKNOWN wenn keine oder veraltete Messung). */
    public WarningLevel getCurrentWarningLevel(String stationId) {
        return getEffectiveWarningLevel(getStation(stationId));
    }

    /** Historische Messungen, neueste zuerst, höchstens limit Stück. */
    public List<Measurement> listMeasurements(MeasurementQuery query) {
        if (query == null) throw new InvalidRequestException("query is required");
        getStation(query.stationId());
        if (query.from() != null && query.to() != null && query.from().isAfter(query.to())) {
            throw new InvalidRequestException("'from' must not be after 'to'");
        }
        int limit = resolveLimit(query.limit());
        return measurementRepository.findByStationId(query.stationId()).stream()
            .filter(m -> query.from() == null || !m.getTimestamp().isBefore(query.from()))
            .filter(m -> query.to() == null || !m.getTimestamp().isAfter(query.to()))
            .filter(m -> query.warningLevel() == null || m.getWarningLevel() == query.warningLevel())
            .sorted(Comparator.comparing(Measurement::getTimestamp).reversed())
            .limit(limit)
            .toList();
    }

    /**
     * Aktuelle Warnungen: neueste, nicht veraltete Messung jeder Station mit WARNING oder CRITICAL.
     * Sortiert: CRITICAL zuerst, dann nach Station-ID.
     *
     * @param warningLevel optional; nur WARNING oder CRITICAL erlaubt, sonst InvalidRequestException
     */
    public List<Measurement> listAlerts(String river, WarningLevel warningLevel) {
        if (warningLevel != null && warningLevel != WarningLevel.WARNING && warningLevel != WarningLevel.CRITICAL) {
            throw new InvalidRequestException("warningLevel filter for alerts must be WARNING or CRITICAL");
        }
        return stationRepository.findAll().stream()
            .filter(s -> isBlank(river) || s.getRiver().equalsIgnoreCase(river.trim()))
            .flatMap(s -> measurementRepository.findLatest(s.getId()).stream())
            .filter(m -> !calculator.isOutdated(m))
            .filter(m -> m.getWarningLevel() == WarningLevel.WARNING || m.getWarningLevel() == WarningLevel.CRITICAL)
            .filter(m -> warningLevel == null || m.getWarningLevel() == warningLevel)
            .sorted(Comparator.comparing((Measurement m) -> m.getWarningLevel() == WarningLevel.CRITICAL ? 0 : 1)
                .thenComparing(Measurement::getStationId))
            .toList();
    }

    /** Legt eine neue Station mit der nächsten freien ID (ST-00x) an. */
    public synchronized Station createStation(String name, String river, Location location,
                                              double normalWaterLevel, double warningWaterLevel,
                                              double criticalWaterLevel, double normalFlowRate) {
        int next = stationRepository.findAll().stream()
            .map(Station::getId)
            .filter(id -> id.matches("ST-\\d+"))
            .mapToInt(id -> Integer.parseInt(id.substring(3)))
            .max().orElse(0) + 1;
        try {
            Station station = new Station(String.format("ST-%03d", next), name, river, location,
                normalWaterLevel, warningWaterLevel, criticalWaterLevel, normalFlowRate, true, StationStatus.ONLINE);
            return stationRepository.save(station);
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new InvalidRequestException(e.getMessage());
        }
    }

    public Station setActive(String stationId, boolean active) {
        Station station = getStation(stationId);
        station.setActive(active);
        return station;
    }

    public Station setStatus(String stationId, StationStatus status) {
        if (status == null) throw new InvalidRequestException("status is required");
        Station station = getStation(stationId);
        station.setStatus(status);
        return station;
    }

    public int countStations() {
        return stationRepository.count();
    }

    static int resolveLimit(Integer limit) {
        if (limit == null) return DEFAULT_LIMIT;
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new InvalidRequestException("limit must be between 1 and " + MAX_LIMIT);
        }
        return limit;
    }

    private static void requireStationId(String stationId) {
        if (isBlank(stationId)) throw new InvalidRequestException("stationId is required");
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
