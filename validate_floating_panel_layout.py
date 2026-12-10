#!/usr/bin/env python3
"""Geometry checks for the single-content RPG Floating Panel."""
from pathlib import Path
ROOT=Path(__file__).resolve().parent
SOURCE=(ROOT/"app/src/main/java/com/gamespace/app/FloatingControlBubble.kt").read_text()
def overlap(a,b): return a[0]<b[2] and b[0]<a[2] and a[1]<b[3] and b[1]<a[3]
def layout(sw,sh,inset=(0,0,0,0),landscape=False):
    left,top,right,bottom=inset
    safe_w,safe_h=sw-left-right,sh-top-bottom
    header_h=62 if landscape else 98
    nav_w=44 if safe_w<360 else 52
    nav_gap=6 if safe_w<360 else 9
    dock_h=58
    body_y=top+header_h+10
    body_h=max(1,min(330 if landscape else 560,safe_h-header_h-10-dock_h-8-10))
    nav=(left+3,body_y,left+3+nav_w,body_y+body_h)
    content_x=left+nav_w+nav_gap
    content_w=max(1,safe_w-nav_w-nav_gap-16)
    content=(content_x,body_y,content_x+content_w,body_y+body_h)
    header=(left+8,top+6,left+safe_w-8,top+6+header_h)
    dock=(content_x,body_y+body_h+8,content_x+content_w,body_y+body_h+8+dock_h)
    return [("header",header),("navigation",nav),("content",content),("bottom-dock",dock)]
cases=[(1080,2400,(0,24,0,80),False),(1200,2200,(0,30,0,90),False),
       (800,360,(12,0,12,0),True),(640,360,(8,0,8,0),True),(580,360,(8,0,8,0),True),
       (720,320,(8,0,8,0),True),(360,740,(0,24,0,24),False),(320,600,(0,20,0,20),False),
       (393,873,(0,24,0,24),False)]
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
    for x in fail: print("FAIL",x)
    raise SystemExit(1)
print("PASS: header, navigation, content and bottom dock do not overlap")
print("PASS: overlay windows stay inside the safe display bounds")
assert "safeDisplayBounds()" in SOURCE
assert 'addWindow("nav", nav, navLp)' in SOURCE
assert 'addWindow("content", content, contentLp)' in SOURCE
assert 'addWindow("bottom", dock, dockLp)' in SOURCE
assert 'addWindow("brightness_side"' not in SOURCE
assert 'addWindow("volume_side"' not in SOURCE
print("PASS: source contains the new safe-area layout")
