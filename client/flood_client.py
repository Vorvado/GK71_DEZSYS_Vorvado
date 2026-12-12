#!/usr/bin/env python3
"""Flood-Monitor gRPC-Kommandozeilen-Client.

Spricht direkt mit dem gRPC-Server (nicht über REST).

 * Unary-Aufrufe   -> generierter *blockierender* Stub (grpc.insecure_channel)
 * Live-Abo        -> generierter *asynchroner* Stub (grpc.aio)

Die Python-Stubs werden beim ersten Start automatisch aus
../src/main/proto/flood_monitor.proto erzeugt (kein manuelles protoc nötig).

Beispiele:
    python flood_client.py stations --river Donau --active true
    python flood_client.py station ST-001
    python flood_client.py latest ST-001
    python flood_client.py measurements ST-001 --from 2026-12-12T10:00:00Z --limit 5
    python flood_client.py alerts --warning-level CRITICAL
    python flood_client.py subscribe ST-001 --deadline 60      (Strg+C bricht ab)
    python flood_client.py shell                               (interaktiv, ein Kanal)
"""
from __future__ import annotations

import argparse
import asyncio
import os
import shlex
import signal
import sys
from datetime import datetime, timezone
from pathlib import Path

HERE = Path(__file__).resolve().parent
PROTO_DIR = Path(os.environ.get("FLOODMONITOR_PROTO_DIR", HERE.parent / "src" / "main" / "proto"))
GEN_DIR = HERE / "generated"
PROTO_FILE = PROTO_DIR / "flood_monitor.proto"


# ---------------------------------------------------------------------------
# Code-Generierung (einmalig bzw. wenn sich die .proto-Datei ändert)
# ---------------------------------------------------------------------------
def ensure_generated() -> None:
    target = GEN_DIR / "flood_monitor_pb2.py"
    if target.exists() and target.stat().st_mtime >= PROTO_FILE.stat().st_mtime:
        return
    import grpc_tools
    from grpc_tools import protoc

    GEN_DIR.mkdir(exist_ok=True)
    well_known = Path(grpc_tools.__file__).parent / "_proto"
    rc = protoc.main([
        "grpc_tools.protoc",
        f"-I{PROTO_DIR}",
        f"-I{well_known}",
        f"--python_out={GEN_DIR}",
        f"--pyi_out={GEN_DIR}",
        f"--grpc_python_out={GEN_DIR}",
        str(PROTO_FILE),
    ])
    if rc != 0:
        sys.exit(f"Fehler: Code-Generierung aus {PROTO_FILE} fehlgeschlagen (rc={rc})")


ensure_generated()
sys.path.insert(0, str(GEN_DIR))

import grpc  # noqa: E402
from google.protobuf.timestamp_pb2 import Timestamp  # noqa: E402

import flood_monitor_pb2 as pb  # noqa: E402
import flood_monitor_pb2_grpc as pb_grpc  # noqa: E402

# ---------------------------------------------------------------------------
# Hilfsfunktionen für Anzeige und Parameter
# ---------------------------------------------------------------------------
WARNING_CHOICES = ["NORMAL", "WARNING", "CRITICAL", "UNKNOWN"]

STATUS_TEXT = {
    grpc.StatusCode.INVALID_ARGUMENT: "Ungültige Anfrage",
    grpc.StatusCode.NOT_FOUND: "Nicht gefunden",
    grpc.StatusCode.DEADLINE_EXCEEDED: "Zeitlimit (Deadline) überschritten",
    grpc.StatusCode.CANCELLED: "Abgebrochen",
    grpc.StatusCode.UNAVAILABLE: "Server nicht erreichbar",
    grpc.StatusCode.RESOURCE_EXHAUSTED: "Abo beendet (Client zu langsam)",
    grpc.StatusCode.INTERNAL: "Interner Serverfehler",
    grpc.StatusCode.UNAUTHENTICATED: "Nicht angemeldet",
    grpc.StatusCode.PERMISSION_DENIED: "Keine Berechtigung",
}


def warning_enum(name: str | None) -> int:
    if not name:
        return pb.WARNING_LEVEL_UNSPECIFIED
    return pb.WarningLevel.Value(f"WARNING_LEVEL_{name.upper()}")


def enum_short(enum_type, value: int, prefix: str) -> str:
    return enum_type.Name(value).removeprefix(prefix)


def parse_ts(text: str) -> Timestamp:
    dt = datetime.fromisoformat(text.replace("Z", "+00:00"))
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    ts = Timestamp()
    ts.FromDatetime(dt.astimezone(timezone.utc))
    return ts


def parse_bool(text: str) -> bool:
    if text.lower() in ("true", "1", "yes", "ja"):
        return True
    if text.lower() in ("false", "0", "no", "nein"):
        return False
    raise argparse.ArgumentTypeError("erwartet true oder false")


def fmt_ts(ts: Timestamp) -> str:
    if not ts.seconds and not ts.nanos:
        return "-"
    return ts.ToDatetime(tzinfo=timezone.utc).astimezone().strftime("%Y-%m-%d %H:%M:%S")


MEAS_HEADER = (f"{'Station':<8} {'Zeit':<19} {'Pegel cm':>9} {'Abfl. m3/s':>10} "
               f"{'Regen mm/h':>10} {'Temp C':>7} {'Akku %':>6}  {'Status':<11} Warnstufe")


def fmt_measurement(m) -> str:
    return (f"{m.station_id:<8} {fmt_ts(m.timestamp):<19} {m.water_level:>9.1f} {m.flow_rate:>10.1f} "
            f"{m.rainfall:>10.1f} {m.temperature:>7.1f} {m.battery_level:>6d}  "
            f"{enum_short(pb.StationStatus, m.status, 'STATION_STATUS_'):<11} "
            f"{enum_short(pb.WarningLevel, m.warning_level, 'WARNING_LEVEL_')}")


def fmt_station(s) -> str:
    return (f"{s.id:<8} {s.name:<22} {s.river:<10} "
            f"({s.location.latitude:.4f}, {s.location.longitude:.4f})  "
            f"normal/warn/krit: {s.normal_water_level:.0f}/{s.warning_water_level:.0f}/"
            f"{s.critical_water_level:.0f} cm  aktiv={'ja' if s.is_active else 'nein'}  "
            f"{enum_short(pb.StationStatus, s.status, 'STATION_STATUS_')}  "
            f"{enum_short(pb.WarningLevel, s.current_warning_level, 'WARNING_LEVEL_')}")


def print_error(err: grpc.RpcError) -> None:
    code = err.code()
    text = STATUS_TEXT.get(code, "Fehler")
    print(f"{text} [{code.name}]: {err.details()}", file=sys.stderr)


# ---------------------------------------------------------------------------
# Unary-Aufrufe (blockierender Stub, ein wiederverwendeter Kanal)
# ---------------------------------------------------------------------------
def run_unary(args, stub: pb_grpc.FloodMonitorServiceStub) -> None:
    t = args.timeout  # endliche Deadline für jeden Unary-Aufruf

    if args.cmd == "stations":
        req = pb.ListStationsRequest(warning_level=warning_enum(args.warning_level))
        if args.river is not None:
            req.river = args.river
        if args.active is not None:          # Präsenz: nur setzen, wenn angegeben
            req.is_active = args.active
        resp = stub.ListStations(req, timeout=t)
        for s in resp.stations:
            print(fmt_station(s))
        print(f"-- {len(resp.stations)} Station(en)")

    elif args.cmd == "station":
        print(fmt_station(stub.GetStation(pb.GetStationRequest(station_id=args.station_id), timeout=t)))

    elif args.cmd == "latest":
        m = stub.GetLatestMeasurement(pb.GetLatestMeasurementRequest(station_id=args.station_id), timeout=t)
        print(MEAS_HEADER)
        print(fmt_measurement(m))

    elif args.cmd == "measurements":
        req = pb.ListMeasurementsRequest(station_id=args.station_id,
                                         warning_level=warning_enum(args.warning_level))
        if args.from_:
            getattr(req, "from").CopyFrom(parse_ts(args.from_))   # "from" ist Python-Keyword
        if args.to:
            req.to.CopyFrom(parse_ts(args.to))
        if args.limit is not None:
            req.limit = args.limit
        resp = stub.ListMeasurements(req, timeout=t)
        print(MEAS_HEADER)
        for m in resp.measurements:
            print(fmt_measurement(m))
        print(f"-- {len(resp.measurements)} Messung(en)")

    elif args.cmd == "alerts":
        req = pb.ListAlertsRequest(warning_level=warning_enum(args.warning_level))
        if args.river is not None:
            req.river = args.river
        resp = stub.ListAlerts(req, timeout=t)
        if not resp.alerts:
            print("Keine aktuellen Warnungen.")
        else:
            print(f"{'Name':<22} {MEAS_HEADER}")
            for a in resp.alerts:
                print(f"{a.station.name:<22} {fmt_measurement(a.measurement)}")
        print(f"-- {len(resp.alerts)} Warnung(en)")


# ---------------------------------------------------------------------------
# Live-Abo (asynchroner Stub, abbrechbar mit Strg+C oder per Deadline)
# ---------------------------------------------------------------------------
async def run_subscribe(args, target: str) -> int:
    async with grpc.aio.insecure_channel(target) as channel:
        stub = pb_grpc.FloodMonitorServiceStub(channel)
        req = pb.SubscribeMeasurementsRequest(station_id=args.station_id,
                                              warning_level=warning_enum(args.warning_level))
        call = stub.SubscribeMeasurements(req, timeout=args.deadline)  # None = ohne Deadline

        loop = asyncio.get_running_loop()
        try:  # Strg+C bricht nur das Abo ab, nicht den Server
            loop.add_signal_handler(signal.SIGINT, call.cancel)
        except NotImplementedError:  # Windows
            signal.signal(signal.SIGINT, lambda *_: loop.call_soon_threadsafe(call.cancel))

        deadline_text = f"{args.deadline} s" if args.deadline else "keine"
        print(f"Abo für {args.station_id} gestartet (Deadline: {deadline_text}, Strg+C zum Beenden)")
        print(MEAS_HEADER)
        count = 0
        try:
            async for m in call:
                count += 1
                print(fmt_measurement(m), flush=True)
                if args.max and count >= args.max:
                    call.cancel()
                    break
        except asyncio.CancelledError:
            pass
        except grpc.aio.AioRpcError as err:
            if err.code() == grpc.StatusCode.CANCELLED:
                pass
            elif err.code() == grpc.StatusCode.DEADLINE_EXCEEDED:
                print(f"Abo beendet: Deadline von {args.deadline} s erreicht.")
            else:
                print_error(err)
                return 1
        print(f"Abo beendet, {count} Messung(en) empfangen.")
        return 0


# ---------------------------------------------------------------------------
# Kommandozeile
# ---------------------------------------------------------------------------
def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(description="Flood-Monitor gRPC-Client")
    p.add_argument("--host", default=os.environ.get("FLOODMONITOR_HOST", "localhost"))
    p.add_argument("--port", type=int, default=int(os.environ.get("FLOODMONITOR_PORT", "9090")))
    p.add_argument("--timeout", type=float, default=5.0, help="Deadline für Unary-Aufrufe in s (Standard 5)")
    sub = p.add_subparsers(dest="cmd", required=True)

    s = sub.add_parser("stations", help="Stationen auflisten")
    s.add_argument("--river")
    s.add_argument("--active", type=parse_bool, help="true/false; weglassen = kein Filter")
    s.add_argument("--warning-level", choices=WARNING_CHOICES)

    for name, hlp in (("station", "eine Station anzeigen"), ("latest", "letzte Messung anzeigen")):
        x = sub.add_parser(name, help=hlp)
        x.add_argument("station_id")

    m = sub.add_parser("measurements", help="historische Messungen")
    m.add_argument("station_id")
    m.add_argument("--from", dest="from_", help="ISO-8601, z.B. 2026-12-12T10:00:00Z")
    m.add_argument("--to", help="ISO-8601")
    m.add_argument("--limit", type=int, help="1..1000, Standard 100")
    m.add_argument("--warning-level", choices=WARNING_CHOICES)

    a = sub.add_parser("alerts", help="aktuelle Warnungen")
    a.add_argument("--river")
    a.add_argument("--warning-level", choices=["WARNING", "CRITICAL"])

    sb = sub.add_parser("subscribe", help="Live-Messungen abonnieren")
    sb.add_argument("station_id")
    sb.add_argument("--warning-level", choices=WARNING_CHOICES)
    sb.add_argument("--deadline", type=float, default=None, help="Abo-Deadline in s (Standard: keine)")
    sb.add_argument("--max", type=int, default=0, help="nach N Messungen selbst abbrechen")

    sub.add_parser("shell", help="interaktiver Modus (ein Kanal für alle Befehle)")
    return p


def run_shell(args, target: str) -> int:
    """Interaktiver Modus: alle Unary-Befehle teilen sich EINEN Kanal."""
    parser = build_parser()
    print(f"Verbunden mit {target}. Befehle wie auf der Kommandozeile, z.B. 'stations --active true'. "
          f"'exit' beendet.")
    with grpc.insecure_channel(target) as channel:
        stub = pb_grpc.FloodMonitorServiceStub(channel)
        while True:
            try:
                line = input("flood> ").strip()
            except (EOFError, KeyboardInterrupt):
                print()
                break
            if line in ("exit", "quit"):
                break
            if not line:
                continue
            try:
                sub_args = parser.parse_args(["--host", args.host, "--port", str(args.port),
                                              "--timeout", str(args.timeout), *shlex.split(line)])
            except SystemExit:
                continue  # argparse hat die Fehlermeldung schon ausgegeben
            try:
                if sub_args.cmd == "subscribe":
                    asyncio.run(run_subscribe(sub_args, target))
                elif sub_args.cmd != "shell":
                    run_unary(sub_args, stub)
            except grpc.RpcError as err:
                print_error(err)
    return 0


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    target = f"{args.host}:{args.port}"

    if args.cmd == "subscribe":
        return asyncio.run(run_subscribe(args, target))
    if args.cmd == "shell":
        return run_shell(args, target)

    # Ein Kanal für alle Unary-Aufrufe; "with" schließt ihn sauber beim Beenden.
    with grpc.insecure_channel(target) as channel:
        stub = pb_grpc.FloodMonitorServiceStub(channel)
        try:
            run_unary(args, stub)
        except grpc.RpcError as err:
            print_error(err)
            return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
