#!/usr/bin/python3

import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = ET.parse("app/src/main/res/values/settings.xml").getroot()
for e in root.findall("string-array"):
    if e.get("name") == "locale_values":
        locales = [x.text for x in e if x.text]
        break

locales = [
    # e.g. de or es-rAR (not es-AR)
    loc.replace("-", "-r") if "-" in loc and loc[loc.index("-") + 1] != "r" else loc
    for loc in locales
]

res = ", ".join(f'"{loc}"' for loc in locales)
build_file = Path("app/build.gradle.kts")
build_text = build_file.read_text(encoding="utf-8")
build_text, replaced = re.subn(
    r"(?m)^(\s*)localeFilters \+= listOf\(.*\)$",
    lambda match: f"{match.group(1)}localeFilters += listOf({res})",
    build_text,
    count=1,
)
if replaced != 1:
    raise SystemExit("localeFilters line not found in app/build.gradle.kts")
build_file.write_text(build_text, encoding="utf-8")

with open("app/src/main/res/xml/locales_config.xml", "w", encoding="utf-8") as fh:
    fh.write('<?xml version="1.0" encoding="utf-8"?>\n')
    fh.write('<locale-config xmlns:android="http://schemas.android.com/apk/res/android">\n')
    fh.write('    <locale android:name="en-US" />\n')
    for loc in locales:
        if loc != "en":
            # e.g. de or en-AR (not es-rAR)
            loc = loc.replace("-r", "-")
            fh.write(f'    <locale android:name="{loc}" />\n')
    fh.write('</locale-config>\n')
