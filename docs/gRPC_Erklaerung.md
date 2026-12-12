# gRPC einfach erklärt (für den Floodmonitor)

Diese Datei erklärt die Themen, die in der gRPC-Aufgabe **neu** sind. Was schon aus der REST-Aufgabe bekannt ist (Spring Boot, Gradle, Controller/Service/Repository, JSON/XML, HTTP-Statuscodes, Simulation), wird hier nicht noch einmal erklärt.

---

## 1. Was ist gRPC?

**RPC** heißt *Remote Procedure Call*: Man ruft eine Methode auf, die in Wirklichkeit auf einem anderen Rechner läuft, so als wäre sie lokal.

Bei REST denkt man in **Ressourcen und URLs**:
`GET /api/v1/stations/ST-001` liefert JSON.

Bei gRPC denkt man in **Methoden**:
`stub.getStation(GetStationRequest{station_id: "ST-001"})` liefert ein `Station`-Objekt.

Der Client muss keine URL zusammenbauen, kein JSON parsen und keinen HTTP-Status auswerten. Das erledigt der **generierte Code**.

| | REST (Vorgängeraufgabe) | gRPC (diese Aufgabe) |
|---|---|---|
| Denkmodell | Ressourcen + HTTP-Verben | Service mit Methoden |
| Vertrag | locker (OpenAPI optional) | streng: `.proto`-Datei |
| Datenformat | JSON/XML (Text) | Protocol Buffers (binär) |
| Transport | meist HTTP/1.1 | immer HTTP/2 |
| Client-Code | selbst schreiben | wird generiert |
| Streaming | nur mit Tricks (SSE, Polling) | eingebaut |
| Browser | direkt nutzbar | nur über gRPC-Web/Proxy |

## 2. Protocol Buffers und die `.proto`-Datei

**Protocol Buffers (Protobuf)** ist ein Format, um Daten kompakt und binär zu speichern bzw. zu übertragen. Statt `{"waterLevel": 312.5}` werden nur die **Feldnummer** und der Wert als Bytes geschickt. Das ist kleiner und schneller zu lesen als JSON.

Die **`.proto`-Datei** ist der **Vertrag** zwischen Server und Client. Darin steht:
- welche **Messages** (Datentypen) es gibt, z. B. `Station`, `Measurement`,
- welcher **Service** welche **Methoden** hat, z. B. `GetStation`.

Aus dieser einen Datei erzeugt der Compiler `protoc` Code für Java (Server) **und** Python (Client). Deshalb können Server und Client in verschiedenen Sprachen geschrieben sein und passen trotzdem garantiert zusammen.

Im Projekt: `src/main/proto/flood_monitor.proto`, Paket `floodmonitor.v1`. Das `v1` ist die Version des Vertrags.

### Feldnummern

```protobuf
message Measurement {
  string station_id = 1;
  double water_level = 3;
}
```
Die Zahl (`= 1`, `= 3`) ist das, was wirklich übertragen wird, nicht der Name. Deshalb gilt: **Feldnummern nie ändern oder wiederverwenden.** Sonst liest ein alter Client das Feld falsch. Gelöschte Felder sperrt man mit `reserved 5;`.

### Enums mit Präfix und 0-Wert

In proto3 hat jedes Enum einen Standardwert 0. Wenn man nichts schickt, kommt 0 an. Deshalb ist 0 immer `..._UNSPECIFIED` ("nichts angegeben") und kein echter Wert. Das Präfix (`WARNING_LEVEL_`) verhindert Namenskollisionen, weil Enum-Werte in Protobuf im selben Namensraum liegen.

`WARNING_LEVEL_UNKNOWN` ist etwas anderes: Das ist eine echte fachliche Aussage ("es gibt keine aktuelle Messung").

### Feldpräsenz (`optional`)

In proto3 kann man bei einem normalen `bool` nicht unterscheiden, ob `false` geschickt wurde oder **gar nichts** (beides kommt als `false` an). Für Filter ist das wichtig:
- `is_active` nicht gesetzt → alle Stationen
- `is_active = false` → nur inaktive Stationen

Mit `optional bool is_active = 2;` erzeugt der Compiler eine Methode `hasIsActive()`. Damit sieht der Server, ob das Feld wirklich gesetzt wurde. Message-Felder wie `google.protobuf.Timestamp from` haben automatisch `hasFrom()`.

### `google.protobuf.Timestamp`

Ein vordefinierter Protobuf-Typ für Zeitpunkte (Sekunden + Nanosekunden seit 1970, UTC). Er wird in Java auf `java.time.Instant` und in Python auf `datetime` umgerechnet. So geht keine Zeitzone und keine Genauigkeit verloren.

## 3. Code-Generierung im Build

Das Gradle-Plugin `com.google.protobuf` ruft bei jedem `./gradlew build` automatisch `protoc` auf:
- `protoc` erzeugt die **Message-Klassen** (`Station`, `Measurement`, Builder, …),
- das Plugin `protoc-gen-grpc-java` erzeugt die **Service-Basisklasse** und die **Stubs** (`FloodMonitorServiceGrpc`).

Der erzeugte Code liegt unter `build/generated/...` und wird **nicht** ins Git eingecheckt. Ein frischer Checkout baut trotzdem, weil der Build ihn neu erzeugt.

Für Python erzeugt `grpcio-tools` die Dateien `flood_monitor_pb2.py` (Messages) und `flood_monitor_pb2_grpc.py` (Stub). Der Client macht das beim ersten Start automatisch.

**Was man selbst schreibt:** die Implementierung der Service-Methoden (`FloodMonitorGrpcService`), den Mapper, die Fehlerbehandlung, den Serverstart und den Client.

## 4. Die vier RPC-Arten

| Art | Client schickt | Server antwortet | Im Projekt |
|---|---|---|---|
| **Unary** | 1 Nachricht | 1 Nachricht | `GetStation`, `ListStations`, … |
| **Server-Streaming** | 1 Nachricht | viele Nachrichten, über die Zeit | `SubscribeMeasurements` |
| Client-Streaming | viele | 1 | (optional, nicht gebaut) |
| Bidirektional | viele | viele, gleichzeitig | (optional, nicht gebaut) |

Server-Streaming ersetzt das ständige Nachfragen ("Polling"): Der Client meldet sich einmal an und bekommt jede neue Messung sofort geschickt.

## 5. HTTP/2

gRPC läuft immer über HTTP/2. Wichtig daran:
- **Multiplexing:** viele Aufrufe gleichzeitig über **eine** TCP-Verbindung.
- **Streams:** jede gRPC-Methode ist ein HTTP/2-Stream; lange Streams blockieren andere Aufrufe nicht.
- **Binäre Frames und Header-Kompression:** weniger Overhead.
- **Flusskontrolle:** der Empfänger bestimmt, wie schnell der Sender schicken darf.

`grpc-netty-shaded` ist der HTTP/2-Server (Netty), den gRPC-Java dafür verwendet.

## 6. Channel, Stub, Interceptor

- **Channel:** die (wiederverwendbare) Verbindung zum Server, z. B. `localhost:9090`. Teuer im Aufbau, deshalb einen pro Anwendung verwenden und beim Beenden schließen.
- **Stub:** das generierte Objekt mit den Methoden des Service. Ruft man `stub.GetStation(...)` auf, wird daraus ein Netzwerkaufruf.
  - **blockierender Stub:** wartet auf die Antwort (für Unary im Python-Client),
  - **asynchroner Stub:** `grpc.aio`, mit `async for` über den Stream (für das Live-Abo).
- **Server-Interceptor:** Code, der sich vor jeden Aufruf schaltet, ähnlich einem Filter in Spring. Im Projekt fängt `ExceptionHandlingInterceptor` alle Exceptions und macht daraus den passenden gRPC-Status. Andere typische Einsätze: Logging, Authentifizierung.

## 7. gRPC-Statuscodes

gRPC hat eigene Statuscodes statt HTTP-Codes (HTTP ist bei gRPC fast immer `200`, der echte Status steht im Trailer `grpc-status`).

| Situation | gRPC | ungefähr in REST |
|---|---|---|
| alles gut | `OK` | 200 |
| falsche Eingabe | `INVALID_ARGUMENT` | 400 |
| nicht gefunden | `NOT_FOUND` | 404 |
| Zeit abgelaufen | `DEADLINE_EXCEEDED` | 504 |
| Client hat abgebrochen | `CANCELLED` | (kein Gegenstück) |
| Server überlastet/weg | `UNAVAILABLE` | 503 |
| zu viel / zu langsam | `RESOURCE_EXHAUSTED` | 429 |
| unerwarteter Fehler | `INTERNAL` | 500 |

## 8. Deadlines und Cancellation

- **Deadline:** Der Client sagt "Ich warte höchstens 5 Sekunden". Ist die Zeit um, bricht gRPC auf beiden Seiten ab und der Client bekommt `DEADLINE_EXCEEDED`. Ohne Deadline kann ein hängender Aufruf ewig warten.
- **Cancellation:** Der Client bricht selbst ab (im Client: Strg+C). Der Server wird benachrichtigt (`setOnCancelHandler`) und räumt auf.

Bei langen Streams ist das besonders wichtig: Ohne Aufräumen würde der Server für jeden verschwundenen Client weiter Messungen sammeln und Speicher verbrauchen.

## 9. Robustes Streaming im Projekt

Das Live-Abo hält sich an diese Regeln:
1. Anfrage zuerst prüfen (Station muss existieren), erst dann anmelden.
2. Nur Messungen ab der Anmeldung, keine alten.
3. Alle Abos hängen an **einem** Simulator (ein Listener), kein Abo startet einen eigenen.
4. Zugriffe auf den Antwort-Stream sind synchronisiert (ein Lock pro Abo).
5. Nach `onCompleted()`/`onError()` kommt kein `onNext()` mehr, und nur einer der beiden wird aufgerufen.
6. **Langsame Clients:** jedes Abo hat eine begrenzte Warteschlange (Standard 100, `grpc.subscription.queue-capacity`). Gesendet wird nur, wenn der Client bereit ist (`isReady()`). Ist die Warteschlange voll, wird das Abo mit `RESOURCE_EXHAUSTED` beendet.
7. Bei Abbruch oder abgelaufener Deadline wird das Abo entfernt.

## 10. Warum der Browser nicht direkt gRPC sprechen kann

Browser-JavaScript (`fetch`, `XMLHttpRequest`) hat keinen Zugriff auf HTTP/2-Frames und **Trailer**. gRPC braucht aber genau die Trailer für den Status. Deshalb gibt es **gRPC-Web**: ein leicht anderes Protokoll, das ein Proxy (z. B. Envoy) in echtes gRPC übersetzt. Alternativ behält man für den Browser eine REST-Schnittstelle. Im Projekt bleibt die REST-API bestehen.

## 11. Rückwärtskompatible Vertragsänderung

Erlaubt, ohne alte Clients zu brechen:
- **neue Felder** mit neuen Nummern hinzufügen (alte Clients ignorieren sie),
- neue RPCs oder neue Enum-Werte hinzufügen.

Nicht erlaubt: Feldnummern ändern, Typen ändern, Felder umbenennen und wiederverwenden. Beispiel im Projekt siehe README, Abschnitt "Vertragsänderung".
