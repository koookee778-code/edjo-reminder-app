#!/usr/bin/env python3
"""Find a uiautomator node by its visible text and print the tap point for its center.

Usage: tap_text.py <dump.xml> <text> [index]
Prints "x y" (screen pixels) or nothing when no node matches.
"""
import re
import sys
import xml.etree.ElementTree as ET


def center(bounds: str):
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", bounds or "")
    if not m:
        return None
    x1, y1, x2, y2 = (int(v) for v in m.groups())
    if x2 <= x1 or y2 <= y1:
        return None
    return (x1 + x2) // 2, (y1 + y2) // 2


def main() -> int:
    if len(sys.argv) < 3:
        return 2
    path, needle = sys.argv[1], sys.argv[2]
    want = int(sys.argv[3]) if len(sys.argv) > 3 else 0
    try:
        root = ET.parse(path).getroot()
    except Exception:
        return 1
    hits = []
    for node in root.iter("node"):
        label = (node.get("text") or "") + " " + (node.get("content-desc") or "")
        if needle in label:
            point = center(node.get("bounds", ""))
            if point:
                hits.append(point)
    if len(hits) <= want:
        return 1
    print(f"{hits[want][0]} {hits[want][1]}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
