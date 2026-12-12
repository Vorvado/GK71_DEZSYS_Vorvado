#!/usr/bin/env python3
"""Demo einer rückwärtskompatiblen Vertragsänderung.

Erzeugt Stubs aus dem ALTEN Vertrag docs/contract/flood_monitor_v1_0.proto
(Station ohne current_warning_level/status) und ruft damit den AKTUELLEN Server auf.
Erwartung: alles funktioniert, der alte Client ignoriert die neuen Felder 9 und 10
(sie bleiben als "unknown fields" erhalten).

    python compat_demo.py [--host localhost] [--port 9090]
"""
import argparse
import sys
import tempfile
from pathlib import Path

import grpc
import grpc_tools
from grpc_tools import protoc

HERE = Path(__file__).resolve().parent
OLD_PROTO_DIR = HERE.parent / "docs" / "contract"


def main() -> int:
    p = argparse.ArgumentParser()
    p.add_argument("--host", default="localhost")
    p.add_argument("--port", type=int, default=9090)
    args = p.parse_args()

    out = Path(tempfile.mkdtemp(prefix="fm_v1_0_"))
    well_known = Path(grpc_tools.__file__).parent / "_proto"
    rc = protoc.main(["protoc", f"-I{OLD_PROTO_DIR}", f"-I{well_known}",
                      f"--python_out={out}", f"--grpc_python_out={out}",
                      str(OLD_PROTO_DIR / "flood_monitor_v1_0.proto")])
    if rc != 0:
        return rc
    sys.path.insert(0, str(out))
    import flood_monitor_v1_0_pb2 as old_pb
    import flood_monitor_v1_0_pb2_grpc as old_grpc

    with grpc.insecure_channel(f"{args.host}:{args.port}") as channel:
        stub = old_grpc.FloodMonitorServiceStub(channel)
        try:
            station = stub.GetStation(old_pb.GetStationRequest(station_id="ST-001"), timeout=5)
        except grpc.RpcError as err:
            print(f"Fehler [{err.code().name}]: {err.details()}")
            return 1
        print("Alter Client (v1.0) hat vom neuen Server erhalten:")
        print(f"  id={station.id} name={station.name} river={station.river} aktiv={station.is_active}")
        print(f"  Felder, die der alte Client kennt: {[f.name for f in station.DESCRIPTOR.fields]}")
        from google.protobuf import unknown_fields
        numbers = sorted({u.field_number for u in unknown_fields.UnknownFieldSet(station)})
        print(f"  Unbekannte Felder vom neuen Server (ignoriert): {numbers}")
        print("  -> Aufruf trotzdem erfolgreich: Änderung ist rückwärtskompatibel.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
