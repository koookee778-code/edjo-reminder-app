#!/usr/bin/env python3
"""Locate a tap point for a labelled control in a uiautomator dump.

Usage:
  tap_text.py <dump.xml> <text>            tap the node whose text/desc contains <text>
  tap_text.py <dump.xml> <text> above      tap the nearest clickable node just above that label

The second form is for Compose screens where a label sits under its icon button and
the button itself carries no text or content description.

Prints "x y" in screen pixels, or nothing when no matching node is found.
"""
import re
import sys
import xml.etree.ElementTree as ET

BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def box(bounds: str):
    m = BOUNDS.match(bounds or "")
    if not m:
        return None
    x1, y1, x2, y2 = (int(v) for v in m.groups())
    if x2 <= x1 or y2 <= y1:
        return None
    return x1, y1, x2, y2


def center(b):
    return (b[0] + b[2]) // 2, (b[1] + b[3]) // 2


def main() -> int:
    if len(sys.argv) < 3:
        return 2
    path, needle = sys.argv[1], sys.argv[2]
    mode = sys.argv[3] if len(sys.argv) > 3 else "self"
    try:
        root = ET.parse(path).getroot()
    except Exception:
        return 1

    labels = []
    clickables = []
    for node in root.iter("node"):
        b = box(node.get("bounds", ""))
        if not b:
            continue
        label = (node.get("text") or "") + " " + (node.get("content-desc") or "")
        if needle in label:
            labels.append(b)
        if node.get("clickable") == "true":
            clickables.append(b)

    if not labels:
        return 1

    if mode == "above":
        target = labels[0]
        cx = (target[0] + target[2]) // 2
        best = None
        for b in clickables:
            if b[3] > target[1]:
                continue
            if not (b[0] <= cx <= b[2]):
                continue
            if best is None or b[3] > best[3]:
                best = b
        if best is not None:
            x, y = center(best)
            print(f"{x} {y}")
            return 0
        # Compose icon buttons are often not exposed as clickable nodes in the
        # accessibility tree, so fall back to the button that sits just above
        # the label: 68dp button plus its 4dp gap, on a 440dpi screen.
        print(f"{cx} {max(target[1] - 105, 0)}")
        return 0

    x, y = center(labels[0])
    print(f"{x} {y}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
