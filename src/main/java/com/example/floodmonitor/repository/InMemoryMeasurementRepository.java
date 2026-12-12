package com.example.floodmonitor.repository;

import com.example.floodmonitor.model.Measurement;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Repository;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * In-Memory-Speicher. Pro Station eine Deque, Zugriffe pro Station synchronisiert.
 * Annahme: Pro Station werden höchstens {@code measurement.history-size} Messungen behalten
 * (Default 10 000, bei 10 s Intervall ca. 27 h), damit der Speicher nicht unbegrenzt wächst.
 */
@Repository
public class InMemoryMeasurementRepository implements MeasurementRepository {

    private final ConcurrentMap<String, Deque<Measurement>> byStation = new ConcurrentHashMap<>();
    private final int maxPerStation;

    public InMemoryMeasurementRepository(@Value("${measurement.history-size:10000}") int maxPerStation) {
        if (maxPerStation < 1) throw new IllegalArgumentException("measurement.history-size must be >= 1");
        this.maxPerStation = maxPerStation;
    }

    @Override
    public Measurement save(Measurement measurement) {
        Deque<Measurement> deque = byStation.computeIfAbsent(measurement.getStationId(), id -> new ArrayDeque<>());
        synchronized (deque) {
            deque.addLast(measurement);
            while (deque.size() > maxPerStation) {
                deque.removeFirst();
            }
        }
        return measurement;
    }

    @Override
    public Optional<Measurement> findLatest(String stationId) {
        Deque<Measurement> deque = byStation.get(stationId);
        if (deque == null) return Optional.empty();
        synchronized (deque) {
            return Optional.ofNullable(deque.peekLast());
        }
    }

    @Override
    public List<Measurement> findByStationId(String stationId) {
        Deque<Measurement> deque = byStation.get(stationId);
        if (deque == null) return List.of();
        synchronized (deque) {
            return List.copyOf(deque);
        }
    }

    @Override
    public void deleteAll() {
        byStation.clear();
    }
}
