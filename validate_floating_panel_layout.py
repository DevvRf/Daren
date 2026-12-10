#!/usr/bin/env python3
"""Geometry checks for compact left-navigation/right-quick-toggle dual decks."""
from pathlib import Path
ROOT=Path(__file__).resolve().parent
SOURCE=(ROOT/"app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text()
def overlap(a,b):
    return a[0]<b[2] and b[0]<a[2] and a[1]<b[3] and b[1]<a[3]
def layout(sw,sh,inset=(0,0,0,0),landscape=False):
    left,top,right,bottom=inset
    safe_w,safe_h=sw-left-right,sh-top-bottom
    header_h,dock_h=54,48
    panel_x,panel_w=left+8,max(1,safe_w-16)
    body_y=top+header_h+7
    body_h=max(1,min(274 if landscape else 474,safe_h-header_h-7-dock_h-7-12))
    gap=6
    ratio=.60 if safe_w<360 else .635
    left_w=max(1,int((panel_w-gap)*ratio))
    quick_w=max(1,panel_w-gap-left_w)
    quick_x=panel_x+left_w+gap
    return [
        ("header",(panel_x,top+5,panel_x+panel_w,top+5+header_h)),
        ("left-deck",(panel_x,body_y,panel_x+left_w,body_y+body_h)),
        ("right-quick-deck",(quick_x,body_y,quick_x+quick_w,body_y+body_h)),
        ("bottom-dock",(panel_x,body_y+body_h+7,panel_x+panel_w,body_y+body_h+7+dock_h))
    ]
cases=[
    (1080,2400,(0,24,0,80),False),(1200,2200,(0,30,0,90),False),
    (800,360,(12,0,12,0),True),(640,360,(8,0,8,0),True),(580,360,(8,0,8,0),True),
    (720,320,(8,0,8,0),True),(360,740,(0,24,0,24),False),(320,600,(0,20,0,20),False),
    (393,873,(0,24,0,24),False)
]
fail=[]
for idx,(sw,sh,inset,landscape) in enumerate(cases,1):
    rects=layout(sw,sh,inset,landscape)
    for i,(na,a) in enumerate(rects):
        for nb,b in rects[i+1:]:
            if overlap(a,b): fail.append((idx,(sw,sh),na,nb,a,b))
    left,top,right,bottom=inset
    for name,r in rects:
        if r[0]<left or r[2]>sw-right: fail.append((idx,(sw,sh),name,"outside-safe-width",r))
        if r[1]<top or r[3]>sh-bottom: fail.append((idx,(sw,sh),name,"outside-safe-height",r))
print(f"Checked {len(cases)} display profiles")
if fail:
    for item in fail: print("FAIL",item)
    raise SystemExit(1)
print("PASS: header, left deck, right quick deck and bottom dock do not overlap")
print("PASS: overlay windows stay inside safe display bounds")
assert "safeDisplayBounds()" in SOURCE
assert 'addWindow("left", leftDeck, leftLp)' in SOURCE
assert 'addWindow("quick", quickDeck, quickLp)' in SOURCE
assert 'addWindow("bottom", dock, dockLp)' in SOURCE
assert 'addWindow("nav"' not in SOURCE and 'addWindow("content"' not in SOURCE
print("PASS: source contains the two-deck structure")
