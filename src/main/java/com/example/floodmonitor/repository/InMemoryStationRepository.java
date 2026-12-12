package com.example.floodmonitor.repository;

import com.example.floodmonitor.model.Station;
import org.springframework.stereotype.Repository;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

@Repository
public class InMemoryStationRepository implements StationRepository {

    private final ConcurrentMap<String, Station> stations = new ConcurrentHashMap<>();

    @Override
    public List<Station> findAll() {
        return stations.values().stream()
            .sorted(Comparator.comparing(Station::getId))
            .toList();
    }

    @Override
    public Optional<Station> findById(String id) {
        return id == null ? Optional.empty() : Optional.ofNullable(stations.get(id));
    }

    @Override
    public Station save(Station station) {
        stations.put(station.getId(), station);
        return station;
    }

    @Override
    public int count() {
        return stations.size();
    }
}
