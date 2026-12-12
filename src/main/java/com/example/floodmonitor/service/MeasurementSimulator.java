package com.example.floodmonitor.service;

import com.example.floodmonitor.model.Measurement;
import com.example.floodmonitor.model.Station;
import com.example.floodmonitor.model.StationStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.random.RandomGenerator;

/**
 * Erzeugt die nächste Messung einer Station aus der vorherigen (reine Funktion, kein Speichern).
 * Zufall kommt aus einem injizierten RandomGenerator, damit Tests mit festem Seed reproduzierbar sind.
 *
 * Regeln:
 *  - Niederschlag: 75 % des Vorwerts + kleines Rauschen; mit 3 % Wahrscheinlichkeit Starkregen (+10..30 mm/h).
 *  - Wasserstand: Vorwert + 1,2 cm je mm/h Regen, minus 3 % des Abstands zum Normalwasserstand
 *    (Rückgang Richtung Normal) + Rauschen; nie negativ.
 *  - Durchfluss: normalFlowRate * (waterLevel / normalWaterLevel)^1,5 (höherer Pegel -> mehr Durchfluss).
 *  - Temperatur: Vorwert +- Rauschen, Regen kühlt leicht ab.
 *  - Akku ONLINE: sinkt mit 50 % Wahrscheinlichkeit um 1 %. Bei <= 10 % -> MAINTENANCE.
 *  - Akku MAINTENANCE: wird geladen/getauscht (+15 % je Messung), ab 95 % wieder ONLINE.
 */
@Component
public class MeasurementSimulator {

    static final int MAINTENANCE_THRESHOLD = 10;
    static final int ONLINE_AGAIN_THRESHOLD = 95;

    private final RandomGenerator random;
    private final WarningLevelCalculator calculator;

    public MeasurementSimulator(RandomGenerator random, WarningLevelCalculator calculator) {
        this.random = random;
        this.calculator = calculator;
    }

    /**
     * @param previous vorherige Messung oder null (erste Messung startet bei normalWaterLevel)
     */
    public Measurement next(Station station, Measurement previous, Instant timestamp) {
        double prevLevel = previous != null ? previous.getWaterLevel() : station.getNormalWaterLevel();
        double prevRain = previous != null ? previous.getRainfall() : 0.0;
        double prevTemp = previous != null ? previous.getTemperature() : 10.0;
        int prevBattery = previous != null ? previous.getBatteryLevel() : 60 + random.nextInt(41);
        StationStatus status = station.getStatus();

        // Niederschlag
        double storm = random.nextDouble() < 0.03 ? 10 + random.nextDouble() * 20 : 0.0;
        double rainfall = clamp(prevRain * 0.75 + Math.abs(random.nextGaussian()) * 0.5 + storm, 0, 100);

        // Wasserstand
        double recession = (prevLevel - station.getNormalWaterLevel()) * 0.03;
        double waterLevel = Math.max(0, prevLevel + rainfall * 1.2 - recession + random.nextGaussian());

        // Durchfluss
        double normal = Math.max(station.getNormalWaterLevel(), 1.0);
        double flowRate = station.getNormalFlowRate() * Math.pow(waterLevel / normal, 1.5);

        // Temperatur
        double temperature = clamp(prevTemp + random.nextGaussian() * 0.3 - (rainfall > 5 ? 0.2 : 0), -30, 45);

        // Akku und Status
        int battery;
        if (status == StationStatus.MAINTENANCE) {
            battery = Math.min(100, prevBattery + 15);
            if (battery >= ONLINE_AGAIN_THRESHOLD) status = StationStatus.ONLINE;
        } else {
            battery = Math.max(0, prevBattery - (random.nextBoolean() ? 1 : 0));
            if (battery <= MAINTENANCE_THRESHOLD) status = StationStatus.MAINTENANCE;
        }

        waterLevel = round1(waterLevel);
        return new Measurement(
            station.getId(),
            timestamp,
            waterLevel,
            round1(flowRate),
            round1(rainfall),
            round1(temperature),
            battery,
            status,
            calculator.calculate(station, waterLevel));
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
