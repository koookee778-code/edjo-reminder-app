#!/usr/bin/env python3
"""Print "x y" centre of the first/last UI node whose text contains a string.

Usage: tap_point.py <uiautomator-dump.xml> <text-substring> [first|last]
"""
import re
import sys


def main() -> int:
    if len(sys.argv) < 3:
        return 2
    path, needle = sys.argv[1], sys.argv[2]
    which = sys.argv[3] if len(sys.argv) > 3 else "first"
    try:
        with open(path, encoding="utf-8", errors="replace") as fh:
            xml = fh.read()
    except OSError:
        return 1
    hits = []
    pattern = r'text="([^"]*)"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'
    for m in re.finditer(pattern, xml):
        if needle in m.group(1):
            x = (int(m.group(2)) + int(m.group(4))) // 2
            y = (int(m.group(3)) + int(m.group(5))) // 2
            hits.append((int(m.group(3)), x, y))
    if not hits:
        return 1
    hits.sort()
    _, x, y = hits[-1] if which == "last" else hits[0]
    print(f"{x} {y}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
