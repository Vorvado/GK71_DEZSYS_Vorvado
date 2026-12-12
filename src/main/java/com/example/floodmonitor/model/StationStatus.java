package com.example.floodmonitor.model;

/** Technischer Zustand einer Messstation. */
public enum StationStatus {
    /** Station arbeitet normal. */
    ONLINE,
    /** Wartung (z. B. Akku wird getauscht/geladen). Station misst weiter (Annahme, siehe README). */
    MAINTENANCE,
    /** Station ausgefallen, es werden keine Messungen erzeugt. */
    OFFLINE
}
