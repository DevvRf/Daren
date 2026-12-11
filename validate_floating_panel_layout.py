#!/usr/bin/env python3
"""Geometry checks for the full-height three-column HUD B Floating Panel."""
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SOURCE = (ROOT / "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text()

def overlap(a, b):
    return a[0] < b[2] and b[0] < a[2] and a[1] < b[3] and b[1] < a[3]

def layout(sw, sh, inset=(0, 0, 0, 0)):
    left, top, right, bottom = inset
    safe_w, safe_h = sw - left - right, sh - top - bottom
    dock_h = 48
    panel_x, panel_w = left + 8, max(1, safe_w - 16)
    body_y = top + 5
    body_h = max(1, safe_h - 5 - 7 - dock_h - 6)
    gap = 7
    usable = max(1, panel_w - gap * 2)
    left_w = max(1, int(usable * .255))
    middle_w = max(1, int(usable * .455))
    quick_w = max(1, panel_w - gap * 2 - left_w - middle_w)
    middle_x = panel_x + left_w + gap
    quick_x = middle_x + middle_w + gap
    dock_y = body_y + body_h + 7
    return [
        ("core-engine", (panel_x, body_y, panel_x + left_w, body_y + body_h)),
        ("crosshair-system", (middle_x, body_y, middle_x + middle_w, body_y + body_h)),
        ("quick-toggle", (quick_x, body_y, quick_x + quick_w, body_y + body_h)),
        ("bottom-tabs", (panel_x, dock_y, panel_x + panel_w, dock_y + dock_h)),
    ]

cases = [
    (2400, 1080, (0, 0, 0, 0)), (1920, 1080, (0, 0, 0, 0)),
    (1600, 720, (0, 0, 0, 0)), (1280, 720, (8, 0, 8, 0)),
    (800, 360, (12, 0, 12, 0)), (720, 320, (8, 0, 8, 0)),
    (640, 360, (8, 0, 8, 0)), (580, 360, (8, 0, 8, 0)),
    (1080, 2400, (0, 24, 0, 80)), (393, 873, (0, 24, 0, 24)),
]
fail = []
for idx, (sw, sh, inset) in enumerate(cases, 1):
    rects = layout(sw, sh, inset)
    for i, (na, a) in enumerate(rects):
        for nb, b in rects[i + 1:]:
            if overlap(a, b):
                fail.append((idx, (sw, sh), na, nb, a, b))
    left, top, right, bottom = inset
    for name, r in rects:
        if r[0] < left or r[2] > sw - right:
            fail.append((idx, (sw, sh), name, "outside-safe-width", r))
        if r[1] < top or r[3] > sh - bottom:
            fail.append((idx, (sw, sh), name, "outside-safe-height", r))

print(f"Checked {len(cases)} display profiles")
if fail:
    for item in fail:
        print("FAIL", item)
    raise SystemExit(1)
print("PASS: Core Engine, Crosshair System, Quick Toggle and bottom dock do not overlap")
print("PASS: all panel windows stay inside safe display bounds")

assert "safeDisplayBounds()" in SOURCE
for window in [
    'addWindow("left", leftDeck, leftLp)',
    'addWindow("middle", middleDeck, middleLp)',
    'addWindow("quick", quickDeck, quickLp)',
    'addWindow("bottom", dock, dockLp)',
]:
    assert window in SOURCE, f"missing window wiring: {window}"
assert 'val bodyH = (height - 5 - 7 - dockH - 6).coerceAtLeast(1)' in SOURCE
assert 'val leftW = ((panelW - deckGap * 2) * 0.255f)' in SOURCE
assert 'val middleW = ((panelW - deckGap * 2) * 0.455f)' in SOURCE
assert 'addWindow("header"' not in SOURCE
assert 'Triple("controller", "MODE", "mode")' not in SOURCE
print("PASS: source geometry matches the full-height Core Engine three-column layout")
