"""Generate the local search key map from Unicode 15.1 Unihan_Variants.txt."""
import argparse
import bz2
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / "app/src/main/resources/spotlight/han-variants.txt"


def build_variants(lines):
    variants = {}
    for line in lines:
        if "\tkSimplifiedVariant\t" not in line:
            continue
        source, _, values = line.split("\t")
        targets = values.split()
        if len(targets) != 1:
            continue
        left, right = (int(item[2:], 16) for item in (source, targets[0]))
        # One code unit per side keeps highlights aligned with the original.
        if 0x3400 <= left <= 0x9FFF and 0x3400 <= right <= 0x9FFF and left != right:
            variants[chr(left)] = chr(right)
    for source, target in variants.items():
        visited = {source}
        while target in variants:
            if target in visited:
                raise ValueError(f"cyclic variant for {source}")
            visited.add(target)
            target = variants[target]
        variants[source] = target
    return variants


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("input", type=Path, help="Unihan_Variants.txt or its .bz2 archive")
    path = parser.parse_args().input
    reader = bz2.open if path.suffix == ".bz2" else open
    with reader(path, "rt", encoding="utf-8") as data:
        header = [next(data) for _ in range(10)]
        if not any("Unicode version: 15.1.0" in line for line in header):
            raise ValueError("expected Unicode 15.1.0")
        pairs = build_variants(data)
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with OUTPUT.open("w", encoding="utf-8", newline="\n") as out:
        out.write("# Derived from Unihan 15.1.0 kSimplifiedVariant. Single-target BMP subset.\n")
        out.write("# © 2023 Unicode, Inc. See UNICODE-LICENSE.txt. Each adjacent pair is source, target.\n")
        text = "".join(k + v for k, v in sorted(pairs.items()))
        for i in range(0, len(text), 64):
            out.write(text[i:i + 64] + "\n")
    print(f"{len(pairs)} variants written to {OUTPUT.name}")
