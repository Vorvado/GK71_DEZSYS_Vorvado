package com.example.floodmonitor.repository;

import com.example.floodmonitor.model.Measurement;

import java.util.List;
import java.util.Optional;

/** Speicher für Messungen. Implementierungen müssen thread-safe sein. */
public interface MeasurementRepository {
    Measurement save(Measurement measurement);
    /** Neueste Messung einer Station. */
    Optional<Measurement> findLatest(String stationId);
    /** Alle gespeicherten Messungen einer Station, aufsteigend nach Zeitstempel. */
    List<Measurement> findByStationId(String stationId);
    void deleteAll();
}
