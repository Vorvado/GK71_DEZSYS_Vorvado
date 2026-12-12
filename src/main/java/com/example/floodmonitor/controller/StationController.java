package com.example.floodmonitor.controller;

import com.example.floodmonitor.exception.InvalidRequestException;
import com.example.floodmonitor.exception.MeasurementNotFoundException;
import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.service.StationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.List;

/** Bisherige REST-Endpunkte, jetzt auf dem gemeinsamen Fachmodell und StationService. */
@RestController
@RequestMapping("/api/v1")
public class StationController {

    private final StationService stationService;

    public StationController(StationService stationService) {
        this.stationService = stationService;
    }

    @GetMapping("/stations")
    public List<StationView> getStations() {
        return stationService.listStations(null, null, null).stream().map(this::toView).toList();
    }

    @GetMapping("/stations/{id}")
    public StationView getStation(@PathVariable String id) {
        return toView(stationService.getStation(id));
    }

    @GetMapping("/stations/count")
    public int getCount() {
        return stationService.countStations();
    }

    @PostMapping("/stations")
    public ResponseEntity<StationView> addStation(@RequestBody CreateStationRequest request) {
        if (request.latitude() == null || request.longitude() == null || request.normalWaterLevel() == null
            || request.warningWaterLevel() == null || request.criticalWaterLevel() == null) {
            throw new InvalidRequestException(
                "latitude, longitude, normalWaterLevel, warningWaterLevel and criticalWaterLevel are required");
        }
        Location location;
        try {
            location = new Location(request.latitude(), request.longitude());
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException(e.getMessage());
        }
        Station created = stationService.createStation(request.name(), request.river(), location,
            request.normalWaterLevel(), request.warningWaterLevel(), request.criticalWaterLevel(),
            request.normalFlowRate() != null ? request.normalFlowRate() : 100.0);
        return ResponseEntity
            .created(ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.getId())
                .toUri())
            .body(toView(created));
    }

    private StationView toView(Station station) {
        Measurement latest;
        try {
            latest = stationService.getLatestMeasurement(station.getId());
        } catch (MeasurementNotFoundException e) {
            latest = null;
        }
        return StationView.of(station, latest, stationService.getEffectiveWarningLevel(station));
    }
}
