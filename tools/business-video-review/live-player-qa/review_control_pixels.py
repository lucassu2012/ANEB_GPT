"""Recognize only our own numbered VP8 test frames, never an official third-party video.

Input: evidence directory (run.json + app-only PNGs) and the exact diagnostic APK.
The title, time and moving shapes are encoded in the VP8, not drawn by the Activity.
"""
import argparse
import hashlib
import json
import re
import tempfile
from pathlib import Path
from zipfile import ZipFile

import cv2
import numpy as np


def templates(apk):
    with ZipFile(apk) as arc, tempfile.TemporaryDirectory() as work:
        clip = Path(work, "timeline.webm")
        clip.write_bytes(arc.read("assets/timeline.webm"))
        cap = cv2.VideoCapture(str(clip))
        try:
            refs = {}
            for i in range(96):
                ok, frame = cap.read()
                if not ok:
                    raise ValueError("truncated control media")
                if i % 12 == 6:
                    refs[i // 12] = frame
            return refs
        finally:
            cap.release()


def ink(frame, ys):
    return cv2.cvtColor(frame[ys[0]:ys[1], 8:306], cv2.COLOR_BGR2GRAY) > 146


def iou(a, b):
    return (np.count_nonzero(a & b) / max(1, np.count_nonzero(a | b)))


def read_digit(image, refs):
    if image is None:
        return None
    upper = image[:int(image.shape[0] * .57)]
    bg = np.median(refs[0][46:58, 8:70].reshape(-1, 3), axis=0)
    mask = cv2.inRange(upper, np.maximum(0, bg-12), np.minimum(255, bg+12))
    contours = cv2.findContours(mask, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)[0]
    for contour in sorted(contours, key=cv2.contourArea, reverse=True)[:5]:
        x, y, w, h = cv2.boundingRect(contour)
        if h < 72 or w < 96 or abs(w/h-320/240) > .08:
            continue
        norm = cv2.resize(upper[y:y+h, x:x+w], (320, 240), interpolation=cv2.INTER_AREA)
        title = iou(ink(norm, (10, 48)), ink(refs[0], (10, 48)))
        ranked = sorted(((iou(ink(norm,(54,150)),ink(r,(54,150))),n) for n,r in refs.items()),reverse=True)
        score, n = ranked[0]
        if title >= .67 and score >= .77 and score-ranked[1][0] >= .055:
            return {"burned_second": n, "title_iou": round(title,3), "digit_iou": round(score,3),
                    "rect_xywh": [x,y,w,h]}
    return None


def changed(samples):
    seq = [s["burned_second"] for s in samples if s]
    return len(seq) >= 2 and all(a <= b for a,b in zip(seq,seq[1:])) and len(set(seq)) >= 2


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("apk",type=Path); p.add_argument("evidence",type=Path)
    p.add_argument("--out",type=Path)
    p.add_argument("--self-test",action="store_true")
    args=p.parse_args()
    refs=templates(args.apk)
    if args.self_test:
        images=[]
        for n in (0,2,5,7):
            blank=np.zeros((1330,600,3),np.uint8)
            blank[70:520]=cv2.resize(refs[n],(600,450))
            images.append(read_digit(blank,refs))
        assert [r["burned_second"] for r in images]==[0,2,5,7] and changed(images)
        assert not changed([images[-1]]*4)
        assert read_digit(np.zeros((1330,600,3),np.uint8),refs) is None
        assert not changed([images[2],images[0]])
        print("positive sequence / single frozen frame / black / reversed sequence verified")
        return
    run=json.loads((args.evidence/"run.json").read_text(encoding="utf-8-sig"))
    if run.get("mode")!="control" or run["apk_sha256"]!=hashlib.sha256(args.apk.read_bytes()).hexdigest():
        raise ValueError("requires matching control receipt; never use for official works")
    samples=[]
    for png in sorted(args.evidence.glob("t*.png")):
        if not re.fullmatch(r"t[0-9]{2}\.png",png.name): continue
        image=cv2.imdecode(np.fromfile(str(png),np.uint8),cv2.IMREAD_COLOR)
        samples.append({"frame":png.name,"match":read_digit(image,refs)})
    result={"type":"owned_control_pixels_only","visual_clock_advanced":changed([x["match"] for x in samples]),
            "samples":samples}
    encoded=json.dumps(result,ensure_ascii=False,indent=2)
    if args.out:
        with args.out.open("x",encoding="utf8") as f: f.write(encoded+"\n")
    print(encoded)


if __name__=="__main__": main()
