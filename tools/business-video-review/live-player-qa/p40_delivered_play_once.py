"""Single ordinary-user acceptance of the delivered APK, with passive target-window instrumentation."""
import argparse, hashlib, io, json, os, re, subprocess, sys, tarfile, time, uuid
from pathlib import Path
from xml.etree import ElementTree as ET
from PIL import Image, ImageChops, ImageStat
from p40_formal_entry_once import P,A,S,HOME,chip,inspect,has_neutral_ring,element_data
import p40_formal_entry_once as route
from qualify_p40_once import bounds,check,foreground,policy_ok,session_conflicts

Q="com.aneb.qa.deliveredwindow"
SHA="894dd2da8ca2c8aaed79e45f1d50d167961b92699249735545bf718751e29271"
CERT="6644ddcf728b5bc9efaa07361fc828b9f419d977681000f2e4136c24340b89d9"
READY="轻点作品上的播放键，开始 30 秒测量。"
SAMPLING="采样中 · 显示本机全部网络流量。"
STOPPED="30 秒已结束，播放器与采样均已停止。"
RATE=re.compile(r"下行 (?:—|\d+\.\d+) Mbps\s+上行 (?:—|\d+\.\d+) Mbps")
def selected_go(doc):
    rows,masks=element_data(doc);labels=set(inspect(doc))
    check({"短视频","抖音","抖音 · 固定作品"}<=labels and not {"选择一个应用","官方播放器"} & labels,
          "not selected Douyin home")
    check(not any("WebView" in n.get("class","") for n in doc.iter()),"player loaded before GO")
    points=set()
    for n,anc,_ in rows:
        if n.get("text")!="GO" and n.get("content-desc")!="开始抖音 · 固定作品":continue
        # Compose can publish the caption, semantics and click action on separate nested nodes.
        btn=next((b for b in (n,)+tuple(reversed(anc)) if b.get("package")==P and b.get("clickable")=="true"),None)
        if btn is None:continue
        check(btn.get("enabled")=="true","GO not enabled")
        r=bounds(n.get("bounds"));outer=bounds(btn.get("bounds"));check(r and outer and r[2]>r[0] and r[3]>r[1],"GO lacks visible bounds")
        x,y=(r[0]+r[2])//2,(r[1]+r[3])//2
        check(outer[0]<=x<outer[2] and outer[1]<=y<outer[3],"GO outside enabled control")
        check(not any(a<=x<c and b<=y<d for a,b,c,d in masks),"GO covered")
        points.add((x,y))
    check(len(points)==1,"ambiguous or absent native GO");return points.pop()
def lock_facts(window,policy,power):
    # Keep only classified state in the receipt, never unrelated window/notification text.
    def field(d,name):
        v=re.findall(r"(?m)^\s*"+name+r"=([^\s]+)\s*$",d)
        return v[0] if len(v)==1 else None
    focused=re.findall(r"(?m)^\s*mCurrentFocus=(.*)$",window)
    below=re.findall(r"(?m)^\s*mFocusedApp=(.*)$",window)
    focus_class="unknown"
    if len(focused)==1:
        f=focused[0].strip()
        for allowed in ("NotificationShade","Emui:ProximityWnd"):
            if re.fullmatch(r"Window\{[\da-fA-F]+ u0 "+re.escape(allowed)+r"\}",f):focus_class=allowed
        if (foreground(window) or ("",))[0]==HOME:focus_class="launcher"
    return dict(focus=focus_class,
        launcher_below=len(below)==1 and bool(re.fullmatch(r"ActivityRecord\{[\da-fA-F]+ u0 "+re.escape(HOME)+r"/[\w.$]+\s+[^}]*\}",below[0].strip())),
        showing=field(policy,"showing"),secure=field(policy,"secure"),sim_secure=field(policy,"mSimSecure"),
        wake=field(power,"mWakefulness"),unlocked=policy_ok(policy))

def wake_action(f):
    if not f["launcher_below"]:return "deny"
    if f["focus"]=="launcher" and f["wake"]=="Awake" and f["showing"]=="false" and f["unlocked"]:return "ready"
    if f["focus"] not in ("NotificationShade","Emui:ProximityWnd") or (f["showing"],f["secure"],f["sim_secure"])!=("true","false","false"):return "deny"
    return {"Asleep":"wake","Awake":"dismiss"}.get(f["wake"],"deny")

def test_wake_policy():
    w="mCurrentFocus=Window{abcd u0 NotificationShade}\nmFocusedApp=ActivityRecord{0123 u0 "+HOME+"/.unihome.UniHomeLauncher t1825}"
    p="showing=true\nsecure=false\nmSimSecure=false"
    acct=lambda win=w,pol=p,pw="Awake":wake_action(lock_facts(win,pol,"mWakefulness="+pw))
    assert acct(pw="Asleep")=="wake" and acct()=="dismiss"
    assert acct(w.replace("NotificationShade","Emui:ProximityWnd"))=="dismiss"
    for bad in ("secure=true","mSimSecure=true","showing=false"):
        k=bad.split("=")[0];assert acct(pol=re.sub(r"(?m)^"+k+"=.*$",bad,p))=="deny"
    assert acct(pol=p+"\nsecure=true")=="deny" and acct(pol=p.replace("secure=false",""))=="deny"
    assert acct(w.replace("NotificationShade","foreign/NotificationShade"))=="deny"
    assert acct(w.replace(HOME,"foreign.app"))=="deny" and acct(pw="Dreaming")=="deny"
    assert acct(w.replace("NotificationShade",HOME+"/.Home"),p.replace("showing=true","showing=false"))=="ready"
    print("offline wake policy checks passed")
def digest(b):return hashlib.sha256(b).hexdigest()

def observe_play_window(beg,key_boot_ms,same,latest,record,hierarchy,clock=time.monotonic,sleep=time.sleep):
    """The dynamic player need not reach accessibility idle. Never dump its hierarchy."""
    def frame(second):
        same();f,_=latest();elapsed=f["request_boot_ms"]-key_boot_ms
        record(dict(nominal_s=second,seq=f["seq"],actual_frame_offset_from_input_ms=elapsed))
        return elapsed>=30_000 and f["web_screen"] is None
    terminal=False
    for second in (2,8,15,22,28,33):
        sleep(max(0,beg+second-clock()))
        terminal=frame(second)
    # At nominal +33 the latest *published* image may predate the terminal layout.
    # Only wait for a newer owned frame. Never restart playback or extend the product timer.
    deadline=clock()+6
    while not terminal and clock()<deadline:
        sleep(.5);terminal=frame(None)
    check(terminal,"no post-window frame with player removed; no dynamic UI dump")
    _,labels=hierarchy("after-window")
    return labels

def test_play_window():
    from inspect import getsource
    from ast import parse,walk,Call,Name
    # Cover the real runtime dispatch path, not just a helper exercised in isolation.
    calls=sorted((n.lineno,n.func.id) for n in walk(parse(getsource(run))) if isinstance(n,Call) and isinstance(n.func,Name))
    source=getsource(run).splitlines()
    key=next(i for i,s in enumerate(source,1) if 'input_("official_play"' in s)
    back=next(i for i,s in enumerate(source,1) if 'input_("leave_panel"' in s)
    assert [name for line,name in calls if key<=line<back and name in ("observe_play_window","hierarchy")]==["observe_play_window"]
    now=[0.];frames=[];dumps=[]
    def sleep(s):now[0]+=s
    def latest():
        t=now[0];return (dict(seq=len(frames)+1,request_boot_ms=int((t-3.5 if t==33 else t)*1000),
                              web_screen=[0,0,1,1] if t<=33 else None),b"")
    def hierarchy(tag):
        assert now[0]>33 and tag=="after-window";dumps.append(tag);return None,{"static"}
    assert observe_play_window(0,0,lambda:None,latest,frames.append,hierarchy,lambda:now[0],sleep)=={"static"}
    assert [f["nominal_s"] for f in frames]==[2,8,15,22,28,33,None] and dumps==["after-window"]
    print("offline dynamic-window regression passed")
def store(p,x):
    t=p.with_name(p.name+".tmp");t.write_text(json.dumps(x,ensure_ascii=False,indent=2),encoding="utf8");os.replace(t,p)
def selected(out,x,y,seq=None):
    ref=json.loads((out/"cover.json").read_text(encoding="utf8"))
    if seq is None:seq=ref["seq"]
    check(type(seq) is int and ref["seq"]<=seq<=9999,"invalid reviewed frame")
    shown=out/"frames"/("frame-%04d"%seq)
    metadata=json.loads(shown.with_suffix(".json").read_text(encoding="utf8"))
    check(metadata["pid"]==ref["pid"] and metadata["session"]==ref["session"] and metadata["focused"] is True and
          metadata["web_screen"] is not None and metadata["seq"]==seq,"reviewed frame is not this session's player")
    sha=digest(shown.with_suffix(".png").read_bytes())
    if seq==ref["seq"]:check(sha==ref["sha256"],"cover mismatch")
    with (out/"selection.new").open("x",encoding="utf8") as f:
        json.dump(dict(session=ref["session"],seq=seq,sha256=sha,x=x,y=y),f)
    check(not (out/"selection.json").exists(),"selection already made")
    (out/"selection.new").rename(out/"selection.json")
def point(ref,latest,choice,original,live):
    keys=("width","height","pid","content_screen","web_screen","session")
    check(all(ref[k]==latest[k] for k in keys) and choice["session"]==ref["session"] and
          choice["sha256"]==digest(original) and latest["focused"] is True,"selection identity/geometry mismatch")
    x,y=choice["x"],choice["y"];w,h=ref["width"],ref["height"]
    check(type(x) is int and type(y) is int and 10<=x<w-10 and 10<=y<h-10,"invalid selection")
    l,t,r,b=ref["content_screen"];wx,wy,wr,wb=ref["web_screen"]
    sx=l+int((x+.5)*(r-l)/w);sy=t+int((y+.5)*(b-t)/h)
    check(wx+8<sx<wr-8 and wy+8<sy<wb-8,"point not inside genuine WebView")
    with Image.open(io.BytesIO(original)) as im,Image.open(io.BytesIO(live)) as now:
        check(im.size==now.size==(w,h),"unverified PNG dimensions")
        for d in (9,26):
            box=(x-d,y-d,x+d+1,y+d+1);a=im.convert("RGB").crop(box);z=now.convert("RGB").crop(box)
            check(max(ImageStat.Stat(a).stddev)>8 and max(ImageStat.Stat(ImageChops.difference(a,z)).mean)<4,
                  "official control patch changed/blank; no tap")
    return sx,sy

def run(args):
    global P
    avd=args.owned_api35_avd
    if avd:check(args.playlist_trial and not args.wake_unsecured_launcher,"owned AVD only accepts ordinary unlocked playlist trial")
    S,HOME=("emulator-5596","com.google.android.apps.nexuslauncher") if avd else (route.S,route.HOME)
    P=route.P="com.aneb.probe.playlisttrial" if args.playlist_trial else "com.aneb.probe.prototype"
    sdk=Path(os.environ["ANDROID_HOME"]);adb=str(sdk/"platform-tools/adb.exe")
    bt=max((x for x in (sdk/"build-tools").iterdir() if re.fullmatch(r"\d+\.\d+\.\d+",x.name) and (x/"apksigner.bat").exists()),key=lambda x:tuple(map(int,x.name.split("."))))
    def cmd(a,timeout=18,codes=(0,),raw=False):
        p=subprocess.run(a,capture_output=True,timeout=timeout)
        check(p.returncode in codes,f"{Path(a[0]).name} failed rc={p.returncode}")
        return p.stdout if raw else p.stdout.decode("utf8","replace").strip()
    def ad(*a,**kw):return cmd([adb,"-s",S,*a],**kw)
    def sh(*a,**kw):return ad("shell",*a,**kw)
    def focus():return foreground(sh("dumpsys","window"))
    def unlocked():check("mWakefulness=Awake" in sh("dumpsys","power") and policy_ok(sh("dumpsys","window","policy")),"not awake/unlocked")
    def boot():return round(float(sh("cat","/proc/uptime").split()[0])*1000)
    def clean():
        net=sh("ls","-1","/sys/class/net");check("lo" in net.splitlines(),"no interface list")
        return not session_conflicts(sh("ps","-A"),sh("dumpsys","activity","services"),sh("dumpsys","connectivity"),net,
            sh("dumpsys","vpn_management",codes=(0,1)),sh("dumpsys","media_projection"),coexist=True)
    def identity(p):
        s=sh("pm","path",p,codes=(0,1))
        if not s:
            check(not sh("pm","list","packages","-u",p),"existing or retained package");return None
        check(re.fullmatch(r"package:/data/app/[a-zA-Z0-9_~=/+.\-]+/base\.apk",s),"unexpected installed APK path")
        path=s[8:];v=sh("sha256sum",path);check(re.fullmatch(r"[0-9a-f]{64}\s+"+re.escape(path),v),"installed hash unreadable");return v[:64]
    candidate_sha=args.product_sha256
    check(re.fullmatch("[0-9a-f]{64}",candidate_sha),"explicit lowercase SHA-256 required")
    pkgs={P:(Path(args.apk),candidate_sha),Q:(Path(args.observer),args.observer_sha256)}
    for p,(file,sha) in pkgs.items():
        check(digest(file.read_bytes())==sha,"APK digest mismatch: "+p)
        m=cmd([str(bt/"aapt.exe"),"dump","badging",str(file)],timeout=40)
        sig=cmd([str(bt/"apksigner.bat"),"verify","--verbose","--print-certs",str(file)],timeout=60)
        check(re.search(r"(?m)^package: name='"+re.escape(p)+"'",m) and
              re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})",sig)==[CERT] and
              re.search(r"Verified using v[23] scheme[^\n]*: true",sig),"package/signature mismatch: "+p)
        if p==P:check("launchable-activity: name='"+A+"'" in m,"wrong launcher")
        else:
            check("uses-permission:" not in m,"unexpected observer permissions")
            xml=cmd([str(bt/"aapt.exe"),"dump","xmltree",str(file),"AndroidManifest.xml"])
            targets=re.findall(r'^\s*A: android:targetPackage(?:\(0x[0-9a-fA-F]+\))?="([^"]+)"',xml,re.M)
            check(targets==[P],"observer manifest target mismatch")
    out=Path(args.output).resolve();out.mkdir(parents=True,exist_ok=False);raw=out/"frames";raw.mkdir()
    session=uuid.uuid4().hex;private=f"files/aneb-window-qa/{session}"
    rec=dict(session=session,target=S,package=P,apk_sha256=candidate_sha,observer_sha256=args.observer_sha256,signer=CERT,
             playback_dispatches=0,inputs=[],labels={},cleanups={},started_utc_s=time.time(),
             launcher_preparation=dict(opt_in=args.wake_unsecured_launcher,snapshots=[],actions=[]))
    def save():store(out/"run.json",rec)
    own=[];temp=[];proc=None;log=None;pid=None;save()
    def same():check(focus()==(P,A) and sh("pidof",P)==pid,"unowned/changed foreground")
    def hierarchy(tag):
        same();p="/data/local/tmp/aneb_qa_"+session+"_"+str(len(rec["labels"]))+".xml"
        sh("test","!","-e",p);temp.append(p)
        check(p in sh("uiautomator","dump",p,timeout=18),"hierarchy unavailable");same()
        try:doc=ET.fromstring(ad("exec-out","cat",p,raw=True))
        finally:sh("rm","-f",p);temp.remove(p)
        same();labels=set(inspect(doc))
        for n,_,_ in element_data(doc)[0]:
            v=n.get("text",""); 
            if v in (SAMPLING,STOPPED,READY,"播放器指标","播放已停止") or RATE.fullmatch(v):labels.add(v)
        rec["labels"][tag]=sorted(labels);save();return doc,labels
    def input_(kind,*v):
        same();rec["inputs"].append(dict(kind=kind,args=v,boot_ms=boot(),delivery="attempted_or_unknown"))
        if kind=="official_play":check(rec["playback_dispatches"]==0,"no replay");rec["playback_dispatches"]=1
        save();ad("shell","input",*map(str,v),timeout=5)
    def latest():
        items=sh("run-as",P,"ls","-1",private,codes=(0,1)).splitlines()
        names=sorted(i for i in items if re.fullmatch(r"frame-\d{4}\.json",i));check(names,"no published app window frames")
        name=names[-1]
        def read(n):return ad("exec-out","run-as",P,"cat",private+"/"+n,raw=True)
        j=json.loads(read(name));check(j["session"]==session and j["pid"]==int(pid) and j["focused"] is True,"unexpected frame identity")
        png=read(name[:-5]+".png");check(png.startswith(b"\x89PNG") and 0<=boot()-j["request_boot_ms"]<=4500,"stale/invalid latest frame")
        (raw/(name[:-5]+".png")).write_bytes(png);store(raw/name,j);return j,png
    def waitfor(f,secs):
        end=time.monotonic()+secs
        while time.monotonic()<end:
            if f():return True
            time.sleep(.3)
        return False
    def preserve_all():
        check(P in own and identity(P)==candidate_sha and pid and re.fullmatch("[0-9a-f]{32}",session),"unknown archive ownership")
        listing=sh("run-as",P,"ls","-1",private).splitlines()
        names=sorted(n for n in listing if re.fullmatch(r"frame-[0-9]{4}\.json",n))
        check(0<len(names)<=240,"missing or excessive published frames")
        allowed={f for n in names for f in (n,n[:-5]+".png")}
        check(allowed.issubset(set(listing)),"published frame missing its PNG")
        archive=out/"owned-frames.tar"
        with archive.open("xb") as dst:
            t=subprocess.run([adb,"-s",S,"exec-out","run-as",P,"tar","cf","-","-C",private,"."],
                             stdout=dst,stderr=subprocess.PIPE,timeout=90)
        check(t.returncode==0,"owned frame archive transport failed")
        checked=set()
        with tarfile.open(archive,"r:") as tf:
            for entry in tf:
                n=entry.name.removeprefix("./")
                if n not in allowed:continue
                check(entry.isfile() and n not in checked and 0<entry.size<=4_000_000,"unexpected archive member")
                b=tf.extractfile(entry).read()
                if n.endswith(".json"):
                    j=json.loads(b);check(j["session"]==session and j["pid"]==int(pid) and
                        j["seq"]==int(n[6:10]) and j["focused"] is True,"foreign frame")
                else:check(b.startswith(b"\x89PNG\r\n\x1a\n"),"bad frame PNG")
                # Preserve the initially selected/read frame; JSON may already be pretty-printed.
                path=raw/n
                if not path.exists():path.write_bytes(b)
                else:check((json.loads(path.read_bytes())==json.loads(b)) if n.endswith(".json") else path.read_bytes()==b,"observer frame changed")
                checked.add(n)
        check(checked==allowed,"partial frame archive")
        rec["published_frames_archived"]=len(names)
    try:
        if avd:
            check(ad("emu","avd","name").splitlines()[0].strip()=="aneb-apiprobe" and
                  sh("getprop","ro.kernel.qemu")=="1" and sh("getprop","ro.build.version.sdk")=="35" and
                  ad("get-state")=="device" and sh("getprop","sys.boot_completed")=="1","wrong API35 AVD")
        else:
            devices=cmd([adb,"devices"]).splitlines()[1:];check([i.split()[:2] for i in devices if i.strip() and not i.startswith("emulator-")]==[[S,"device"]],"P40 not unique physical target")
            check(ad("get-state")=="device" and sh("getprop","ro.product.model")=="ELS-AN00" and sh("getprop","ro.product.manufacturer").lower()=="huawei" and sh("getprop","sys.boot_completed")=="1","wrong P40")
        check(sh("cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME").splitlines()[-1].split("/")[0]==HOME,"wrong default launcher")
        if args.wake_unsecured_launcher:
            check(clean() and all(identity(p) is None for p in pkgs),"conflict or existing install before launcher preparation")
            prep=rec["launcher_preparation"]
            def snapshot():
                f=lock_facts(sh("dumpsys","window"),sh("dumpsys","window","policy"),sh("dumpsys","power"))
                prep["snapshots"].append(f);save();return wake_action(f)
            def once(name,*argv):
                check(name not in prep["actions"],"duplicate launcher action")
                prep["actions"].append(name);save();sh(*argv)
            action=snapshot()
            if action=="wake":
                once("KEYCODE_WAKEUP","input","keyevent","KEYCODE_WAKEUP")
                for _ in range(5):
                    action=snapshot()
                    if action!="wake":break
                    time.sleep(.2)
            if action=="dismiss":
                # Call the OS keyguard service, never tap/disable the proximity window.
                once("dismiss-keyguard","wm","dismiss-keyguard")
                for _ in range(8):
                    action=snapshot()
                    if action!="dismiss":break
                    time.sleep(.35)
            check(action=="ready","unsecured launcher unavailable; no installation")
        check((focus() or ("",))[0]==HOME,"Huawei launcher not focused")
        unlocked();check(clean() and all(identity(p) is None for p in pkgs),"conflict or existing install")
        rec["clean_preflight"]=True;save()
        for p,(file,sha) in pkgs.items():
            check("Success" in ad("install",str(file.resolve()),timeout=90),"install not confirmed")
            own.append(p);check(identity(p)==sha,"installed digest mismatch")
            check((focus() or ("",))[0]==HOME,"foreground changed on install")
        uid=re.search(r"(?m)^package:"+re.escape(P)+r"\s+uid:(\d+)\s*$",sh("cmd","package","list","packages","-U",P))
        check(uid and sh("run-as",P,"id","-u")==uid.group(1),"target uid mismatch")
        listing=sh("pm","list","instrumentation",P)
        check(any(i.startswith("instrumentation:"+Q+"/") and (Q+".Observer" in i or "/.Observer" in i) and "(target="+P+")" in i for i in listing.splitlines()),"wrong instrumentation")
        log=(out/"instrumentation.txt").open("wb");proc=subprocess.Popen([adb,"-s",S,"shell","am","instrument","-w","-e","session",session,Q+"/.Observer"],stdout=log,stderr=subprocess.STDOUT)
        check(waitfor(lambda:focus()==(P,A),65 if avd else 20),"ordinary launch failed");pid=sh("pidof",P);check(re.fullmatch("[1-9][0-9]*",pid),"ambiguous PID")
        doc,labels=hierarchy("home")
        def choose(doc,name):
            xy=chip(doc,name);doc,_=hierarchy("before-"+name);check(chip(doc,name)==xy,"choice changed")
            unlocked();input_("native_"+name,"tap",*xy)
        if "抖音" not in labels and "短视频" in labels:choose(doc,"短视频");doc,labels=hierarchy("video-home")
        check({"抖音","短视频","选择一个应用"}<=labels and has_neutral_ring(labels),"not neutral home")
        choose(doc,"抖音");doc,labels=hierarchy("selected-home");go=selected_go(doc)
        selected_frame,_=latest()
        check(selected_frame["web_screen"] is None,"official view mounted before GO")
        rec["selected_home_frame_seq"]=selected_frame["seq"];save()
        doc,_=hierarchy("before-GO");check(selected_go(doc)==go,"GO changed")
        unlocked();input_("native_GO","tap",*go)
        avd_deadline=time.monotonic()+35
        if avd:
            while time.monotonic()<avd_deadline:
                same();f,_=latest()
                if f["web_screen"] is not None:break
                time.sleep(.25)
            else:raise RuntimeError("no official WebView within bounded passive review")
        else:
            doc,labels=hierarchy("panel")
            for i in range(3):
                if READY in labels:break
                doc,labels=hierarchy("preparing-"+str(i))
            check({READY,"官方播放器","抖音 · 固定作品"}<=labels,"not ready")
        ref,original=latest();check(ref["web_screen"] is not None,"no visible official player")
        (out/"cover.png").write_bytes(original);store(out/"cover.json",{**ref,"sha256":digest(original)})
        print("REVIEW_COVER "+str(out/"cover.png"),flush=True)
        limit=avd_deadline if avd else time.monotonic()+100
        while not (out/"selection.json").exists() and time.monotonic()<limit:
            same();frame,_=latest()
            check(frame["web_screen"] is not None,"player left before selection; no input")
            store(out/"latest-review.json",dict(session=session,seq=frame["seq"],image="frames/frame-%04d.png"%frame["seq"]))
            time.sleep(1)
        check((out/"selection.json").is_file(),"no reviewed visible control; no input")
        choice=json.loads((out/"selection.json").read_text(encoding="utf8"))
        n=choice["seq"];check(type(n) is int and ref["seq"]<=n<=9999,"invalid review choice")
        fname="frame-%04d"%n;ref=json.loads((raw/(fname+".json")).read_text(encoding="utf8"));original=(raw/(fname+".png")).read_bytes()
        check(ref["seq"]==n,"frame mismatch")
        if not avd:
            doc,labels=hierarchy("ready-before-key")
            check(READY in labels,"readiness changed")
        unlocked();same()
        fresh,live=latest();xy=point(ref,fresh,choice,original,live)
        rec["selected"]=dict(reference_seq=ref["seq"],fresh_seq=fresh["seq"],png_xy=[choice["x"],choice["y"]],screen_xy=xy);save()
        input_("official_play","tap",*xy);beg=time.monotonic()
        rec["sampling_seen"]=None
        rec["visual_review"]={"status":"required","scope":"recognizable moving work and simultaneous labelled device RX/TX; do not infer from touch or bytes"}
        save()
        def record_frame(info):
            rec.setdefault("sample_frames",[]).append(info);save()
        labels=observe_play_window(beg,rec["inputs"][-1]["boot_ms"],same,latest,record_frame,hierarchy)
        rec["stopped_seen"]=STOPPED in labels and "播放已停止" in labels;save()
        input_("leave_panel","keyevent","KEYCODE_BACK");doc,labels=hierarchy("restored-home")
        check("选择一个应用" in labels and has_neutral_ring(labels) and "抖音 · 固定作品" not in labels,"home not restored")
        input_("exit_home","keyevent","KEYCODE_BACK");rec["natural_exit"]=waitfor(lambda:(focus() or ("",))[0]==HOME,6)
        check(rec["natural_exit"],"launcher not restored by ordinary Back")
    except Exception as e:
        rec["failure"]=str(e);save()
        # Absence of a confirmed control is not playback failure. Exercise only the two
        # reversible native Back actions; never leave an unknown activity or tap the WebView.
        if not avd and str(e)=="no reviewed visible control; no input" and rec["playback_dispatches"]==0:
            try:
                _,ls=hierarchy("unplayed-before-back")
                check({"抖音 · 固定作品","官方播放器",READY}<=ls and not has_neutral_ring(ls),"unexpected screen; no exit input")
                input_("leave_unplayed_panel","keyevent","KEYCODE_BACK");_,ls=hierarchy("restored-unplayed-home")
                rec["unplayed_home_restored"]="选择一个应用" in ls and has_neutral_ring(ls) and "抖音 · 固定作品" not in ls
                check(rec["unplayed_home_restored"],"ordinary home not confirmed; no exit input")
                input_("exit_unplayed_home","keyevent","KEYCODE_BACK")
                rec["natural_exit"]=waitfor(lambda:(focus() or ("",))[0]==HOME,6)
            except Exception as err:rec["unplayed_exit_error"]=str(err)
    finally:
        if proc:
            # Only stop our observer's own bounded loop, never the foreground of another app.
            if proc.poll() is None and P in own:
                try:sh("run-as",P,"touch",private+"/stop");proc.wait(timeout=5)
                except Exception:pass
            if proc.poll() is None:proc.terminate();proc.wait(timeout=5)
            if log:log.close()
            try:preserve_all()
            except Exception as e:rec["frame_archive_error"]=str(e)
        for p in temp:
            try:sh("rm","-f",p)
            except Exception as e:rec["temp_cleanup_error"]=str(e)
        for p in reversed(own):
            try:
                check(identity(p)==pkgs[p][1],"changed/uncertain owner; retained")
                check("Success" in ad("uninstall",p,timeout=45) and identity(p) is None,"owned package cleanup unconfirmed")
                rec["cleanups"][p]=True
            except Exception as e:rec["cleanups"][p]=str(e)
        try:rec["postflight_clean"]=(focus() or ("",))[0]==HOME and clean() and all(identity(p) is None for p in pkgs)
        except Exception as e:rec["postflight_error"]=str(e)
        save()
    # Exit 0 certifies collection, static terminal UI, exit and cleanup only; see visual_review.
    return 0 if all(rec.get(k) is True for k in ("natural_exit","stopped_seen","postflight_clean")) and rec.get("published_frames_archived",0)>0 and "failure" not in rec and "frame_archive_error" not in rec else 1
if __name__=="__main__":
    if sys.argv[1:]==["--self-test-wake"]:test_wake_policy()
    elif sys.argv[1:]==["--self-test-play-window"]:test_play_window()
    elif sys.argv[1:2]==["choose"]:
        p=argparse.ArgumentParser();p.add_argument("--output",type=Path,required=True);p.add_argument("--x",type=int,required=True);p.add_argument("--y",type=int,required=True);p.add_argument("--seq",type=int,help="exact reviewed immutable frame; default: initial cover");n=p.parse_args(sys.argv[2:]);selected(n.output,n.x,n.y,n.seq)
    else:
        p=argparse.ArgumentParser(description=__doc__)
        for k in ("apk","observer","observer-sha256","output"):p.add_argument("--"+k,required=True)
        p.add_argument("--product-sha256",default=SHA,help="fixed offline delivery receipt digest (default: original delivery)")
        p.add_argument("--playlist-trial",action="store_true",help="allow only the separately packaged com.aneb.probe.playlisttrial candidate")
        p.add_argument("--owned-api35-avd",action="store_true",help="only a caller-owned read-only aneb-apiprobe at emulator-5596; not P40")
        p.add_argument("--wake-unsecured-launcher",action="store_true",help="one ordinary wake/dismiss of a verified unsecured P40 launcher keyguard; no credential, setting or protection changes")
        raise SystemExit(run(p.parse_args()))
