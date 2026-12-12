package com.example.floodmonitor.support;

import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.model.WarningLevel;

import java.time.Instant;

public final class TestData {
    private TestData() {}

    /** normal 300, warning 450, critical 550 */
    public static Station station(String id, String river, boolean active) {
        return new Station(id, "Station " + id, river, new Location(48.0, 16.0),
            300, 450, 550, 1000, active, StationStatus.ONLINE);
    }

    public static Measurement measurement(String stationId, Instant ts, double level, WarningLevel wl) {
        return new Measurement(stationId, ts, level, 1000, 0, 10, 80, StationStatus.ONLINE, wl);
    }
}
