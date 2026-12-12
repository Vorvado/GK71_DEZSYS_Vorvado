package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Measurement;

/**
 * Wird nach dem Speichern jeder neuen Messung aufgerufen (z. B. von gRPC-Subscriptions).
 * Wird im Simulator-Thread aufgerufen: Implementierungen dürfen nicht blockieren.
 */
@FunctionalInterface
public interface MeasurementListener {
    void onMeasurement(Measurement measurement);
}
