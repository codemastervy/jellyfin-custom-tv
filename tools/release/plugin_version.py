#!/usr/bin/env python3
"""Plugin version from a release tag.

v0.20.1-homemedia.3 -> 1.2001.3.0. It always goes up: a newer upstream raises the second part, and a
new HomeMedia build of the same upstream raises the third (the HomeMedia number restarts with each upstream).
"""
import re
import sys


def plugin_version(tag: str) -> str:
    m = re.fullmatch(r"v?(\d+)\.(\d+)\.(\d+)-homemedia\.(\d+)", tag.strip())
    if not m:
        raise ValueError(f"not a HomeMedia release tag: {tag!r} (expected like v0.20.1-homemedia.3)")
    major, minor, patch, build = (int(x) for x in m.groups())
    if minor > 99 or patch > 99:
        raise ValueError("upstream minor/patch above 99 is not supported")
    return f"{major + 1}.{minor * 100 + patch}.{build}.0"


if __name__ == "__main__":
    print(plugin_version(sys.argv[1]))
