package com.example.floodmonitor.grpc.subscription;

import com.example.floodmonitor.grpc.mapper.ProtoMapper;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.WarningLevel;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;

import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Ein einzelnes Live-Abo (ein offener SubscribeMeasurements-Stream).
 *
 * Regeln, die hier durchgesetzt werden:
 * <ul>
 *   <li>Alle Zugriffe auf den ResponseObserver laufen unter {@code lock} (serialisiert).</li>
 *   <li>Nach einem Terminal-Aufruf (onCompleted/onError) oder Abbruch kein onNext mehr.</li>
 *   <li>Genau ein Terminal-Aufruf: entweder onCompleted oder onError.</li>
 *   <li>Begrenzte Warteschlange: ist sie voll (Client zu langsam), wird das Abo mit
 *       RESOURCE_EXHAUSTED beendet, statt unbegrenzt Speicher zu verbrauchen.</li>
 *   <li>Flusskontrolle: gesendet wird nur, solange {@code isReady()} true ist.</li>
 * </ul>
 */
public final class MeasurementSubscription {

    private final long id;
    private final String stationId;
    private final WarningLevel warningFilter; // null = alle
    private final ServerCallStreamObserver<com.example.floodmonitor.grpc.v1.Measurement> observer;
    private final int capacity;
    private final Executor executor;
    private final Consumer<MeasurementSubscription> onTerminated;

    private final Object lock = new Object();
    private final Queue<Measurement> queue = new ArrayDeque<>();
    private boolean terminated;
    private boolean drainScheduled;

    MeasurementSubscription(long id, String stationId, WarningLevel warningFilter,
                            ServerCallStreamObserver<com.example.floodmonitor.grpc.v1.Measurement> observer,
                            int capacity, Executor executor,
                            Consumer<MeasurementSubscription> onTerminated) {
        this.id = id;
        this.stationId = stationId;
        this.warningFilter = warningFilter;
        this.observer = observer;
        this.capacity = capacity;
        this.executor = executor;
        this.onTerminated = onTerminated;
    }

    /** Muss im Aufruf-Thread der RPC-Methode passieren (vor dem ersten onNext). */
    void attachHandlers() {
        observer.setOnCancelHandler(this::cancelledByClient); // Abbruch ODER Deadline abgelaufen
        observer.setOnReadyHandler(this::scheduleDrain);       // Client kann wieder Daten aufnehmen
    }

    long id() {
        return id;
    }

    boolean matches(Measurement m) {
        return stationId.equals(m.getStationId())
                && (warningFilter == null || warningFilter == m.getWarningLevel());
    }

    /** Wird vom Simulator-Thread aufgerufen; blockiert nie. */
    void offer(Measurement m) {
        boolean overflow = false;
        synchronized (lock) {
            if (terminated) {
                return;
            }
            if (queue.size() >= capacity) {
                overflow = true;
            } else {
                queue.add(m);
            }
        }
        if (overflow) {
            terminate(Status.RESOURCE_EXHAUSTED.withDescription(
                    "Client is too slow: more than " + capacity + " measurements pending"));
        } else {
            scheduleDrain();
        }
    }

    private void scheduleDrain() {
        synchronized (lock) {
            if (terminated || drainScheduled) {
                return;
            }
            drainScheduled = true;
        }
        executor.execute(this::drain);
    }

    private void drain() {
        synchronized (lock) {
            try {
                while (!terminated && observer.isReady() && !queue.isEmpty()) {
                    observer.onNext(ProtoMapper.toProto(queue.poll()));
                }
            } catch (RuntimeException e) {
                // z. B. Stream inzwischen geschlossen: Abo still entfernen
                terminated = true;
                queue.clear();
            } finally {
                drainScheduled = false;
            }
            if (!terminated) {
                return;
            }
        }
        onTerminated.accept(this);
    }

    /** Client hat abgebrochen oder Deadline ist abgelaufen: kein onError/onCompleted mehr senden. */
    private void cancelledByClient() {
        synchronized (lock) {
            if (terminated) {
                return;
            }
            terminated = true;
            queue.clear();
        }
        onTerminated.accept(this);
    }

    /** Server beendet das Abo mit einem Fehlerstatus (z. B. RESOURCE_EXHAUSTED, UNAVAILABLE). */
    void terminate(Status status) {
        synchronized (lock) {
            if (terminated) {
                return;
            }
            terminated = true;
            queue.clear();
            try {
                if (!observer.isCancelled()) {
                    observer.onError(status.asRuntimeException());
                }
            } catch (RuntimeException ignored) {
                // Stream war bereits geschlossen
            }
        }
        onTerminated.accept(this);
    }

    /** Regulär beenden (z. B. Server fährt herunter). */
    void complete() {
        synchronized (lock) {
            if (terminated) {
                return;
            }
            terminated = true;
            queue.clear();
            try {
                if (!observer.isCancelled()) {
                    observer.onCompleted();
                }
            } catch (RuntimeException ignored) {
            }
        }
        onTerminated.accept(this);
    }
}
