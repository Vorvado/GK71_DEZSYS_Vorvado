# DEZSYS_GK72_FLOODMONITOR_GRPC

Hochwasser-Frühwarnsystem mit **gRPC-Schnittstelle** (Java-Server, Python-Client).
Ausgangspunkt ist die REST-Übung `DEZSYS_GK71_FLOODMONITOR_REST` (alte Beschreibung: [docs/README_REST.md](docs/README_REST.md)). Die REST-API bleibt parallel erhalten und nutzt dieselbe Fachlogik und dieselben Daten.

GitHub: _Link hier eintragen_

| Dokument | Inhalt |
|---|---|
| [docs/gRPC_Erklaerung.md](docs/gRPC_Erklaerung.md) | einfache Erklärung von gRPC und allen neuen Themen |
| [docs/Cheatsheet.md](docs/Cheatsheet.md) | Antworten auf die Fragen mit Quellen |
| [FACHMODELL.md](FACHMODELL.md) | Datenmodell, Simulation, Warnstufen-Regeln |
| [docs/console-transcript.md](docs/console-transcript.md) | Konsolen-Mitschnitt aller Client-Befehle |
| [docs/AI_Prompts.md](docs/AI_Prompts.md) | verwendete KI-Prompts |

---

## 1. Schnellstart

Voraussetzungen: Java 17+, Python 3.9+. Gradle muss nicht installiert sein (Wrapper).

```bash
# Bauen inkl. Code-Generierung aus src/main/proto und allen Tests
./gradlew clean build

# Server starten (REST auf 8080, gRPC auf 9090)
./gradlew bootRun
# oder mit anderem Port / kürzerem Simulationsintervall:
./gradlew bootRun --args='--grpc.server.port=9191 --simulation.interval=2000'
```

Client (in einem zweiten Terminal):

```bash
cd client
python -m venv .venv && source .venv/bin/activate     # Windows: .venv\Scripts\activate
pip install -r requirements.txt
python flood_client.py stations
```

Der Client erzeugt seine Python-Stubs beim ersten Start automatisch aus `../src/main/proto/flood_monitor.proto` (Ordner `client/generated/`, nicht im Git).

### Konfiguration

| Server (`application.properties` oder `--key=value`) | Standard | Bedeutung |
|---|---|---|
| `grpc.server.port` | `9090` | gRPC-Port |
| `grpc.server.address` | `0.0.0.0` | Bind-Adresse |
| `grpc.server.enabled` | `true` | gRPC-Server ein/aus |
| `grpc.subscription.queue-capacity` | `100` | max. wartende Messungen pro Abo |
| `simulation.interval` | `10000` | Simulationsintervall in ms |
| `measurement.max-age` | `30s` | ab wann eine Messung veraltet ist (→ UNKNOWN) |

| Client | Standard |
|---|---|
| `--host` / Umgebungsvariable `FLOODMONITOR_HOST` | `localhost` |
| `--port` / `FLOODMONITOR_PORT` | `9090` |
| `--timeout` (Deadline für Unary-Aufrufe, s) | `5` |

---

## 2. Architektur

```
src/main/proto/flood_monitor.proto        gRPC-Vertrag (floodmonitor.v1)
build/generated/source/proto/...          generierter Code (nicht im Git)

com.example.floodmonitor
├── model/          Domänenklassen: Station, Location, Measurement, WarningLevel, StationStatus
├── repository/     thread-sichere In-Memory-Repositories
├── service/        StationService (Filter, Validierung), WarningLevelCalculator,
│                   SimulationService (EIN zentraler Simulator + MeasurementListener-Hook)
├── exception/      StationNotFound-, MeasurementNotFound-, InvalidRequestException
├── controller/     REST-API (weiter nutzbar)
└── grpc/
    ├── mapper/ProtoMapper                    Domäne <-> Protobuf
    ├── error/GrpcExceptionTranslator         zentrale Exception -> Status-Zuordnung
    ├── error/ExceptionHandlingInterceptor    Server-Interceptor, der sie anwendet
    ├── subscription/MeasurementSubscription(Manager)   Live-Abos, Backpressure, Aufräumen
    ├── FloodMonitorGrpcService               RPC-Implementierung (delegiert an StationService)
    ├── GrpcServerLifecycle                   Netty-Server start/stop mit Spring
    └── GrpcServerConfig                      Spring-Verdrahtung

client/flood_client.py                    Python-CLI (blocking Stub + grpc.aio Stub)
client/compat_demo.py                     Demo: alter Client gegen neuen Server
```

```
 Python-Client ──HTTP/2──► Interceptor ─► FloodMonitorGrpcService ─► StationService ─► Repositories
                                                    │                                     ▲
                                                    └► SubscriptionManager ◄── Listener ── SimulationService
 Browser ──HTTP/1.1──► StationController ─────────────────────► StationService (gleiche Daten)
```

Die gRPC-Schicht enthält keine Fachlogik: Sie übersetzt Proto → Domäne, ruft den `StationService` auf und übersetzt zurück. Domänenklassen und generierte Proto-Klassen liegen in getrennten Paketen (`model` vs. `grpc.v1`).

---

## 3. API-Dokumentation (`floodmonitor.v1.FloodMonitorService`)

| RPC | Typ | Request-Felder | Antwort | Fehler |
|---|---|---|---|---|
| `ListStations` | unary | `optional river`, `optional is_active`, `warning_level` | `stations[]` | INVALID_ARGUMENT (ungültiges Enum) |
| `GetStation` | unary | `station_id` (Pflicht) | `Station` | INVALID_ARGUMENT, NOT_FOUND |
| `GetLatestMeasurement` | unary | `station_id` (Pflicht) | `Measurement` | INVALID_ARGUMENT, NOT_FOUND (Station oder Messung) |
| `ListMeasurements` | unary | `station_id`, `from`, `to`, `optional limit`, `warning_level` | `measurements[]` (neueste zuerst) | INVALID_ARGUMENT (from>to, limit∉1..1000), NOT_FOUND |
| `ListAlerts` | unary | `optional river`, `warning_level` (nur WARNING/CRITICAL) | `alerts[]` (Station + Messung) | INVALID_ARGUMENT |
| `SubscribeMeasurements` | server stream | `station_id`, `warning_level` | `stream Measurement` | INVALID_ARGUMENT, NOT_FOUND, RESOURCE_EXHAUSTED, UNAVAILABLE |

Filter-Semantik:
- `river`, `is_active`, `limit` sind `optional` → `hasX()`: **nicht gesetzt = kein Filter**. `is_active=false` liefert nur inaktive Stationen.
- `warning_level = WARNING_LEVEL_UNSPECIFIED (0)` = kein Filter. Unbekannte Zahlenwerte → INVALID_ARGUMENT.
- `from`/`to` sind `google.protobuf.Timestamp` (Message → Präsenz), beide inklusiv.
- `limit`: nicht gesetzt → 100, erlaubt 1..1000.
- **Alert** = neueste Messung einer Station mit WARNING oder CRITICAL, die nicht älter als `measurement.max-age` ist.
- `Station.current_warning_level` = effektive Warnstufe (UNKNOWN, wenn keine oder veraltete Messung).

### Mapping- und Enum-Konventionen

| Domäne (Java) | Wire (Proto) |
|---|---|
| `WarningLevel.NORMAL/WARNING/CRITICAL/UNKNOWN` | `WARNING_LEVEL_NORMAL/…/UNKNOWN` (1–4) |
| – (kein Wert / kein Filter) | `WARNING_LEVEL_UNSPECIFIED = 0` |
| `StationStatus.ONLINE/MAINTENANCE/OFFLINE` | `STATION_STATUS_ONLINE/…/OFFLINE` (1–3), `…_UNSPECIFIED = 0` |
| `Instant` (UTC, ns) | `google.protobuf.Timestamp` (Sekunden + Nanos) |
| camelCase-Getter (`getFlowRate`) | snake_case-Felder (`flow_rate`) |
| Einheiten: Pegel cm, Abfluss m³/s, Regen mm/h, Temperatur °C, Akku % (int 0–100) | gleich |

Alle Umwandlungen sind in `ProtoMapper` gebündelt.

### Inspektion mit grpcurl

Der Server hat **Server Reflection** aktiviert, deshalb braucht grpcurl keine `.proto`-Datei:

```bash
grpcurl -plaintext localhost:9090 list
grpcurl -plaintext localhost:9090 describe floodmonitor.v1.FloodMonitorService
grpcurl -plaintext -d '{"is_active": false}' localhost:9090 floodmonitor.v1.FloodMonitorService/ListStations
grpcurl -plaintext -d '{"station_id": "ST-001"}' localhost:9090 floodmonitor.v1.FloodMonitorService/GetStation
grpcurl -plaintext -d '{"station_id": "ST-001", "from": "2026-12-12T10:00:00Z", "limit": 5}' \
        localhost:9090 floodmonitor.v1.FloodMonitorService/ListMeasurements
grpcurl -plaintext -d '{"warning_level": "WARNING_LEVEL_CRITICAL"}' localhost:9090 floodmonitor.v1.FloodMonitorService/ListAlerts
grpcurl -plaintext -max-time 30 -d '{"station_id": "ST-001"}' localhost:9090 floodmonitor.v1.FloodMonitorService/SubscribeMeasurements
```

Alternativ: Postman (gRPC-Request, „Use server reflection“).

---

## 4. Python-Client

| Befehl | Zweck |
|---|---|
| `python flood_client.py stations [--river R] [--active true/false] [--warning-level L]` | Stationen |
| `python flood_client.py station ST-001` | eine Station |
| `python flood_client.py latest ST-001` | letzte Messung |
| `python flood_client.py measurements ST-001 [--from ISO] [--to ISO] [--limit N] [--warning-level L]` | Historie |
| `python flood_client.py alerts [--river R] [--warning-level WARNING/CRITICAL]` | aktuelle Warnungen |
| `python flood_client.py subscribe ST-001 [--warning-level L] [--deadline S] [--max N]` | Live-Abo, **Strg+C** bricht ab |
| `python flood_client.py shell` | interaktiv; alle Befehle über **einen** Kanal |

Globale Optionen (`--host`, `--port`, `--timeout`) stehen **vor** dem Befehl, z. B. `python flood_client.py --timeout 2 station ST-001`.

- Unary: **blockierender Stub** (`grpc.insecure_channel`), jede Anfrage mit Deadline (`--timeout`, Standard 5 s).
- Live-Abo: **asynchroner Stub** (`grpc.aio`), `async for` über den Stream; Abbruch per Strg+C (`call.cancel()`), per `--deadline` oder nach `--max` Messungen. Der Server läuft weiter.
- Kanäle werden wiederverwendet und mit `with`/`async with` sauber geschlossen.
- Fehler werden verständlich angezeigt, z. B. `Nicht gefunden [NOT_FOUND]: Station XYZ was not found`.

Beispielausgaben: [docs/console-transcript.md](docs/console-transcript.md).

---

## 5. Fehlerbehandlung, Deadlines, Cancellation, Aufräumen

**Zentrale Statusabbildung:** `GrpcExceptionTranslator` ordnet Exceptions Statuscodes zu, `ExceptionHandlingInterceptor` wendet das auf jeden Aufruf an. Der Service-Code wirft nur Fachexceptions.

| Exception / Situation | Status |
|---|---|
| `InvalidRequestException`, ungültiges Enum | `INVALID_ARGUMENT` |
| `StationNotFoundException`, `MeasurementNotFoundException` | `NOT_FOUND` |
| Client-Deadline abgelaufen | `DEADLINE_EXCEEDED` (von gRPC selbst) |
| Client bricht ab | `CANCELLED` (von gRPC selbst) |
| Executor überlastet / Server fährt herunter | `UNAVAILABLE` |
| Abo-Queue voll (langsamer Client) | `RESOURCE_EXHAUSTED` |
| alles andere | `INTERNAL` mit neutraler Meldung, Stacktrace nur im Server-Log |

Authentifizierung ist nicht implementiert (optional).

**Deadlines:** Der Client setzt bei jedem Unary-Aufruf eine endliche Deadline. Das Abo hat eine optionale Deadline (`--deadline`) und kann jederzeit abgebrochen werden.

**Streaming-Lebenszyklus** (`MeasurementSubscription`):
1. Der Request wird **vor** dem Registrieren validiert (Station muss existieren).
2. Nur nach dem Registrieren erzeugte Messungen werden zugestellt, kein Replay.
3. Alle Abos hängen an einem einzigen `MeasurementListener` beim zentralen `SimulationService`. Ein neues Abo startet keinen Simulator.
4. Jeder Zugriff auf den `StreamObserver` passiert unter einem Lock pro Abo (serialisiert).
5. Ein `terminated`-Flag verhindert `onNext()` nach einem Terminal-Aufruf und stellt sicher, dass nur **entweder** `onCompleted()` **oder** `onError()` aufgerufen wird.
6. `setOnCancelHandler` (feuert bei Client-Abbruch **und** abgelaufener Deadline) entfernt das Abo und leert die Queue.
7. Beim Herunterfahren werden zuerst alle Abos mit `UNAVAILABLE` beendet, dann der Server gestoppt.
8. Wird eine Station inaktiv/offline, bleibt das Abo offen und bekommt einfach keine Messungen.

**Slow-Client-Strategie:** Der Simulator-Thread legt Messungen nur in eine **begrenzte Queue** pro Abo (Standard 100) und blockiert nie. Ein eigener Sender-Thread schickt, solange `isReady()` true ist (HTTP/2-Flusskontrolle); `setOnReadyHandler` setzt das Senden fort, sobald der Client wieder aufnimmt. Läuft die Queue voll, wird das Abo mit `RESOURCE_EXHAUSTED` beendet. So gibt es kein unbegrenztes Puffern, und ein langsamer Client bremst weder den Simulator noch andere Clients.

---

## 6. Simulation und Warnregeln

Kurzfassung (Details in [FACHMODELL.md](FACHMODELL.md)):
- 5 Stationen (ST-001…ST-005), ST-005 inaktiv. Ein zentraler Simulator, Intervall `simulation.interval`.
- Neue Werte hängen vom Vorwert ab (Regen → Pegel → Abfluss), Pegel ≥ 0, Akku 0–100, keine Messungen für inaktive/offline Stationen.
- Warnstufe: `< warning` → NORMAL, `≥ warning` und `< critical` → WARNING, `≥ critical` → CRITICAL.
- **Veraltet**: Messung älter als `measurement.max-age` (30 s = 3 × Intervall) → effektive Warnstufe UNKNOWN, kein Alert.
- Keine Zusatzregeln für Regen oder Anstiegsgeschwindigkeit. Clients können Warnstufen weder berechnen noch überschreiben (es gibt kein Schreib-RPC dafür).

---

## 7. Tests

`./gradlew test`: Die gRPC-Tests laufen über die **generierten Stubs** gegen einen **In-Process-Server** (`InProcessServerBuilder`/`InProcessChannelBuilder`), mit steuerbarer Uhr (`MutableClock`), fixen Testdaten und abgeschaltetem Zufalls-Simulator.

| Anforderung | Test (`FloodMonitorGrpcIntegrationTest` bzw. `ProtoMapperTest`) |
|---|---|
| Alle Stationen | `listsAllStations` |
| Existierende Station | `getsExistingStation` |
| Unbekannte Station → NOT_FOUND | `unknownStationReturnsNotFound` |
| Letzte Messung | `getsLatestMeasurement`, `latestMeasurementNotFoundWhenNoneExists` |
| Zeitraum-Filter | `filtersMeasurementsByPeriod` |
| from > to → INVALID_ARGUMENT | `rejectsFromAfterTo` |
| `is_active` weggelassen ≠ false | `omittedIsActiveDiffersFromFalse` |
| NORMAL/WARNING/CRITICAL inkl. Grenzen | `calculatesWarningLevelsIncludingBoundaries` (449.99/450/549.99/550), `outdatedMeasurementGivesUnknownAndNoAlert`, zusätzlich `WarningLevelCalculatorTest` |
| Default-Limit, Limit außerhalb → Fehler | `appliesDefaultLimitAndRejectsOutOfRange` (0, 1, 100, 1000, 1001, -5) |
| Leere Liste | `returnsEmptyListWhenNothingMatches` |
| Mehrere neue Messungen per Abo | `Subscription.deliversMultipleNewMeasurementsWithoutReplay`, `deliversSimulatedMeasurementsFromSharedSimulator` |
| Andere Stationen/Warnstufen ausgeschlossen | `Subscription.excludesOtherStationsAndWarningLevels` |
| Abo entfernt nach Cancel | `Subscription.removesSubscriptionAfterClientCancellation`, `removesSubscriptionWhenDeadlineExpires` |
| DEADLINE_EXCEEDED bei verzögerter Anfrage | `delayedRequestExceedsDeadline` (Test-Interceptor verzögert 500 ms, Deadline 100 ms) |
| Timestamps/Enums beim Mapping | `preservesTimestampAndEnumsOverTheWire`, `ProtoMapperTest` |
| zusätzlich | langsamer Client → RESOURCE_EXHAUSTED, Validierung vor dem Stream, Filter river/warning_level, Alerts, ungültiger Enum-Wert |

---

## 8. Rückwärtskompatible Vertragsänderung (Demo)

`Station` hatte in Version v1.0 ([docs/contract/flood_monitor_v1_0.proto](docs/contract/flood_monitor_v1_0.proto)) nur die Felder 1–8. In der aktuellen Version kamen **neue Felder mit neuen Nummern** dazu:

```protobuf
WarningLevel current_warning_level = 9;
StationStatus status = 10;
```

Bestehende Nummern wurden nicht verändert. `client/compat_demo.py` erzeugt Stubs aus dem alten Vertrag und ruft damit den neuen Server auf:

```text
Alter Client (v1.0) hat vom neuen Server erhalten:
  id=ST-001 name=Wien river=Donau aktiv=True
  Unbekannte Felder vom neuen Server (ignoriert): [9, 10]
  -> Aufruf trotzdem erfolgreich: Änderung ist rückwärtskompatibel.
```

Regeln: nur Felder, RPCs oder Enum-Werte **hinzufügen**; Nummern nie ändern oder wiederverwenden; entfernte Felder mit `reserved` sperren; inkompatible Änderungen → neues Paket `floodmonitor.v2`.

---

## 9. Vergleich mit der REST-Implementierung

| Aspekt | REST (GK71) | gRPC (GK72) |
|---|---|---|
| Vertrag | implizit, OpenAPI per Springdoc generiert | explizit `.proto`, Code daraus generiert |
| Format | JSON/XML, menschenlesbar | Protobuf binär, kleiner, nicht direkt lesbar |
| Transport | HTTP/1.1 | HTTP/2 (Multiplexing, Flusskontrolle) |
| Live-Daten | Webclient muss pollen | Server-Streaming, Push ab Anmeldung |
| Fehler | HTTP-Status 400/404/500 | gRPC-Status INVALID_ARGUMENT/NOT_FOUND/… |
| Typsicherheit im Client | JSON von Hand auswerten | generierte Klassen |
| Optional/Null | Feld fehlt oder `null` | `optional` + `hasX()` nötig |
| Timeouts | Client-Timeout, Server merkt nichts | Deadline wird an den Server übertragen |
| Browser | direkt | nur über gRPC-Web + Proxy |
| Debugging | Browser, curl | grpcurl/Postman mit Reflection |

Beide nutzen dieselbe Fachlogik (`StationService`), dieselben Repositories und denselben Simulator.

Fazit: Für den Python-Client und Live-Daten ist gRPC besser geeignet (Streaming, strenger Vertrag, Deadlines). Für den Browser-Webclient bleibt REST die einfachere Lösung, deshalb laufen beide parallel. Ein echter Geschwindigkeitsvergleich müsste Durchsatz und Latenz-Perzentile beider Schnittstellen mit gleichen Daten, Warm-up und wiederverwendeten Verbindungen messen; das wurde hier nicht gemacht.

---

## 10. Reflexion (Probleme)

_Bitte mit eigenen Erfahrungen ergänzen._ Punkte aus der Umsetzung:
- Das Starter-Projekt hatte noch kein vollständiges Fachmodell (Location, Measurement, Warnstufen); das musste zuerst gebaut werden.
- `from` ist in Python ein Schlüsselwort: das Proto-Feld wird mit `getattr(req, "from")` gesetzt.
- In proto3 lässt sich `is_active=false` ohne `optional` nicht von „nicht gesetzt“ unterscheiden.
- Das Streaming robust zu machen (Abbruch, Deadline, langsame Clients, kein `onNext` nach dem Ende) war deutlich aufwändiger als die Unary-RPCs.
- Langsamen Client testen: Der Test-Client fordert mit `disableAutoRequestWithInitial(0)` keine Nachrichten an, dadurch läuft die Server-Queue voll.
