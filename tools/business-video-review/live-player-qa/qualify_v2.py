"""One fixed-work emulator-only attempt. No player tap, no replay, no cross-PID logs."""
import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import uuid
from datetime import datetime, timezone
from pathlib import Path
from xml.etree import ElementTree as ET

AVD, SERIAL, PKG = "ANEBPlayerQual01", "emulator-5588", "com.aneb.lab.liveplayer"
OLD = "4f92e27ab76e86a38aecb0dfae935f8b5180c4204769ee9f30906cb5e73b7ac1"
VID = "7607319018776677682"
READY = "readiness_ok http=200 err_no=0 vid_match=true webview_ready=true"
def require(value, why):
    if not value: raise RuntimeError(why)

def buttons(doc):
    found=[]
    def visit(n, web=False):
        web = web or n.get("class")=="android.webkit.WebView"
        if not web and n.get("package")==PKG and n.get("class")=="android.widget.Button" and (
            n.get("text")=="GO" or n.get("content-desc")=="GO") and all(n.get(k)=="true" for k in ("clickable","enabled")):
            b=re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n.get("bounds",""))
            if b:
                a,b,c,d=map(int,b.groups())
                if c>a and d>b: found.append(((a+c)//2,(b+d)//2))
        for child in n: visit(child, web)
    visit(doc)
    return found

def main():
    p=argparse.ArgumentParser()
    p.add_argument("apk",type=Path);p.add_argument("output",type=Path);p.add_argument("--sha256",required=True)
    args=p.parse_args()
    digest=hashlib.sha256(args.apk.read_bytes()).hexdigest()
    require(re.fullmatch("[0-9a-f]{64}",args.sha256) and args.sha256==digest and digest!=OLD,"candidate SHA mismatch / old candidate")
    out=args.output.resolve();out.mkdir(parents=True,exist_ok=False)
    adb=str(Path(os.environ["ANDROID_HOME"])/"platform-tools/adb.exe")
    ui="/data/local/tmp/aneb_player_v2_"+uuid.uuid4().hex+".xml"
    result=dict(avd=AVD,serial=SERIAL,apk_sha256=digest,target=VID,go_taps=0,player_taps=0,
                native_go=False,captures=[],new_douyin_client_sample=False,
                playback_verdict="pending_independent_review",started_utc=datetime.now(timezone.utc).isoformat())
    pid=since=None; bound=False; own_ui=False
    def save(name,obj):
        (out/name).write_text(json.dumps(obj,ensure_ascii=False,indent=2),encoding="utf-8")
    def receipt():save("run.json",result)
    def run(cmd,*,seconds=15,binary=False,end=None,ok=(0,)):
        if end is not None:
            require(end>time.monotonic(),"readiness_timeout")
            seconds=min(seconds,end-time.monotonic())
        cp=subprocess.run([adb,"-s",SERIAL,*cmd],capture_output=True,timeout=seconds)
        require(cp.returncode in ok,"adb rc=%d (%s)"%(cp.returncode," ".join(cmd[:2])))
        return cp.stdout if binary else cp.stdout.decode("utf-8","replace").strip()
    def focus(end=None):
        # Android 15 does not include mCurrentFocus in the narrower 'windows' dump.
        text=run(["shell","dumpsys","window"],end=end)
        m=re.search(r"mCurrentFocus=Window\{[^}\n]*?\s([A-Za-z][\w.]*)/([\w.$]+)\}",text)
        require(m,"unknown focused window")
        return m.groups()
    def own_focus(end=None):
        require(focus(end) in [(PKG,".ProbeActivity"),(PKG,PKG+".ProbeActivity")],"lab Activity not focused / overlay")
    def net(end=None):
        raw=run(["shell","dumpsys","connectivity"],end=end)
        m=re.search(r"(?im)^\s*Active default network:\s*(\d+)\s*$",raw)
        require(m and int(m.group(1))>0,"no confirmed default network")
        return m.group(1)
    def installed():
        paths=run(["shell","pm","path",PKG],ok=(0,1)).splitlines()
        if not paths:
            require(not run(["shell","pm","list","packages",PKG]),"package state ambiguous")
            return None
        require(len(paths)==1 and re.fullmatch(r"package:/data/app/[A-Za-z0-9_~=/+.\-]+/base\.apk",paths[0]),"unexpected/split APK, refusing replacement")
        data=run(["exec-out","cat",paths[0][8:]],binary=True,seconds=35)
        require(data.startswith(b"PK\x03\x04"),"base.apk bytes unavailable")
        return hashlib.sha256(data).hexdigest()
    def snapshot(label):
        png=run(["exec-out","screencap","-p"],binary=True)
        require(png.startswith(b"\x89PNG\r\n\x1a\n"),"bad PNG")
        (out/(label+".png")).write_bytes(png)
    def tree(label,end=None):
        nonlocal own_ui
        own_ui=True
        reply=run(["shell","uiautomator","dump",ui],end=end)
        require(ui in reply,"UI dump missing / stale")
        doc=ET.fromstring(run(["exec-out","cat",ui],binary=True,end=end))
        nodes=list(doc.iter("node"))
        # Only status/navigation bar chrome may coexist; never tap through a system dialog.
        non_app=[n for n in nodes if n.get("package","") not in ("",PKG,"com.android.systemui")]
        require(not non_app and any(n.get("package")==PKG for n in nodes),"non-app dialog / missing lab UI")
        save(label+".json",[{k:n.get(k,"") for k in ("class","text","bounds","enabled","clickable")}
            for n in nodes if n.get("package")==PKG and n.get("class")!="android.webkit.WebView"
            and not re.search(r"https?://|token=|cookie",n.get("text",""),re.I)])
        go=buttons(doc)
        for x,y in go:
            for n in nodes:
                if n.get("package")!="com.android.systemui": continue
                z=re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",n.get("bounds",""))
                if z:
                    left,top,right,bottom=map(int,z.groups())
                    require(not(left<=x<right and top<=y<bottom),"GO covered by system UI")
        return go
    def events(end=None):
        require(pid and since,"no run PID")
        raw=run(["logcat","-d","--pid",pid,"-T",since,"-v","raw","-s","AnebPlayerQual:I","*:S"],end=end)
        lines=[s for s in raw.splitlines() if s.strip() and not s.startswith("---------")
               and not re.search(r"https?://|cookie|token=|authorization",s,re.I)]
        save("probe-events.json",lines)
        return lines
    def verify_pid(end=None):
        require(run(["shell","pidof",PKG],end=end,ok=(0,1))==pid,"lab process changed")
    rc=1
    try:
        receipt()
        require(run(["emu","avd","name"]).splitlines()[0]==AVD and run(["shell","getprop","sys.boot_completed"])=="1","wrong/unready emulator")
        default=net();result["default_network_present"]=True
        launcher=run(["shell","cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME"]).splitlines()[-1].split("/")[0]
        require(focus()[0]==launcher,"not on verified launcher")
        require(not run(["shell","pidof",PKG],ok=(0,1)),"existing lab session")
        previous=installed();result["previous_installed_sha256"]=previous;receipt()
        require(previous in (None,OLD),"refusing to replace unknown installed APK")
        message=run(["install",*(["-r"] if previous else []),str(args.apk.resolve())],seconds=65)
        require("Success" in message and installed()==digest,"post-install identity mismatch")
        result["installed_sha256"]=digest; receipt()
        since=run(["shell","date","+%s.%N"])
        require(re.fullmatch(r"\d{10}\.\d{1,9}",since),"no device log boundary")
        since=since.split(".")[0]+"."+since.split(".")[1][:6]
        end=time.monotonic()+75
        run(["shell","am","start","-n",PKG+"/.ProbeActivity","--es","playerUrl","https://open.douyin.com/player/video?vid="+VID,
             "--ez","officialEmbedVerified","true"],end=end)
        while time.monotonic()<end:
            value=run(["shell","pidof",PKG],end=end,ok=(0,1))
            if re.fullmatch(r"[1-9]\d*",value): pid=value;bound=True;break
            time.sleep(.2)
        require(bound,"no unique lab PID");result["pid"]=pid;receipt()
        while True:
            verify_pid(end)
            lines=events(end)
            require(not any(s.startswith(("metadata_error","webview_error")) for s in lines),"metadata_or_prewarm_failed")
            if READY in lines and "webview_ready" in lines: break
            require(time.monotonic()<end,"readiness_timeout")
            time.sleep(min(.4,max(0,end-time.monotonic())))
        own_focus(end);require(default==net(end),"default network changed")
        snapshot("ready")
        verify_pid(end); locations=tree("ready-before-tap",end);require(len(locations)==1,"no unique enabled native GO")
        own_focus(end)
        require(time.monotonic()<end,"readiness_timeout")
        x,y=locations[0]
        result["go_taps"]=1;receipt() # single-command budget claimed even if ADB acknowledgement fails
        t0=time.monotonic()
        run(["shell","input","tap",str(x),str(y)])
        for when in (2,6,10,15,20,25,29,33):
            time.sleep(max(0,t0+when-time.monotonic()))
            verify_pid()
            lines=events(); result["native_go"]="native_go" in lines
            label="t%02d"%when
            own_focus()
            before=round(time.monotonic()-t0,3);snapshot(label)
            result["captures"].append(dict(file=label+".png",begin_s=before,end_s=round(time.monotonic()-t0,3)));receipt()
        tree("finished");require(result["native_go"],"native_go_not_received_no_retry")
        result["player_navigation_dispatched"]="player_navigation_dispatched" in events()
        result["run_finished"]=True;rc=0
    except Exception as exc:
        result["failure"]=str(exc)
        if bound:
            try:
                verify_pid();own_focus();tree("failure-ui");snapshot("failure-ui")
            except Exception as evidence_error: result["failure_ui_unavailable"]=str(evidence_error)
    finally:
        if bound:
            try:
                verify_pid();last=events();result["native_go"]="native_go" in last
            except Exception as err: result["final_log_error"]=str(err);rc=1
            try:
                verify_pid();run(["shell","am","force-stop",PKG]);result["owned_process_stopped"]=not run(["shell","pidof",PKG],ok=(0,1))
                require(result["owned_process_stopped"],"owned process still running")
            except Exception as err: result["cleanup_error"]=str(err);rc=1
        if own_ui:
            try: run(["shell","rm","-f",ui])
            except Exception as err: result["owned_ui_cleanup_error"]=str(err);rc=1
        receipt()
    return rc

if __name__=="__main__": sys.exit(main())
