"""Bind one engineer-reviewed official playback icon to its immutable app-window PNG; no ADB."""
import argparse, hashlib, io, json, math, os, re, uuid
from pathlib import Path

def check(value, why):
    if not value: raise ValueError(why)

def geometry(g):
    check(g.get("source")=="official_player" and g.get("mode")=="official" and g.get("focused") is True,"no focused official player")
    vals=tuple(g.get(f"{s}_{k}") for s in ("screen","player") for k in ("l","t","r","b"))
    check(all(type(v) is int for v in vals),"invalid geometry")
    l,t,r,b,a,c,d,e=vals
    check(0<=l<=a<d<=r and 0<=t<=c<e<=b,"empty or displaced player geometry")
    return vals

def map_point(g, size, xy):
    l,t,r,b,a,c,d,e=geometry(g); w,h=size; x,y=xy
    check(all(type(v) is int for v in (x,y)) and 0<=x<w and 0<=y<h,"point outside image")
    check(abs((b-t)*w/(r-l)-h)<=2,"capture scaling mismatch")
    X=l+math.floor((x+.5)*(r-l)/w); Y=t+math.floor((y+.5)*(b-t)/h)
    check(a<X<d-1 and c<Y<e-1,"point not inside visible player")
    return X,Y

def fresh_capture(g,stamp,now):
    a=g.get("boot_ms");r=stamp.get("request_boot_ms");c=stamp.get("callback_boot_ms")
    check(all(type(v) is int and v>=0 for v in (a,r,c)) and r<=c and abs(a-r)<=900 and
          -12<=now-c<=5000 and -12<=now-a<=5000,"stale or unpaired geometry and cover")

def stable_target(before, after, xy, g):
    from PIL import Image,ImageChops
    with Image.open(io.BytesIO(before)) as im, Image.open(io.BytesIO(after)) as now:
        check(im.size==now.size and im.format==now.format=="PNG","capture changed")
        x,y=xy; w,h=im.size; map_point(g,im.size,xy)
        box=(max(0,x-28),max(0,y-28),min(w,x+29),min(h,y+29))
        check(box[2]-box[0]>=48 and box[3]-box[1]>=48,"key too close to capture edge")
        a=im.crop(box).convert("RGB"); b=now.crop(box).convert("RGB")
        check(max(hi-lo for lo,hi in a.getextrema())>=32,"selected patch has no visible control detail")
        check(ImageChops.difference(a,b).getbbox() is None,"play key area changed; no input")
        return map_point(g,im.size,xy)

def confirm(out, frame, x, y):
    from PIL import Image
    check(re.fullmatch(r"cover-review(?:-\d{2,3})?\.png",frame),"not a review frame")
    req=json.loads((out/"official-key-request.json").read_text(encoding="utf8"))
    rec=json.loads((out/"run.json").read_text(encoding="utf8"))
    check(rec["go_surface"]=="official_player" and rec["go_commands"]==0 and "failure" not in rec,"run is not awaiting first input")
    file=out/frame; data=file.read_bytes(); g=json.loads(file.with_suffix(".json").read_text(encoding="utf8"))
    with Image.open(io.BytesIO(data)) as im: map_point(g,im.size,(x,y))
    value={"nonce":req["nonce"],"frame":frame,"frame_sha256":hashlib.sha256(data).hexdigest(),"x":x,"y":y,
           "reviewed":"visible official playback key, not a navigation link"}
    tmp=out/(".key-choice-"+uuid.uuid4().hex)
    with tmp.open("x",encoding="utf8") as f: json.dump(value,f)
    try: os.link(tmp,out/"official-key-choice.json") # atomic, fail if already published
    finally: tmp.unlink()

if __name__=="__main__":
    cli=argparse.ArgumentParser(description=__doc__);cli.add_argument("output",type=Path);cli.add_argument("x",type=int);cli.add_argument("y",type=int)
    cli.add_argument("--frame",default="cover-review.png",help="the exact immutable PNG inspected by the operator")
    args=cli.parse_args();confirm(args.output,args.frame,args.x,args.y)
