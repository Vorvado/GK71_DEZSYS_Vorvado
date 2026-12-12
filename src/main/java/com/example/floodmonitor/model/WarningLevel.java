package com.example.floodmonitor.model;

/**
 * Hochwasser-Warnstufe. Wird ausschließlich serverseitig berechnet (siehe WarningLevelCalculator).
 * UNKNOWN = keine ausreichend aktuelle, gültige Messung vorhanden.
 */
public enum WarningLevel {
    NORMAL,
    WARNING,
    CRITICAL,
    UNKNOWN
}
