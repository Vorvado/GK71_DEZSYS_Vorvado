package com.example.floodmonitor.config;

import com.example.floodmonitor.model.Location;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import com.example.floodmonitor.repository.StationRepository;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Legt die Standard-Messstationen an. Mit stations.seed-defaults=false abschaltbar (für Tests mit eigenen Daten).
 * Annahme: Schwellwerte und Durchflüsse sind plausible Fantasiewerte, keine echten Pegeldaten.
 * ST-005 ist absichtlich inaktiv, um den isActive-Filter zeigen zu können.
 */
@Component
@ConditionalOnProperty(name = "stations.seed-defaults", havingValue = "true", matchIfMissing = true)
public class StationDataInitializer {

    private final StationRepository repository;

    public StationDataInitializer(StationRepository repository) {
        this.repository = repository;
    }

    @PostConstruct
    public void seed() {
        repository.save(new Station("ST-001", "Wien", "Donau", new Location(48.2280, 16.4120),
            300, 450, 550, 1900, true, StationStatus.ONLINE));
        repository.save(new Station("ST-002", "Linz", "Donau", new Location(48.3069, 14.2858),
            350, 500, 620, 1500, true, StationStatus.ONLINE));
        repository.save(new Station("ST-003", "Salzburg", "Salzach", new Location(47.8000, 13.0430),
            200, 300, 380, 180, true, StationStatus.ONLINE));
        repository.save(new Station("ST-004", "Graz", "Mur", new Location(47.0707, 15.4290),
            150, 230, 300, 110, true, StationStatus.ONLINE));
        repository.save(new Station("ST-005", "Innsbruck", "Inn", new Location(47.2692, 11.3933),
            180, 260, 330, 160, false, StationStatus.ONLINE));
    }
}
