# Verwendete KI-Prompts

Werkzeug: Claude (Anthropic), Projektmodus mit mehreren Threads.

1. **Auftrag (Peter):**
   > Du hast Zugang zum Folder GK71_DEZSYS_Floodmonitor, darin befindet sich ein Java-Projekt namens Floodmonitor. Außerdem hast du die Aufgabenstellung von gRPC. Dein Ziel ist es, gRPC in dieses Projekt zu implementieren laut der Aufgabenstellung. Außerdem sollst du noch eine einfache Erklärung zu dem Thema gRPC und allen anderen Themen, die in dieser Aufgabenstellung neu sind, schreiben. Außerdem hast du die REST-Aufgabenstellung. Diese ist nur dafür da, um zu sehen, welche Themen bereits in der Vorgängeraufgabe behandelt wurden.

2. **Aufteilung durch die KI** in zwei Arbeitspakete:
   - „Fachmodell für Floodmonitor ergänzen“: Location, Measurement, WarningLevel, StationStatus, Repositories, Simulator, Warnstufen.
   - „gRPC-Server und Python-Client bauen“: `flood_monitor.proto` (floodmonitor.v1), Gradle-Codegen, Server auf 9090, Filter, Interceptor für Statuscodes, robustes Streaming, Python-CLI-Client, Tests mit In-Process-Server, README.

3. _Weitere eigene Prompts (Rückfragen, Fehlersuche) hier ergänzen._
