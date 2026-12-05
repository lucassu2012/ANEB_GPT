"""Original deterministic VP8 frames; no input assets or remote fetches."""
from pathlib import Path
import cv2
import numpy as np
import sys
out=Path(sys.argv[1]);out.mkdir(parents=True,exist_ok=True)
path=out/'timeline.webm'
fps=12
w=cv2.VideoWriter(str(path),cv2.VideoWriter_fourcc(*'VP80'),fps,(320,240))
assert w.isOpened()
for i in range(8*fps):
    frame=np.full((240,320,3),(39,25,18),np.uint8)
    cv2.putText(frame,'ANEB / CONTROL',(20,38),cv2.FONT_HERSHEY_SIMPLEX,.7,(200,220,235),2)
    cv2.putText(frame,'%02d'%(i//fps),(80,140),cv2.FONT_HERSHEY_DUPLEX,3.2,(255,250,235),5)
    cv2.circle(frame,(18+(i*7)%285,181),12,(155,240,63),-1)
    cv2.rectangle(frame,(10,211),(10+(i+1)*300//96,220),(180,195,44),-1)
    w.write(frame)
w.release()
c=cv2.VideoCapture(str(path));count=0
while c.read()[0]:count+=1
c.release()
assert count==96 and path.stat().st_size<1024*1024
print('fixture: VP8 320x240 12fps 96 decoded frames')
