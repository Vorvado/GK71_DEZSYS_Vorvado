package com.example.floodmonitor.controller;

/** Body für POST /api/v1/stations. Wasserstände in cm, normalFlowRate in m³/s (optional, Default 100). */
public record CreateStationRequest(
    String name,
    String river,
    Double latitude,
    Double longitude,
    Double normalWaterLevel,
    Double warningWaterLevel,
    Double criticalWaterLevel,
    Double normalFlowRate
) {}
