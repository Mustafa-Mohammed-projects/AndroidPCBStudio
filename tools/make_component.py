#!/usr/bin/env python3
"""Builds a .pcbcomp file (see docs/COMPONENT_FORMAT.md) from a short description.

Examples
  # SOIC-8 dual comparator, pins given inline as number:name[:side]
  make_component.py --name "LM393 Comparator" --package SOIC-8 --category IC --prefix U --value LM393 \
      --pins "1:OUT1:right,2:IN1-:left,3:IN1+:left,4:GND:bottom,5:IN2+:left,6:IN2-:left,7:OUT2:right,8:VCC:top" \
      --out lm393.pcbcomp

  # 5-pin through-hole header module with a 3D model and a new category
  make_component.py --name "My Sensor" --package sip:5:2.54 --category "Sensors (mine)" --prefix U \
      --pins "1:VCC,2:GND,3:SDA,4:SCL,5:INT" --body 14x10x3 --model sensor.glb --out my-sensor.pcbcomp

Packages: a library footprint name (SOIC-8, DIP-14, TO-92, TO-220, ...) or sip:<pins>:<pitch> (single row,
through-hole, pin 1 square) or dual:<pins>:<pitch>:<row spacing> (two rows, through-hole).
Pin sides default to left for the first half of the pins and right for the second half.
A model file ends in .glb, .stl, .obj, .step or .stp (STEP: planar and cylindrical faces only) and is embedded in the output. Only the Python standard library is used.
"""
import argparse, base64, json, os, re, sys

CATEGORIES = {"resistor", "capacitor", "inductor", "diode", "transistor", "ic", "module", "connector", "crystal", "relay",
              "transformer", "sensor", "display", "switch", "misc", "power", "source", "opto", "motor"}
SIDES = {"left", "right", "top", "bottom"}


def fail(msg):
    sys.exit("error: " + msg)


def parse_pins(spec, count_hint):
    pins = []
    if os.path.isfile(spec):
        items = [l.strip() for l in open(spec, encoding="utf-8") if l.strip() and not l.startswith("#")]
        items = [re.split(r"[\s:,]+", l) for l in items]
    else:
        items = [p.strip().split(":") for p in spec.split(",") if p.strip()]
    for it in items:
        if len(it) < 2:
            fail("pin needs number:name[:side], got %r" % ":".join(it))
        number, name = it[0], it[1]
        side = it[2].lower() if len(it) > 2 else None
        if side is not None and side not in SIDES:
            fail("side must be one of %s, got %r" % (sorted(SIDES), side))
        pins.append({"number": number, "name": name, **({"side": side} if side else {})})
    numbers = [p["number"] for p in pins]
    if len(set(numbers)) != len(numbers):
        fail("duplicate pin numbers")
    half = (len(pins) + 1) // 2
    for i, p in enumerate(pins):
        p.setdefault("side", "left" if i < half else "right")
    return pins


def footprint(package, body):
    if package is None:
        return None
    parts = package.split(":")
    kind = parts[0].lower()
    if kind == "sip":
        n = int(parts[1]); pitch = float(parts[2]) if len(parts) > 2 else 2.54
        pads = [{"number": str(i + 1), "x": round((i - (n - 1) / 2) * pitch, 3), "y": 0, "size": 1.7, "drill": 1.0,
                 **({"shape": "rect"} if i == 0 else {})} for i in range(n)]
        w, d, h = body or (n * pitch, 3.0, 6.0)
        return {"name": "SIP-%d" % n, "pads": pads, "body": {"w": w, "d": d, "h": h}}
    if kind == "dual":
        n = int(parts[1]); pitch = float(parts[2]); rows = float(parts[3])
        if n % 2:
            fail("dual needs an even pin count")
        half = n // 2
        pads = []
        for i in range(n):
            col = i if i < half else n - 1 - i
            pads.append({"number": str(i + 1), "x": round((col - (half - 1) / 2) * pitch, 3),
                         "y": rows / 2 if i < half else -rows / 2, "size": 1.7, "drill": 1.0,
                         **({"shape": "rect"} if i == 0 else {})})
        w, d, h = body or (half * pitch, rows - 1.2, 4.0)
        return {"name": "DUAL-%d" % n, "pads": pads, "body": {"w": w, "d": d, "h": h}}
    return package  # library preset name, resolved by the app


def model(path, color, shape, up_axis):
    m = {"color": color, "shape": shape}
    if path:
        ext = os.path.splitext(path)[1].lower()
        data = open(path, "rb").read()
        if ext == ".glb":
            m["glbBase64"] = base64.b64encode(data).decode()
        elif ext == ".stl":
            m["stlBase64"] = base64.b64encode(data).decode()
            m["upAxis"] = up_axis
        elif ext == ".obj":
            m["obj"] = data.decode("utf-8", "replace")
            m["upAxis"] = up_axis
        elif ext in (".step", ".stp"):
            # Limited reader: planar and cylindrical faces only (see docs/ADVANCED.md).
            m["stepBase64"] = base64.b64encode(data).decode()
        else:
            fail("model must be .glb, .stl, .obj, .step or .stp")
    return m


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--name", required=True)
    ap.add_argument("--package", help="library footprint name, sip:N:pitch or dual:N:pitch:rows")
    ap.add_argument("--pins", help="number:name[:side],... or a text file with one pin per line")
    ap.add_argument("--category", default="Misc")
    ap.add_argument("--prefix", help="reference prefix, 1-4 letters")
    ap.add_argument("--value")
    ap.add_argument("--datasheet", help="http(s) link")
    ap.add_argument("--spice")
    ap.add_argument("--color", default="#2A2A2A")
    ap.add_argument("--shape", choices=["box", "cylinder"], default="box")
    ap.add_argument("--body", help="WxDxH in mm for sip/dual packages")
    ap.add_argument("--model", help=".glb, .stl, .obj, .step or .stp file to embed")
    ap.add_argument("--up-axis", choices=["y", "z"], default="z", help="vertical axis of an STL/OBJ model (default z)")
    ap.add_argument("--out", required=True)
    a = ap.parse_args()

    if not re.fullmatch(r"#[0-9a-fA-F]{6}", a.color):
        fail("colour must be #RRGGBB")
    body = tuple(float(x) for x in a.body.lower().split("x")) if a.body else None
    if body and len(body) != 3:
        fail("--body must be WxDxH")
    comp = {"name": a.name, "category": a.category}
    if a.value: comp["value"] = a.value
    if a.prefix: comp["refPrefix"] = a.prefix
    if a.datasheet:
        if not re.match(r"https?://", a.datasheet): fail("datasheet must be an http(s) link")
        comp["datasheet"] = a.datasheet
    if a.spice: comp["spice"] = a.spice
    fp = footprint(a.package, body)
    if fp is not None: comp["footprint"] = fp
    if a.pins: comp["symbol"] = {"kind": "box", "pins": parse_pins(a.pins, 0)}
    comp["model3d"] = model(a.model, a.color, a.shape, a.up_axis)
    if isinstance(fp, dict) and a.pins:
        pads = {p["number"] for p in fp["pads"]}; pins = {p["number"] for p in comp["symbol"]["pins"]}
        if not pins <= pads:
            fail("pins %s have no pad in %s" % (sorted(pins - pads), fp["name"]))
    doc = {"format": "pcbstudio-component", "version": 1, "components": [comp]}
    with open(a.out, "w", encoding="utf-8") as f:
        json.dump(doc, f, indent=1, ensure_ascii=False)
    print("wrote", a.out, "(%d bytes)" % os.path.getsize(a.out))


if __name__ == "__main__":
    main()
