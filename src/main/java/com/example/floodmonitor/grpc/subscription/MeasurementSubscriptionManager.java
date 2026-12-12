package com.example.floodmonitor.grpc.subscription;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.WarningLevel;
import com.example.floodmonitor.service.MeasurementListener;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Verwaltet alle offenen Live-Abos. Ist selbst ein {@link MeasurementListener}
 * und wird EINMAL beim SimulationService angemeldet. Dadurch startet ein neues
 * Abo nie einen eigenen Simulator; alle Clients sehen dieselben Messungen.
 *
 * Thread-sicher: ConcurrentHashMap für die Abos, eigener Executor für das
 * Senden, damit langsame Clients den Simulator-Thread nicht blockieren.
 */
public class MeasurementSubscriptionManager implements MeasurementListener, AutoCloseable {

    public static final int DEFAULT_QUEUE_CAPACITY = 100;

    private final Map<Long, MeasurementSubscription> subscriptions = new ConcurrentHashMap<>();
    private final AtomicLong ids = new AtomicLong();
    private final int queueCapacity;
    private final ExecutorService executor;

    public MeasurementSubscriptionManager(int queueCapacity) {
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("queueCapacity must be >= 1");
        }
        this.queueCapacity = queueCapacity;
        this.executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "grpc-subscription-sender");
            t.setDaemon(true);
            return t;
        });
    }

    /** Registriert ein Abo. Ab jetzt erzeugte Messungen werden zugestellt (kein Replay). */
    public void subscribe(String stationId, WarningLevel warningFilter,
                          ServerCallStreamObserver<com.example.floodmonitor.grpc.v1.Measurement> observer) {
        MeasurementSubscription sub = new MeasurementSubscription(
                ids.incrementAndGet(), stationId, warningFilter, observer,
                queueCapacity, executor, s -> subscriptions.remove(s.id()));
        sub.attachHandlers();
        subscriptions.put(sub.id(), sub);
        if (observer.isCancelled()) { // Abbruch zwischen Validierung und Registrierung
            subscriptions.remove(sub.id());
        }
    }

    @Override
    public void onMeasurement(Measurement measurement) {
        for (MeasurementSubscription sub : subscriptions.values()) {
            if (sub.matches(measurement)) {
                sub.offer(measurement);
            }
        }
    }

    public int activeSubscriptions() {
        return subscriptions.size();
    }

    /** Beendet alle Abos mit UNAVAILABLE (Server fährt herunter). */
    @Override
    public void close() {
        for (MeasurementSubscription sub : List.copyOf(subscriptions.values())) {
            sub.terminate(Status.UNAVAILABLE.withDescription("Server is shutting down"));
        }
        executor.shutdown();
        try {
            executor.awaitTermination(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
