"""Read route documents the app built with the car's own parser, `turnpilot/nav/route_doc.py`.

Run it with the turnpilot repository's Python, from that repository's root:

    cd ../turnpilot && .venv/bin/python /path/to/commaapp/tools/turnpilot/check_doc.py

Each stdin line is one JSON request: {"doc": <document>} or {"doc": <document>, "pose": {"lat", "lon", "bearing", "speed"}}.
Each stdout line is the parser's answer: {"kind": "route" | "cancel" | "destination" | "reject", ...}.
It changes nothing in that repository.
"""
import json
import sys

from openpilot.turnpilot.nav import route_doc as rd


def describe(result) -> dict:
  if isinstance(result, rd.Reject):
    return {"kind": "reject", "cause": result.cause, "detail": result.detail}
  if isinstance(result, rd.Control):
    return {"kind": result.kind, "id": result.id, "size": result.size, "gz": result.gz}
  return {"kind": "route", "id": result.id, "shape": result.shape, "provider": result.provider, "steps": len(result.steps),
          "turns": [s.turn for s in result.steps], "roads": [s.road for s in result.steps], "meters": round(float(result.meters), 1),
          "points": int(len(result.path)), "size": result.size, "gz": result.gz, "precision": result.precision,
          "answers": result.answers, "parent": result.parent, "seq": result.seq,
          "destination": {"lat": result.destination.lat, "lon": result.destination.lon, "name": result.destination.name}}


def main() -> None:
  for line in sys.stdin:
    if not line.strip():
      continue
    request = json.loads(line)
    pose = request.get("pose")
    pose = rd.Pose(pose["lat"], pose["lon"], pose.get("bearing"), pose.get("speed", 0.)) if pose else None
    print(json.dumps(describe(rd.parse(json.dumps(request["doc"], ensure_ascii=False), pose))), flush=True)


if __name__ == "__main__":
  main()
