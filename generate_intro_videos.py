#!/usr/bin/env python3
"""Render the Game Suite spaceship and singularity intros as Android-safe MP4."""
import math, random, shutil, subprocess, tempfile
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT=Path(__file__).resolve().parent
OUT=ROOT/"app/src/main/res/raw"
W,H,FPS=480,270,10

def bg(top,bottom):
    im=Image.new("RGB",(W,H)); p=im.load()
    for y in range(H):
        t=y/(H-1); c=tuple(int(top[k]*(1-t)+bottom[k]*t) for k in range(3))
        for x in range(W): p[x,y]=c
    return im

def halo(im,x,y,r,col,a=100):
    layer=Image.new("RGBA",im.size)
    ImageDraw.Draw(layer).ellipse((x-r,y-r,x+r,y+r),fill=(*col,a))
    layer=layer.filter(ImageFilter.GaussianBlur(max(4,int(r*.42))))
    im.paste(Image.alpha_composite(im.convert("RGBA"),layer).convert("RGB"))

def poly(d,p,fill,edge):
    d.polygon(p,fill=fill); d.line(p+[p[0]],fill=edge,width=2,joint="curve")

def corridor(t,red=False):
    a=(220,43,59) if red else (42,177,222)
    im=bg((4,10,22),(2,5,12)); halo(im,240,118,110,a,85); d=ImageDraw.Draw(im)
    poly(d,[(0,0),(480,0),(315,88),(165,88)],(14,26,42),(51,75,95))
    poly(d,[(0,0),(165,88),(165,190),(0,270)],(17,31,46),(48,72,91))
    poly(d,[(480,0),(315,88),(315,190),(480,270)],(12,23,38),(44,67,85))
    poly(d,[(0,270),(165,190),(315,190),(480,270)],(5,12,22),(42,64,81))
    sc=1+.06*t/2; hw,hh=67*sc,76*sc
    d.rounded_rectangle((240-hw,137-hh,240+hw,137+hh),radius=8,fill=(4,13,25),outline=a,width=3)
    d.rounded_rectangle((240-hw+10,137-hh+10,240+hw-10,137+hh-10),radius=4,fill=(9,23,37),outline=(76,105,124))
    d.line((240,137-hh+10,240,137+hh-10),fill=(90,115,134),width=2)
    for bx in (25,387):
        for k in range(3):
            y=37+k*59
            d.rounded_rectangle((bx,y,bx+68,y+21),radius=3,fill=(6,17,30),outline=(50,73,90))
            d.line((bx+8,y+11,bx+44,y+11),fill=a,width=2)
            d.ellipse((bx+54,y+7,bx+59,y+12),fill=(153,222,238))
    for x in range(8,480,35): d.line((240+(x-240)*.08,190,x,270),fill=(30,55,76),width=2)
    for k in range(8):
        y=203+k*8; span=10+k*17; d.line((240-span,y,240+span,y),fill=(19,42,59),width=1)
    d.line((48,227,155,198),fill=a,width=3); d.line((432,227,325,198),fill=a,width=3)
    return im

def bridge(t):
    im=bg((3,9,21),(2,7,17)); halo(im,240,102,138,(25,120,170),95); d=ImageDraw.Draw(im)
    poly(d,[(88,18),(392,18),(430,158),(50,158)],(4,12,25),(66,98,121))
    poly(d,[(102,28),(378,28),(411,147),(69,147)],(5,18,38),(31,80,107))
    rng=random.Random(21)
    for _ in range(125):
        x=rng.randint(75,405); y=rng.randint(32,146); r=rng.choice((1,1,2))
        d.ellipse((x-r,y-r,x+r,y+r),fill=rng.choice(((155,199,220),(73,137,171),(210,229,238))))
    dx=8*math.sin(t*.7); halo(im,280+dx,92,58,(43,140,195),120); d=ImageDraw.Draw(im)
    d.ellipse((242+dx,55,322+dx,135),fill=(20,54,84),outline=(98,170,202),width=2)
    d.arc((235+dx,50,330+dx,143),195,350,fill=(165,222,239),width=2)
    poly(d,[(0,0),(68,0),(100,166),(0,225)],(13,25,40),(42,66,84))
    poly(d,[(480,0),(412,0),(380,166),(480,225)],(11,21,37),(42,66,84))
    poly(d,[(0,270),(85,180),(395,180),(480,270)],(5,12,22),(44,70,87))
    for x in (35,314):
        d.rounded_rectangle((x,164,x+131,228),radius=8,fill=(8,20,32),outline=(48,88,111),width=2)
        for row in range(3):
            y=177+row*14; d.rounded_rectangle((x+12,y,x+117,y+8),radius=2,fill=(7,32,48))
            d.line((x+18,y+4,x+52+row*10,y+4),fill=(55,178,215),width=2)
    d.rounded_rectangle((178,184,302,249),radius=9,fill=(7,17,29),outline=(66,103,124),width=2)
    for i in range(5): d.line((188+i*21,197,188+i*21,234),fill=(36,64,82),width=1)
    d.line((188,222,286,200),fill=(69,182,216),width=2)
    return im

def reactor(t,red=False,deploy=False):
    col=(220,45,60) if red else (47,184,222)
    im=bg((3,7,16),(1,3,9)); halo(im,240,125,122,col,105); d=ImageDraw.Draw(im)
    poly(d,[(0,0),(114,0),(153,92),(125,206),(0,270)],(13,21,34),(50,69,86))
    poly(d,[(480,0),(366,0),(327,92),(355,206),(480,270)],(10,18,31),(47,65,83))
    poly(d,[(0,270),(125,206),(355,206),(480,270)],(4,10,20),(40,60,76))
    for x in (28,71,109,371,409,452): d.line((x,18,240+(x-240)*.68,202),fill=(38,57,76),width=3)
    for bx in (21,384):
        d.rounded_rectangle((bx,77,bx+75,189),radius=5,fill=(5,13,24),outline=(57,79,95),width=2)
        for i in range(5): d.line((bx+10,91+i*18,bx+65,91+i*18),fill=col,width=2 if i%2==0 else 1)
    d.rounded_rectangle((174,36,306,224),radius=22,fill=(7,16,27),outline=(84,108,127),width=4)
    d.rounded_rectangle((184,46,296,214),radius=18,fill=(2,8,16),outline=col,width=2)
    d.ellipse((194,68,286,164),fill=(4,10,19),outline=(96,120,136),width=3)
    cx,cy=240,116; r=27+3*math.sin(t*2.4)
    for k in range(3):
        rr=r+13+k*13
        d.arc((cx-rr*1.35,cy-rr*.55,cx+rr*1.35,cy+rr*.55),int(t*120+k*70)%360,int(t*120+k*70+210)%360,fill=col,width=2)
    if deploy:
        p=t/4.2; q=13+p*71
        d.ellipse((cx-q*1.5,cy-q*.7,cx+q*1.5,cy+q*.7),fill=(0,0,0,int(60+p*175)))
        d.ellipse((cx-q*.44,cy-q*.44,cx+q*.44,cy+q*.44),fill=(0,0,0),outline=(236,244,251),width=2)
        for k in range(26):
            ang=p*math.tau*1.6+k*math.tau/26; r0,r1=q*.9,q*(1.2+(k%3)*.12)
            d.line((cx+math.cos(ang)*r0,cy+math.sin(ang)*r0*.52,cx+math.cos(ang)*r1,cy+math.sin(ang)*r1*.52),fill=(255,76,90),width=2)
    else:
        d.ellipse((cx-r,cy-r,cx+r,cy+r),fill=(6,12,23),outline=(239,245,249),width=2)
        d.ellipse((cx-r*.62,cy-r*.62,cx+r*.62,cy+r*.62),fill=col)
        d.ellipse((cx-r*.24,cy-r*.24,cx+r*.24,cy+r*.24),fill=(239,249,255))
    for k in range(18):
        ang=t*1.8+k*math.tau/18; rr=58+7*math.sin(k*2+t); x,y=cx+math.cos(ang)*rr,cy+math.sin(ang)*rr*.56
        d.ellipse((x-1.5,y-1.5,x+1.5,y+1.5),fill=(220,240,248))
    for x in range(28,460,36): d.line((240+(x-240)*.16,215,x,270),fill=(34,50,68),width=2)
    d.line((160,248,320,248),fill=col,width=2)
    return im

def frames(kind,duration):
    for i in range(round(duration*FPS)):
        t=i/FPS
        if kind=="splash":
            if t<2.15: f=corridor(t)
            elif t<4.25: f=bridge(t-2.15)
            else: f=reactor(t-4.25)
            if 1.92<=t<=2.18: f=Image.blend(corridor(t),bridge(t-2.15),(t-1.92)/.26)
            if 4.02<=t<=4.28: f=Image.blend(bridge(t-2.15),reactor(t-4.25),(t-4.02)/.26)
        else: f=reactor(t,red=True,deploy=True)
        yield f

def encode(filename,kind,duration):
    with tempfile.TemporaryDirectory(prefix="gamesuite-video-") as td:
        folder=Path(td)
        for i,frame in enumerate(frames(kind,duration)): frame.save(folder/f"{i:05d}.png",optimize=True)
        target=OUT/filename
        subprocess.run(["ffmpeg","-y","-hide_banner","-loglevel","error","-framerate",str(FPS),"-i",str(folder/"%05d.png"),"-c:v","libx264","-preset","veryfast","-tune","stillimage","-profile:v","baseline","-level","3.0","-pix_fmt","yuv420p","-crf","24","-movflags","+faststart",str(target)],check=True)
        print(f"{target.relative_to(ROOT)}: {target.stat().st_size:,} bytes")

def main():
    if not shutil.which("ffmpeg"): raise SystemExit("ffmpeg is required")
    OUT.mkdir(parents=True,exist_ok=True)
    encode("gamesuite_splash_ship.mp4","splash",6.3)
    encode("gamesuite_game_deploy.mp4","deploy",4.2)

if __name__=="__main__": main()
