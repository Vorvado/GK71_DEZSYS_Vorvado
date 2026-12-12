package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.repository.MeasurementRepository;
import com.example.floodmonitor.repository.StationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Die eine, zentrale Simulation. Erzeugt alle {@code simulation.interval} ms für jede aktive,
 * nicht ausgefallene Station eine neue Messung, speichert sie und benachrichtigt alle Listener.
 * Neue Abonnenten (gRPC) melden sich nur als Listener an und starten keinen eigenen Simulator.
 */
@Service
public class SimulationService {

    private static final Logger log = LoggerFactory.getLogger(SimulationService.class);

    private final StationRepository stationRepository;
    private final MeasurementRepository measurementRepository;
    private final MeasurementSimulator simulator;
    private final Clock clock;
    private final boolean enabled;
    private final List<MeasurementListener> listeners = new CopyOnWriteArrayList<>();

    public SimulationService(StationRepository stationRepository,
                             MeasurementRepository measurementRepository,
                             MeasurementSimulator simulator,
                             Clock clock,
                             @Value("${simulation.enabled:true}") boolean enabled) {
        this.stationRepository = stationRepository;
        this.measurementRepository = measurementRepository;
        this.simulator = simulator;
        this.clock = clock;
        this.enabled = enabled;
    }

    @Scheduled(fixedRateString = "${simulation.interval:10000}")
    public void scheduledTick() {
        if (enabled) {
            tick();
        }
    }

    /** Ein Simulationsschritt für alle Stationen. Public, damit Tests ihn gezielt auslösen können. */
    public synchronized List<Measurement> tick() {
        List<Measurement> created = new ArrayList<>();
        for (Station station : stationRepository.findAll()) {
            if (!station.isOperational()) {
                continue;
            }
            Measurement previous = measurementRepository.findLatest(station.getId()).orElse(null);
            Measurement next = simulator.next(station, previous, clock.instant());
            station.setStatus(next.getStatus());
            created.add(storeAndPublish(next));
        }
        return created;
    }

    /** Speichert eine Messung und schickt sie an alle registrierten Listener. */
    public Measurement storeAndPublish(Measurement measurement) {
        measurementRepository.save(measurement);
        for (MeasurementListener listener : listeners) {
            try {
                listener.onMeasurement(measurement);
            } catch (RuntimeException e) {
                log.warn("MeasurementListener failed: {}", e.getMessage());
            }
        }
        return measurement;
    }

    public void addListener(MeasurementListener listener) {
        listeners.add(listener);
    }

    public void removeListener(MeasurementListener listener) {
        listeners.remove(listener);
    }

    public int getListenerCount() {
        return listeners.size();
    }
}
