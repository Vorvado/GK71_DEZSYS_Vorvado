# Cheatsheet gRPC – Antworten auf die Fragen

Quellen stehen jeweils in eckigen Klammern, die Liste ist am Ende.

**1. Was ist gRPC, und wie unterscheidet sich das Kommunikationsmodell von REST?**
gRPC ist ein Open-Source-RPC-Framework: Der Client ruft Methoden eines entfernten Service über einen generierten Stub auf, als wären sie lokal [1][2]. REST modelliert Ressourcen, die über URLs und HTTP-Verben (GET, POST, …) mit meist JSON angesprochen werden. gRPC modelliert Operationen (`GetStation`, `SubscribeMeasurements`) mit einem streng typisierten Vertrag (`.proto`), binärer Serialisierung (Protobuf), HTTP/2 als Pflicht und eingebautem Streaming. In der REST-Vorgängeraufgabe musste der Webclient für neue Werte pollen; bei gRPC schiebt der Server sie per Stream.

**2. Welche Rolle spielt HTTP/2?**
HTTP/2 ist der Transport von gRPC [3][4]. Jeder RPC ist ein HTTP/2-Stream; viele Streams laufen gemultiplext über eine TCP-Verbindung. Binäre Frames, Header-Kompression (HPACK) und Flusskontrolle reduzieren Overhead und ermöglichen lange Streams. Der gRPC-Status wird in HTTP/2-**Trailern** (`grpc-status`, `grpc-message`) übertragen.

**3. Was sind Protocol Buffers, was ist der Zweck einer `.proto`-Datei?**
Protobuf ist ein sprachneutraler, binärer Serialisierungsmechanismus für strukturierte Daten [5]. Die `.proto`-Datei ist die Schnittstellenbeschreibung (IDL): Messages, Enums und Services. Aus ihr erzeugt `protoc` Code für viele Sprachen, hier Java (Server) und Python (Client) [2][5].

**4. Welche Teile des Java-Codes werden generiert, welche schreibt man selbst?**
Generiert [6]: Message-Klassen mit Buildern und Parsern (`Station`, `Measurement`, `ListStationsRequest`, …), Enums, und die Klasse `FloodMonitorServiceGrpc` mit der abstrakten Basisklasse `FloodMonitorServiceImplBase` sowie Stubs (blocking, async, future). Selbst geschrieben: die Service-Implementierung (`FloodMonitorGrpcService extends …ImplBase`), Mapping Domäne↔Proto (`ProtoMapper`), Fehlerbehandlung (`ExceptionHandlingInterceptor`), Serverstart (`GrpcServerLifecycle`), Abo-Verwaltung und die Fachlogik.

**5. Unterschied unary, server-streaming, client-streaming, bidirektional?**
Unary: eine Anfrage, eine Antwort. Server-Streaming: eine Anfrage, Folge von Antworten. Client-Streaming: Folge von Anfragen, eine Antwort. Bidirektional: zwei unabhängige Folgen gleichzeitig [2].

**6. Warum müssen Feldnummern stabil bleiben?**
Im Binärformat steht nur die Feldnummer (plus Wire-Typ), nicht der Name [5][7]. Ändert man eine Nummer oder vergibt sie neu, interpretieren alte Clients/Server die Bytes falsch, oft ohne Fehlermeldung. Entfernte Nummern und Namen werden daher mit `reserved` gesperrt [7].

**7. Ausgelassenes Skalarfeld vs. Feld mit Standardwert? Wie stellt man Präsenz dar?**
Bei proto3-Skalarfeldern ohne `optional` ("implicit presence") wird der Standardwert (0, "", false) nicht übertragen; der Empfänger kann "nicht gesetzt" und "Standardwert" nicht unterscheiden [8]. Präsenz bekommt man mit dem Schlüsselwort `optional` (erzeugt `hasX()`), mit Message-Feldern (z. B. `google.protobuf.Timestamp`, Wrapper-Typen wie `BoolValue`) oder mit `oneof` [8]. Im Projekt: `optional bool is_active`, `optional string river`, `optional int32 limit`, `Timestamp from/to`.

**8. Unterschied gRPC-Status vs. HTTP-Status?**
gRPC hat 17 eigene Codes (`OK`, `INVALID_ARGUMENT`, `NOT_FOUND`, `DEADLINE_EXCEEDED`, …) [9]. Sie werden als Trailer gesendet; der HTTP-Status ist bei einer gültigen gRPC-Antwort praktisch immer 200 [3]. gRPC-Codes beschreiben das Ergebnis des RPCs und sind protokollunabhängig, z. B. gibt es `CANCELLED` und `DEADLINE_EXCEEDED`, die in HTTP keine direkte Entsprechung haben [9].

**9. Was sind Deadlines und Cancellation, warum wichtig für lange Streams?**
Eine Deadline ist der Zeitpunkt, bis zu dem der Client auf das Ende des RPCs wartet; danach wird der Aufruf mit `DEADLINE_EXCEEDED` beendet, auch serverseitig [10]. Cancellation ist der explizite Abbruch durch Client (oder Server) mit `CANCELLED` [11]. Bei langen Streams verhindern sie hängende Aufrufe und erlauben dem Server, Abos zu entfernen und Ressourcen (Queues, Threads) freizugeben. Im Projekt: `setOnCancelHandler` entfernt das Abo.

**10. Aufgaben von Channel, Stub und Server-Interceptor?**
Channel: virtuelle Verbindung zu einem Server-Endpunkt, verwaltet TCP/HTTP2-Verbindungen, Wiederverbindung, Load-Balancing [2]. Stub: generierter Client-Proxy mit typisierten Methoden, der über einen Channel ruft [2][6]. Server-Interceptor: Querschnittslogik vor/nach jedem Aufruf (Logging, Auth, Fehlerabbildung) [12].

**11. Warum wird ein nativer gRPC-Service nicht wie REST aus Browser-JS konsumiert?**
Browser-APIs geben keinen Zugriff auf HTTP/2-Frames und Trailer und erzwingen nicht HTTP/2 [13]. gRPC braucht Trailer für den Status. Lösung: gRPC-Web (Protokollvariante + Proxy wie Envoy) oder ein REST-Adapter [13].

**12. Was muss sich ändern, wenn ein neuer RPC hinzukommt?**
`.proto` erweitern (rpc + neue Messages mit neuen Feldnummern), Build erzeugt Code neu, in `FloodMonitorGrpcService` die neue Methode überschreiben (sonst `UNIMPLEMENTED`), ggf. Service-/Repository-Methode und Mapper ergänzen, Tests schreiben, Python-Stubs neu generieren (passiert automatisch) und Client-Befehl hinzufügen, Doku aktualisieren. Das ist rückwärtskompatibel: alte Clients kennen den RPC einfach nicht.

**13. Ist gRPC immer schneller/geeigneter als REST?**
Nein. gRPC punktet bei vielen kleinen Aufrufen zwischen Services, Streaming, strengem Vertrag und mehreren Sprachen [1][14]. REST ist besser für Browser, öffentliche APIs, Caching über HTTP-Infrastruktur, einfache Fehlersuche mit curl. Ob gRPC schneller ist, hängt ab von Nachrichtengröße, Anzahl der Aufrufe, Verbindungsaufbau (Channel-Wiederverwendung!), Serialisierungskosten, Netzwerk-Latenz und ob HTTP/2 auf dem Weg (Proxies, Load-Balancer) unterstützt wird. Fair vergleichen heißt: gleiche Hardware, Warm-up, mehrere Läufe, Latenz-Perzentile und Durchsatz messen.

---

### Quellen
1. gRPC – Introduction to gRPC: https://grpc.io/docs/what-is-grpc/introduction/
2. gRPC – Core concepts, architecture and lifecycle: https://grpc.io/docs/what-is-grpc/core-concepts/
3. gRPC over HTTP2 (Protokollspezifikation): https://github.com/grpc/grpc/blob/master/doc/PROTOCOL-HTTP2.md
4. RFC 9113 – HTTP/2: https://www.rfc-editor.org/rfc/rfc9113
5. Protocol Buffers – Overview: https://protobuf.dev/overview/
6. gRPC Java – Generated-code reference: https://grpc.io/docs/languages/java/generated-code/
7. Protocol Buffers – Proto Best Practices (Dos and Don'ts): https://protobuf.dev/best-practices/dos-donts/
8. Protocol Buffers – Application Note: Field Presence: https://protobuf.dev/programming-guides/field_presence/
9. gRPC – Status codes: https://grpc.io/docs/guides/status-codes/
10. gRPC – Deadlines: https://grpc.io/docs/guides/deadlines/
11. gRPC – Cancellation: https://grpc.io/docs/guides/cancellation/
12. gRPC – Interceptors: https://grpc.io/docs/guides/interceptors/
13. gRPC-Web – Basics / State of gRPC in the browser: https://grpc.io/docs/platforms/web/basics/ , https://grpc.io/blog/state-of-grpc-web/
14. gRPC – Performance best practices: https://grpc.io/docs/guides/performance/
