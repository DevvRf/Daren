#!/usr/bin/env python3
"""Validate the Android resource-linking fix from the supplied CI log."""
from pathlib import Path
import sys
import xml.etree.ElementTree as ET

root = Path(__file__).parent
layout = root / "app/src/main/res/layout/activity_add_game.xml"
xml_files = list((root / "app/src/main").rglob("*.xml"))
errors = []
for file in xml_files:
    try:
        ET.parse(file)
    except Exception as exc:
        errors.append((file, str(exc)))

text = layout.read_text(encoding="utf-8")
checks = [
    (f"all {len(xml_files)} Android XML files parse", not errors),
    ("unsupported android:autocorrect attribute removed", "android:autocorrect" not in text),
    ("manual package input still uses textNoSuggestions", 'android:inputType="textNoSuggestions"' in text),
]
for label, passed in checks:
    print(("PASS " if passed else "FAIL ") + label)
for file, error in errors:
    print(f"{file}: {error}")
if not all(passed for _, passed in checks):
    sys.exit(1)
print("PASS: resource-level checks; run GitHub Actions for the full Gradle build")
