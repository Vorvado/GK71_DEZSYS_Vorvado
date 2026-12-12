# Fachmodell, Simulation und Warnstufen

## Pakete

| Paket | Inhalt |
|---|---|
| `model` | `Station`, `Location`, `Measurement`, `WarningLevel`, `StationStatus` (reine Fachklassen, keine Protobuf-Klassen) |
| `repository` | `StationRepository`, `MeasurementRepository` + In-Memory-Implementierungen (thread-safe) |
| `service` | `WarningLevelCalculator`, `MeasurementSimulator`, `SimulationService`, `StationService`, `MeasurementQuery`, `MeasurementListener` |
| `exception` | `StationNotFoundException`, `MeasurementNotFoundException`, `InvalidRequestException` |
| `config` | `Clock`- und Zufalls-Bean, Standard-Stationen |
| `controller` | bestehende REST-Endpunkte, jetzt auf `StationService` |

## Datenmodell

- **Station**: id, name, river, location, normalWaterLevel, warningWaterLevel, criticalWaterLevel (cm), normalFlowRate (m³/s), active, status. Bedingung: `0 <= normal < warning < critical`.
- **Measurement** (unveränderlich): stationId, timestamp (`Instant`, UTC), waterLevel (cm), flowRate (m³/s), rainfall (mm/h), temperature (°C), batteryLevel (0–100 %), status, warningLevel.
- **Standard-Stationen**: ST-001 Wien (Donau), ST-002 Linz (Donau), ST-003 Salzburg (Salzach), ST-004 Graz (Mur), ST-005 Innsbruck (Inn, inaktiv).

## Warnstufen

| Bedingung | Warnstufe |
|---|---|
| waterLevel < warningWaterLevel | NORMAL |
| warningWaterLevel ≤ waterLevel < criticalWaterLevel | WARNING |
| waterLevel ≥ criticalWaterLevel | CRITICAL |
| keine Messung, ungültiger Wert oder Messung veraltet | UNKNOWN |

**Veraltet**: älter als `measurement.max-age` (Default 30 s = 3 × Simulationsintervall). Keine Zusatzregeln für Regen oder Anstiegsgeschwindigkeit.
Die Warnstufe einer Messung wird beim Erzeugen berechnet. Die *effektive* Warnstufe einer Station ist die der neuesten Messung, oder UNKNOWN, wenn diese veraltet ist.
**Alarm** = neueste, nicht veraltete Messung einer Station mit WARNING oder CRITICAL.

## Simulation

Eine zentrale Simulation (`SimulationService`, `@Scheduled`, Intervall `simulation.interval`, abschaltbar mit `simulation.enabled=false`). Für jede Station mit `active=true` und Status ≠ OFFLINE wird pro Intervall eine Messung aus der vorherigen berechnet:

- Regen: 75 % des Vorwerts + Rauschen, mit 3 % Wahrscheinlichkeit Starkregen (+10–30 mm/h).
- Wasserstand: Vorwert + 1,2 cm pro mm/h Regen − 3 % des Abstands zum Normalwasserstand + Rauschen, nie negativ.
- Durchfluss: `normalFlowRate · (waterLevel / normalWaterLevel)^1,5`.
- Akku: sinkt langsam; bei ≤ 10 % → MAINTENANCE, dann +15 % pro Messung, ab 95 % wieder ONLINE.

Nach dem Speichern bekommen alle registrierten `MeasurementListener` die neue Messung (Hook für gRPC-Streaming).

## Filter (StationService)

- Stationen: river (ohne Groß-/Kleinschreibung), isActive (`null` = kein Filter), warningLevel (effektiv).
- Messungen: stationId (Pflicht), from/to (inklusiv, from nach to → Fehler), limit (Default 100, 1–1000), warningLevel. Ergebnis neueste zuerst.
- Alarme: river, warningLevel (nur WARNING oder CRITICAL erlaubt).

## Annahmen

1. MAINTENANCE-Stationen messen weiter (Akku wird getauscht/geladen), nur OFFLINE und inaktive Stationen erzeugen keine Messungen.
2. `normalFlowRate` ist ein zusätzliches Stationsfeld für die Durchfluss-Simulation.
3. Schwellwerte und Koordinaten sind plausible Beispielwerte, keine echten Pegeldaten.
4. Pro Station werden höchstens `measurement.history-size` (10 000) Messungen behalten.
5. Die REST-Antwort behält die alten Feldnamen (stationName, waterLevel in m, waterflow, waterTemperature), damit der Webclient unverändert läuft. waterTemperature zeigt die Lufttemperatur.
6. Station-IDs heißen jetzt `ST-001` usw. statt `1` usw.
