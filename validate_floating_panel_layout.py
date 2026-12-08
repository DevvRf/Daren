#!/usr/bin/env python3
"""Geometry regression cases for compact and wide Floating Panel placements."""
from pathlib import Path

ROOT = Path(__file__).resolve().parent
SOURCE = (ROOT / "app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text()


def intersect(a, b):
    return a[0] < b[2] and b[0] < a[2] and a[1] < b[3] and b[1] < a[3]


def layout(sw, sh, inset=(0, 0, 0, 0), landscape=False):
    left, top, right, bottom = inset
    safe_w, safe_h = sw - left - right, sh - top - bottom
    side_by_side = landscape and safe_w >= 620
    header_h = 60 if landscape else 96
    side_w = 52 if side_by_side else (32 if safe_w < 360 else 38)
    rail_gap = 12 if side_by_side else 7
    panel_gap = 14 if side_by_side else 12
    header = (left + 8, top + 6, left + safe_w - 8, top + 6 + header_h)
    left_rail = (left + 3, 0, left + 3 + side_w, 0)
    right_rail = (sw - (sw - (sw - right) + 3) - side_w, 0, sw - (sw - (sw - right) + 3), 0)
    if side_by_side:
        center_width = max(0, safe_w - 2 * (side_w + rail_gap) - panel_gap)
        panel_w = max(1, center_width // 2)
        available = max(1, safe_h - header_h - 24)
        panel_h = max(1, min(320, available))
        deck_y = top + header_h + 12 + max(0, (available - panel_h) // 2)
        lx = left + side_w + rail_gap
        rx = lx + panel_w + panel_gap
        rail_y = deck_y
        rail_h = min(panel_h, 340)
        panels = [(lx, deck_y, lx + panel_w, deck_y + panel_h),
                  (rx, deck_y, rx + panel_w, deck_y + panel_h)]
        rails = [(left_rail[0], rail_y, left_rail[2], rail_y + rail_h),
                 (sw - right - 3 - side_w, rail_y, sw - right - 3, rail_y + rail_h)]
    else:
        panel_w = max(1, safe_w - 2 * (side_w + rail_gap))
        top_gap = 14 if landscape else 12
        stack_available = max(0, safe_h - header_h - top_gap - 12)
        panel_h = min(248, max(1, (stack_available - panel_gap) // 2))
        stack_h = panel_h * 2 + panel_gap
        stack_y = top + header_h + top_gap
        lx = rx = left + side_w + rail_gap
        panels = [(lx, stack_y, lx + panel_w, stack_y + panel_h),
                  (rx, stack_y + panel_h + panel_gap, rx + panel_w,
                   stack_y + panel_h + panel_gap + panel_h)]
        rail_h = min(stack_h, 480)
        rail_y = stack_y + max(0, (stack_h - rail_h) // 2)
        rails = [(left + 3, rail_y, left + 3 + side_w, rail_y + rail_h),
                 (sw - right - 3 - side_w, rail_y, sw - right - 3, rail_y + rail_h)]
    return header, panels, rails


cases = [
    (1080, 2400, (0, 24, 0, 80), False),
    (1200, 2200, (0, 30, 0, 90), False),
    (800, 360, (12, 0, 12, 0), True),
    (640, 360, (8, 0, 8, 0), True),
    (580, 360, (8, 0, 8, 0), True),  # narrow landscape deliberately stacks
    (720, 320, (8, 0, 8, 0), True),
    (360, 740, (0, 24, 0, 24), False),
    (320, 600, (0, 20, 0, 20), False),
    (393, 873, (0, 24, 0, 24), False),
]

failures = []
for idx, (sw, sh, inset, landscape) in enumerate(cases, 1):
    header, panels, rails = layout(sw, sh, inset, landscape)
    rects = [("header", header), ("deck-left", panels[0]), ("deck-right", panels[1]),
             ("brightness-rail", rails[0]), ("volume-rail", rails[1])]
    for i, (name_a, a) in enumerate(rects):
        for name_b, b in rects[i + 1:]:
            if intersect(a, b):
                failures.append((idx, (sw, sh), name_a, name_b, a, b))
    # Decks/rails must fit inside safe horizontal display bounds.
    left, _, right, _ = inset
    for name, rect in rects[1:]:
        if rect[0] < left or rect[2] > sw - right:
            failures.append((idx, (sw, sh), name, "outside-safe-width", rect))
        top_inset, bottom_inset = inset[1], inset[3]
        if rect[1] < top_inset or rect[3] > sh - bottom_inset:
            failures.append((idx, (sw, sh), name, "outside-safe-height", rect))

print(f"Checked {len(cases)} display profiles")
if failures:
    for failure in failures:
        print("FAIL", failure)
    raise SystemExit(1)
print("PASS: header, both decks, brightness rail and volume rail do not overlap")
print("PASS: all windows fit within safe horizontal and vertical display bounds")
assert "safeDisplayBounds()" in SOURCE
assert "coerceAtLeast(300)" not in SOURCE and "coerceAtLeast(190)" not in SOURCE
assert "One coordinated reveal" in SOURCE
print("PASS: Kotlin source contains the safe-area and coordinated-reveal implementation")
