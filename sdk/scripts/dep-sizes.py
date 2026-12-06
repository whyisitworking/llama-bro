#!/usr/bin/env python3
"""Each SDK module's release AAR, measured, and the README's size markers held to it.

usage:
  dep-sizes.py measure SDK_DIR            one line per module with a release AAR: download and installed size
  dep-sizes.py check README SDK_DIR       every <!-- size:MODULE -->N<!-- /size --> against that module's AAR

Download size is the AAR file's size; installed size is the sum of the uncompressed sizes of its entries. 1 MB is
1,000,000 bytes, printed with one decimal from 1 MB up and two below. A marker passes when it is within 5% of the
measured download size. The AARs come from `check.sh --only aar`; build output is not committed.
"""
import argparse
import re
import sys
import zipfile
from pathlib import Path

# the README's row order
MODULES = ["llamabro", "llamabro-hexagon", "llamabro-opencl", "llamabro-hub", "llamabro-hub-work", "llamabro-typed",
           "llamabro-rag", "llamabro-server"]
TOLERANCE = 0.05
MARKER = re.compile(r"<!--\s*size:([\w-]+)\s*-->(.*?)<!--\s*/size\s*-->", re.S)
NUMBER = re.compile(r"\d+(?:\.\d+)?")


def aar_path(sdk, module):
    return Path(sdk) / module / "build" / "outputs" / "aar" / f"{module}-release.aar"


def megabytes(size):
    return size / 1_000_000


def show(size):
    mb = megabytes(size)
    return f"{mb:.1f}" if mb >= 1 else f"{mb:.2f}"


def sizes(path):
    """(download, installed) in bytes."""
    with zipfile.ZipFile(path) as z:
        return path.stat().st_size, sum(info.file_size for info in z.infolist())


def measure(sdk):
    for module in MODULES:
        path = aar_path(sdk, module)
        if not path.exists():
            print(f"dep-sizes: {module} has no release AAR at {path.as_posix()}", file=sys.stderr)
            continue
        download, installed = sizes(path)
        print(f"{module} {show(download)} MB download, {show(installed)} MB installed")


def check(readme, sdk):
    text = Path(readme).read_text()
    markers = list(MARKER.finditer(text))
    problems = []
    if len(markers) != len(re.findall(r"<!--\s*size:", text)):
        problems.append("a size: marker is malformed or has no <!-- /size -->")
    for m in markers:
        module, said = m.group(1), m.group(2).strip()
        path = aar_path(sdk, module)
        if not NUMBER.fullmatch(said):
            problems.append(f"{module} says {said!r}, which is not a number of MB")
        elif not path.exists():
            problems.append(f"{module} has no release AAR at {path.as_posix()}")
        else:
            download = path.stat().st_size
            if abs(float(said) - megabytes(download)) > TOLERANCE * megabytes(download):
                problems.append(f"{module} says {said}, its AAR is {show(download)} MB")
    for problem in problems:
        print(f"dep-sizes: {problem}", file=sys.stderr)
    if problems:
        sys.exit(1)
    print(f"dep-sizes: {len(markers)} sizes match")


def main():
    parser = argparse.ArgumentParser(prog="dep-sizes.py", description=__doc__,
                                     formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("measure", help="download and installed size per module").add_argument("sdk")
    c = commands.add_parser("check", help="the README's size markers against the AARs")
    c.add_argument("readme")
    c.add_argument("sdk")
    args = parser.parse_args()
    if args.command == "measure":
        measure(args.sdk)
    else:
        check(args.readme, args.sdk)


if __name__ == "__main__":
    main()
