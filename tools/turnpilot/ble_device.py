"""Run sunnypilot's own Bluetooth engine as a stand-in comma, for the app's interop tests.

Run it with the turnpilot repository's Python, from that repository's root:

    cd ../turnpilot && .venv/bin/python /path/to/commaapp/tools/turnpilot/ble_device.py

It imports sunnypilot's session Engine and its test Harness (an in-memory params store and a throwaway device
key) and changes nothing in that repository. Lines on stdin drive it; lines on stdout report what the engine did.

    open                 open the Connect phone window; prints "code DIGITS"
    write HEX            one frame the phone wrote; prints "notify HEX" per frame the engine sends back
    drop                 the phone disconnected
    trip JSON            push a telemetry trip snapshot to subscribers
    param KEY            prints "param JSON" with the stored value
    grants               prints "grants N"
    forget               the comma forgets every phone

The second argument picks the comma's key type, ES256 or RS256 (a real comma's key is RSA).

A connection that reaches the Allow prompt prints "prompt CHECK" and is allowed at once.
"""
import binascii
import json
import sys

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa

from openpilot.common.params import ParamKeyType
from openpilot.common.test import Mocker
from openpilot.sunnypilot.system.ble import grants
from openpilot.sunnypilot.system.ble import connect_phone as cp
from openpilot.sunnypilot.system.ble import session as s
from openpilot.sunnypilot.system.ble.telemetry import TelemetryHub
from openpilot.sunnypilot.system.ble.tests.test_ble_session import DEVICE, Harness

MTU = int(sys.argv[1]) if len(sys.argv) > 1 else 185
ALG = sys.argv[2] if len(sys.argv) > 2 else "RS256"
STATUS = {"v": 1, "proto": {"min": 0, "max": 1}, "caps": ["v0", "gz", "osrm", "cancel", "bare_destination", "lanes", "keep"],
          "exec_providers": ["valhalla_osrm", "fixture_osm", "sim"], "boot": "bridge", "seq": 1, "ts_ms": 0, "onroad": False,
          "route": {"id": None, "state": "idle"}}
KEYS = {"TurnPilotRoute": ParamKeyType.JSON, "TurnPilotNavStatus": ParamKeyType.JSON, "TurnPilotPhone": ParamKeyType.JSON,
        "NavigationEnabled": ParamKeyType.BOOL, "SunnylinkLocalBluetoothStatus": ParamKeyType.JSON}


def out(*parts: str) -> None:
  print(" ".join(parts), flush=True)


def main() -> None:
  cleanups = []
  h = Harness(Mocker(cleanups.append), values={"TurnPilotNavStatus": STATUS, "SunnylinkLocalBluetoothStatus": {"connected": 1}},
              known=set(KEYS) | {"DongleId", "HardwareSerial"})
  h.params.types.update(KEYS)
  if ALG == "RS256":
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pem = key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.TraditionalOpenSSL,
                            serialization.NoEncryption()).decode()
    Mocker(cleanups.append).patch.object(cp.BaseApi, "get_key_pair", return_value=("RS256", pem, "unused"))
  hub = TelemetryHub(wall=lambda: 1_700_000_000)
  engine = s.Engine(h.params, h.window, wifi=lambda: h.wifi, telemetry=hub, wall=lambda: 1_700_000_000)
  now = 0.0
  allowed = False

  def emit(actions) -> None:
    for kind, data in actions:
      if kind == "notify":
        out("notify", binascii.hexlify(data).decode())
      else:
        engine.on_disconnect(data)
        out("disconnect")

  for line in sys.stdin:
    cmd, _, arg = line.strip().partition(" ")
    now += 0.01
    if cmd == "open":
      h.open_window(now)
      allowed = False
      out("code", h.code().decode())
    elif cmd == "write":
      emit(engine.on_write(DEVICE, binascii.unhexlify(arg), MTU, now))
      prompt = engine.prompt()
      if prompt is not None and not allowed:
        allowed = True
        out("prompt", prompt["check"].replace(" ", ""))
        emit(engine.answer(True, now))
      emit(engine.drain_telemetry(now))
    elif cmd == "drop":
      engine.on_disconnect(DEVICE)
    elif cmd == "trip":
      hub.update_topic("trip", json.loads(arg), force_push=True)
      emit(engine.drain_telemetry(now))
    elif cmd == "param":
      out("param", json.dumps(h.params.get(arg), separators=(",", ":")))
    elif cmd == "grants":
      out("grants", str(len(grants.load(h.params))))
    elif cmd == "forget":
      grants.save(h.params, [])
      out("forgot")
    elif cmd == "quit":
      break
  for stop in cleanups:
    stop()


if __name__ == "__main__":
  main()
