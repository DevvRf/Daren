#!/usr/bin/env python3
"""Render the Game Suite spaceship and singularity intros as Android-safe MP4."""
import math, random, shutil, subprocess, tempfile, wave, struct
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT=Path(__file__).resolve().parent
OUT=ROOT/"app/src/main/res/raw"
W,H,FPS=480,270,20
OUTPUT_W,OUTPUT_H=960,540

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

def settings_scene(t):
    im=bg((2,6,15),(3,7,17)); halo(im,240,122,138,(224,42,79),95); d=ImageDraw.Draw(im)
    p=max(0.0,min(1.0,t/2.35)); ease=p*p*(3-2*p); shift=int(44*(1-ease)); col=(238,54,91)
    for side in (0,1):
        x0=(24-shift) if side==0 else (322+shift); x1=x0+132
        d.rounded_rectangle((x0,55,x1,213),radius=10,fill=(8,16,29),outline=(76,93,115),width=2)
        d.line((x0+12,75,x1-12,75),fill=col,width=2)
        for k in range(5):
            y=91+k*21
            d.rounded_rectangle((x0+12,y,x1-12,y+10),radius=3,fill=(16,31,47),outline=(42,61,82))
            d.line((x0+18,y+5,x0+42+((k*17)%43),y+5),fill=(92,142,169),width=2)
    cx,cy=240,132; r=24+9*math.sin(t*2.1)
    for k in range(3):
        rr=r+20+k*13
        d.arc((cx-rr*1.45,cy-rr*.75,cx+rr*1.45,cy+rr*.75),int(t*100+k*70)%360,int(t*100+k*70+225)%360,fill=col,width=2)
    pts=[]
    for k in range(6):
        a=-math.pi/2+k*math.pi/3; pts.append((cx+math.cos(a)*68,cy+math.sin(a)*68))
    d.line(pts+[pts[0]],fill=(203,225,240),width=3)
    d.ellipse((cx-r,cy-r,cx+r,cy+r),fill=(7,13,24),outline=(241,246,252),width=2)
    d.ellipse((cx-r*.48,cy-r*.48,cx+r*.48,cy+r*.48),fill=col)
    for k in range(24):
        a=t*1.5+k*math.tau/24; rr=90+8*math.sin(k+t); x,y=cx+math.cos(a)*rr,cy+math.sin(a)*rr*.48
        d.ellipse((x-1.2,y-1.2,x+1.2,y+1.2),fill=(176,215,235))
    d.line((0,245,480,245),fill=(40,60,81),width=2)
    d.line((0,245,240+int(220*ease),245),fill=col,width=3)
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
        elif kind=="settings": f=settings_scene(t)
        else: f=reactor(t,red=True,deploy=True)
        # Smooth cinematic fade-out on every intro/deployment clip.
        fade=max(0.0,min(1.0,(t-(duration-0.30))/0.30))
        if fade > 0:
            f=Image.blend(f,Image.new("RGB",(W,H),(0,0,0)),fade)
        yield f

def encode(filename,kind,duration):
    with tempfile.TemporaryDirectory(prefix="gamesuite-video-") as td:
        folder=Path(td)
        for i,frame in enumerate(frames(kind,duration)):
            frame.resize((OUTPUT_W,OUTPUT_H),Image.Resampling.LANCZOS).save(folder/f"{i:05d}.png",optimize=True)
        target=OUT/filename
        subprocess.run(["ffmpeg","-y","-hide_banner","-loglevel","error","-framerate",str(FPS),"-i",str(folder/"%05d.png"),"-c:v","libx264","-preset","veryfast","-tune","stillimage","-profile:v","baseline","-level","3.1","-pix_fmt","yuv420p","-crf","24","-movflags","+faststart",str(target)],check=True)
        print(f"{target.relative_to(ROOT)}: {target.stat().st_size:,} bytes")

def write_audio(path,duration,notes,base_gain=0.24):
    rate=22050; frames=int(rate*duration)
    with wave.open(str(OUT/path),"wb") as wav:
        wav.setnchannels(2); wav.setsampwidth(2); wav.setframerate(rate)
        chunk=bytearray()
        for i in range(frames):
            t=i/rate
            fade_in_duration=min(0.32,max(0.025,duration*0.12))
            fade_out_duration=min(0.62,max(0.06,duration*0.35))
            a=min(1.0,t/fade_in_duration); a=a*a*(3-2*a)
            z=min(1.0,(duration-t)/fade_out_duration); z=z*z*(3-2*z)
            pad=0.0
            for start,end,freq,gain in notes:
                if start<=t<end:
                    local=t-start; attack=min(1.0,local/0.22); release=min(1.0,(end-t)/0.38)
                    e=attack*attack*(3-2*attack)*release
                    pad+=gain*e*(math.sin(2*math.pi*freq*t)+0.24*math.sin(2*math.pi*freq*2.01*t))
            shimmer=(math.sin(2*math.pi*1174*t)+0.45*math.sin(2*math.pi*1568*t))*0.018
            pulse=math.sin(2*math.pi*(48+8*math.sin(2*math.pi*0.18*t))*t)*0.055
            sample=max(-0.92,min(0.92,(pad+shimmer+pulse)*a*z*base_gain))
            left=sample*(0.96+0.04*math.sin(2*math.pi*0.11*t))
            right=sample*(0.96+0.04*math.cos(2*math.pi*0.11*t))
            chunk.extend(struct.pack("<hh",int(left*32767),int(right*32767)))
            if len(chunk)>=16384: wav.writeframesraw(chunk); chunk.clear()
        if chunk: wav.writeframesraw(chunk)

def write_splash_audio():
    notes=[(0,6.3,110,.20),(0,6.3,164.81,.11),(0,6.3,220,.075),
        (.55,2.2,329.63,.045),(1.65,3.5,392,.045),(2.7,4.8,440,.05),
        (4,6.3,523.25,.045),(.65,1.55,659.25,.06),(2.35,3.25,783.99,.055),
        (4.45,5.75,987.77,.06),(5.55,6.3,1318.51,.035)]
    write_audio("gamesuite_sfx.wav",6.3,notes,.62)

def write_singularity_audio():
    notes=[(0,4,41.2,.22),(0,4,55,.14),(0,3.8,82.41,.08),(.25,3.7,164.81,.045),
        (.8,3.4,246.94,.035),(1.55,3.9,369.99,.035),(2.75,4,493.88,.025)]
    write_audio("singularity_activation.wav",4,notes,.58)

def write_codex_touch_audio():
    # A quiet, short two-note glass chime for chapter/topic selection.
    notes=[(0.0,0.26,783.99,.12),(0.025,0.24,1174.66,.07),(0.05,0.21,1567.98,.025)]
    write_audio("codex_touch.wav",0.28,notes,.42)


def main():
    if not shutil.which("ffmpeg"): raise SystemExit("ffmpeg is required")
    OUT.mkdir(parents=True,exist_ok=True)
    encode("gamesuite_splash_ship.mp4","splash",6.3)
    encode("gamesuite_game_deploy.mp4","deploy",4.2)
    encode("gamesuite_settings_transition.mp4","settings",2.35)
    write_splash_audio()
    write_singularity_audio()
    write_codex_touch_audio()

if __name__=="__main__": main()
