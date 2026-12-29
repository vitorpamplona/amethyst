#!/usr/bin/env python3
"""Writes the web app's list of places from GeoNames (https://www.geonames.org, CC BY 4.0).

    python3 tools/place-names/generate.py webApp/src/wasmJsMain/resources/places.bin

Every populated place of 5,000 people or more, for city names and the place search of a browser, which has
no geocoder (`PlaceIndex` in commons reads it). Gzip of UTF-8 text: sections apart by an empty line, one
value a line. The first is the header, then the regions ("PT", then one tab, then the name), then the
columns of the places, all of one length: name, region (index), latitude and longitude (hundredths of a
degree, each as the difference from the line before), people (two digits kept), kind (1 for a part of a
city), other names (folded, apart by "|").
"""

import gzip
import io
import sys
import unicodedata
import urllib.request
import zipfile

SOURCE = "https://download.geonames.org/export/dump/"
HEADER = "amethyst-places 1"

# Other names (in every language and script) only for these: they are most of the file.
OTHER_NAMES_FROM = 300_000

# Abandoned, destroyed and historical places.
GONE = {"PPLH", "PPLW", "PPLQ", "PPLCH"}

SPECIAL = {"ø": "o", "ł": "l", "đ": "d", "ħ": "h", "ı": "i", "ŧ": "t", "ß": "ss", "æ": "ae", "œ": "oe", "ð": "d", "þ": "th"}


def fold(text):
    """Lower case, Latin letters without their accents. The same as PlaceIndex.fold."""
    out = []
    for c in unicodedata.normalize("NFC", text).lower():
        if "\u0300" <= c <= "\u036f":
            continue
        base = unicodedata.normalize("NFD", c)[0]
        out.append(SPECIAL.get(c) or (base if base.isascii() and base.isalpha() else "'" if c in "’‘ʻʼ`" else c))
    return "".join(out)


def get(name):
    with urllib.request.urlopen(SOURCE + name) as response:
        return response.read()


def main(target):
    with zipfile.ZipFile(io.BytesIO(get("cities5000.zip"))) as archive:
        rows = [line.split("\t") for line in archive.read("cities5000.txt").decode().splitlines()]
    region_names = {}
    for line in get("admin1CodesASCII.txt").decode().splitlines():
        code, name = line.split("\t")[:2]
        region_names[code] = name

    rows = [r for r in rows if r[7] not in GONE and r[8]]
    rows.sort(key=lambda r: (r[8], r[10], float(r[4]), float(r[5])))
    regions = {}
    columns = [[] for _ in range(7)]
    last = (0, 0)
    for r in rows:
        name, country, people = r[1], r[8], int(r[14] or 0)
        region = regions.setdefault((country, region_names.get(f"{country}.{r[10]}", "")), len(regions))
        at = (round(float(r[4]) * 100), round(float(r[5]) * 100))
        known = fold(name)
        others = {fold(r[2])}
        if people >= OTHER_NAMES_FROM:
            # In capitals: airport codes.
            others |= {fold(o) for o in r[3].split(",") if len(o) > 1 and not (o.isascii() and o.isupper())}
        # The search matches beginnings, so a name that only goes on from the known one adds nothing.
        others = sorted(o for o in others if o and not known.startswith(o) and "|" not in o)
        digits = max(0, len(str(people)) - 2)
        values = (name, region, at[0] - last[0], at[1] - last[1], round(people, -digits), int(r[7] == "PPLX"), "|".join(others))
        for column, value in zip(columns, values):
            column.append(str(value))
        last = at

    sections = [[HEADER], [f"{country}\t{name}" for country, name in regions]] + columns[:-1]
    # An empty line parts sections, so a place without other names has a dash.
    sections.append([o or "-" for o in columns[-1]])
    text = "\n\n".join("\n".join(section) for section in sections)
    with open(target, "wb") as file:
        file.write(gzip.compress(text.encode(), 9, mtime=0))
    print(f"{len(rows)} places in {len(regions)} regions")


if __name__ == "__main__":
    main(sys.argv[1])
