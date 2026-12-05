#!/usr/bin/env python3
"""Print a tap point inside Edjo's floating card from a `dumpsys window windows` dump.

The card's two pills sit in the last row of the card, so their centre is a fixed
distance above the window's bottom edge. `which` is only documentation; both rows
share the same geometry.

Usage: overlay_tap.py <dumpsys.txt> [approve|confirm]
"""
import re
import sys


def main() -> int:
    if len(sys.argv) < 2:
        return 2
    try:
        with open(sys.argv[1], encoding="utf-8", errors="replace") as fh:
            dump = fh.read()
    except OSError:
        return 1

    # The overlay window block: package=com.edjo.reminder appop=SYSTEM_ALERT_WINDOW
    start = -1
    for m in re.finditer(r"package=com\.edjo\.reminder appop=SYSTEM_ALERT_WINDOW", dump):
        start = m.start()
        break
    if start < 0:
        return 1
    end = dump.find("Window #", start + 10)
    block = dump[start:end if end > 0 else len(dump)]

    frame = re.search(r"frame=\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]", block)
    if not frame:
        return 1
    left, top, right, bottom = (int(v) for v in frame.groups())
    width = right - left
    height = bottom - top
    if width <= 0 or height <= 0:
        return 1

    x = left + int(width * 0.73)
    # The pill row is always the card's last row: its centre sits a fixed
    # distance above the window's bottom edge (card padding + half a pill),
    # measured at ~90px on a 440dpi 1080x2340 screen.
    y = bottom - 90
    print(f"{x} {y}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
