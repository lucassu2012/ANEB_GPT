"""Host-owned single GO card. No automatic emulator substitution, no network/settings changes."""
import argparse,hashlib,io,json,os,re,subprocess,sys,time,uuid,threading
from pathlib import Path
from xml.etree import ElementTree as ET
import choose_official_key as official_key

PACKAGE="com.aneb.lab.liveplayerv3"
ACTIVITY="com.aneb.lab.liveplayer.ProbeActivity"
VIDEO="7607319018776677682"
AVD="ANEBPlayerQual01"
def check(condition,why):
    if not condition: raise RuntimeError(why)
def bounds(raw):
    m=re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]",raw or "")
    if m:
        a,b,c,d=map(int,m.groups())
        if c>a and d>b: return a,b,c,d
def native_go(doc):
    go=[]; app=[]
    def visit(n,in_web=False):
        web=in_web or n.get("class")=="android.webkit.WebView"
        if n.get("package")==PACKAGE:
            if not web: app.append(n)
            if not web and n.get("class")=="android.widget.Button" and (
                n.get("text")=="GO" or n.get("content-desc")=="GO") and all(n.get(k)=="true" for k in ("clickable","enabled")):
                rect=bounds(n.get("bounds"))
                if rect: go.append(rect)
        for child in n: visit(child,web)
    visit(doc);check(len(go)==1,"no unique enabled native GO")
    a,b,c,d=go[0];pt=((a+c)//2,(b+d)//2)
    for n in doc.iter("node"):
        pkg=n.get("package","")
        check(pkg in ("",PACKAGE,"com.android.systemui"),"foreign UI; no GO")
        rect=bounds(n.get("bounds"))
        if pkg=="com.android.systemui" and rect:
            check(not (rect[0]<=pt[0]<rect[2] and rect[1]<=pt[1]<rect[3]),"GO covered")
    return pt,app
def foreground(raw):
    m=re.search(r"mCurrentFocus=Window\{[^}\n]*?\s([\w.]+)/([\w.$]+)\}",raw)
    return (m.group(1),m.group(2)) if m else None

def private_go(record, mode, size, boot_s,*,host_page=False):
    """Only our own currently focused GO; never accept third-party player geometry."""
    check(record.get("source","native")==("host_page" if host_page else "native"),"unexpected GO surface")
    check(record.get("mode")==mode and record.get("button")=="GO" and
          record.get("enabled") is True and record.get("focused") is True,"no confirmed focused GO")
    v=[record.get(k) for k in ("l","t","r","b","boot_ms")]
    check(all(type(n) is int for n in v),"invalid button geometry")
    l,t,r,b,at=v
    check(0<=l<r<=size[0] and 0<=t<b<=size[1] and 0<=boot_s*1000-at<65000,"stale or offscreen GO")
    return (l+r)//2,(t+b)//2

def gesture_evidence(lines):
    return {"native_go":"native_go" in lines,
            "host_trusted_go":"host_trusted_go trusted=true active=true" in lines}

def require_gesture(rec,host_page):
    if host_page:
        check(rec["host_trusted_go"] and not rec["native_go"],"no exclusive trusted/active host-page GO; no retry")
    else:
        check(rec["native_go"] and not rec["host_trusted_go"],"no exclusive native GO; no retry")
def policy_ok(raw):
    return (bool(re.search(r"(?im)(?:mShowingLockscreen|isStatusBarKeyguard|mKeyguardShowing|showing)\s*[=:]\s*false\b",raw)) and
        not re.search(r"(?im)(?:mShowingLockscreen|isStatusBarKeyguard|mKeyguardShowing|showing)\s*[=:]\s*true\b",raw))
COEXIST_BACKGROUND={"com.aneb.experiencelab","com.aneb.e1stimulus"}
def session_conflicts(ps,services,net,links,vpn="",projection="",*,coexist=False):
    if coexist:
        # Exact names in the ps NAME column only. Services, active tunnels, capture,
        # an existing test install and the user's focused window are independent gates.
        ps="\n".join(row for row in ps.splitlines() if row.split() and row.split()[-1] not in COEXIST_BACKGROUND)
    watch=r"(?:com\.aneb\.|com\.ss\.android\.ugc\.aweme|com\.ss\.android\.ugc\.live|com\.huawei\.himovie|com\.huawei\.screenrecorder|com\.deepseek\.chat|com\.moonshot\.kimi|com\.moonshot\.kimi\.chat|com\.alibaba\.tongyi|com\.aliyun\.tongyi|com\.larus\.|com\.guoshi\.httpcanary|com\.emanuelef\.remote_capture|com\.github\.kr328\.clash|com\.v2ray\.ang|com\.wireguard\.android|scrcpy|screenrecord\b)"
    service_records="\n".join(l for l in services.splitlines() if re.match(r"^\s*\*?\s*ServiceRecord\{",l))
    active_agents="\n".join(l for l in net.splitlines() if "NetworkAgentInfo" in l and "NetworkRequest" not in l)
    return bool(re.search(watch,ps+"\n"+service_records,re.I) or
        re.search(r"(?:\[VPN\b|Transports:\s*VPN\b|\bVPN CONNECTED\b)",active_agents,re.I) or
        re.search(r"(?im)^\s*(?:tun\d+|tap\d+|wg\d+|ppp\d+)\s*$",links) or
        re.search(r"(?im)(?:mInterface|interfaze)\s*[:=]\s*(?!null\b|none\b)[a-z]+\d+\b",vpn) or
        re.search(r"(?im)^\s*(?:Media Projection|mProjectionGrant)\s*[:=]\s*(?!null\b|none\b)\S+",projection))
def cli():
    p=argparse.ArgumentParser(description=__doc__)
    for key in ["serial","mode","package","component","apk","sha256","output"]: p.add_argument("--"+key,required=True)
    p.add_argument("--emulator",action="store_true",help="only emulator-5588/ANEBPlayerQual01; separate QA result")
    p.add_argument("--verified-viewport",action="store_true",help="only with approved in-memory screen capture and strict app-only crop")
    p.add_argument("--own-window",action="store_true",help="debug candidate captures only its own Window; never read the display framebuffer")
    p.add_argument("--host-page-go",action="store_true",help="one genuine GO in ANEB's own web page; requires --own-window")
    p.add_argument("--official-play-key",action="store_true",help="preload official cover; one visual selection of its own playback key; no host GO")
    p.add_argument("--coexist-background",action="store_true",help="leave the two named independent P40 processes untouched")
    return p.parse_args()

def execute(args):
    check(args.mode in ("control","official") and args.package==PACKAGE and args.component==PACKAGE+"/"+ACTIVITY,"unexpected mode, package, or component")
    check(not (args.own_window and args.verified_viewport),"choose one window capture method")
    check(not args.host_page_go or args.own_window,"host-page GO requires --own-window")
    official=args.official_play_key
    check(not official or (args.own_window and not args.host_page_go and args.mode=="official" and not args.emulator),"official playback key requires scoped P40 official window only")
    if not args.emulator: check(args.own_window,"physical phone requires single-app PixelCopy; whole screen not allowed")
    check(re.fullmatch(r"[A-Za-z0-9._-]+",args.serial) and (args.serial=="emulator-5588" if args.emulator else not args.serial.startswith("emulator-")),"serial not eligible")
    apk=Path(args.apk).resolve(strict=True);sha=hashlib.sha256(apk.read_bytes()).hexdigest()
    check(re.fullmatch(r"[0-9a-f]{64}",args.sha256) and sha==args.sha256,"local APK SHA mismatch")
    if args.verified_viewport or args.own_window:
        from PIL import Image
    out=Path(args.output).resolve();out.mkdir(parents=True,exist_ok=False)
    adb=str(Path(os.environ["ANDROID_HOME"])/"platform-tools/adb.exe")
    rec={"mode":args.mode,"device_class":"dedicated_emulator" if args.emulator else "P40","apk_sha256":sha,
        "go_surface":"official_player" if official else "host_page" if args.host_page_go else "native","go_commands":0,**gesture_evidence([]),
        "playback":"pending_independent_review","captures":[],"started_utc_s":time.time()}
    if args.coexist_background:
        check(not args.emulator,"coexistence applies only to P40")
        rec["coexistence"]={"untouched_background_packages":sorted(COEXIST_BACKGROUND),"rate_scope":"whole_device"}
    def save(name,obj): (out/name).write_text(json.dumps(obj,ensure_ascii=False,indent=2),encoding="utf8")
    def receipt(): save("run.json",rec)
    def run(*cmd,timeout=8,ok=(0,),binary=False):
        p=subprocess.run([adb,"-s",args.serial,*cmd],capture_output=True,timeout=timeout)
        check(p.returncode in ok,"adb "+"/".join(cmd[:2])+" failed rc="+str(p.returncode))
        return p.stdout if binary else p.stdout.decode("utf8","replace").strip()
    sh=lambda *cmd,**kw:run("shell",*cmd,**kw)
    def clock():
        raw=sh("cat","/proc/uptime").split()
        return {"device_boot_s":float(raw[0]),"host_utc_s":time.time(),"host_monotonic_s":time.monotonic()}
    def current(): return foreground(sh("dumpsys","window"))
    def conflicts(net):
        links=sh("ls","-1","/sys/class/net")
        check("lo" in links.splitlines(),"no verified network-interface inventory")
        return session_conflicts(sh("ps","-A"),sh("dumpsys","activity","services"),net,links,
                                 sh("dumpsys","vpn_management",ok=(0,1)),sh("dumpsys","media_projection"),coexist=args.coexist_background)
    def own(): check(current()==(PACKAGE,ACTIVITY),"foreign/unknown focus: refusing to read or tap")
    def unlocked():
        check("mWakefulness=Awake" in sh("dumpsys","power") and policy_ok(sh("dumpsys","window","policy")),"screen not confirmed awake/unlocked")
    def identity():
        path=sh("pm","path",PACKAGE,ok=(0,1)).splitlines()
        if not path:
            check(not sh("pm","list","packages",PACKAGE),"installed state ambiguous")
            return None
        check(len(path)==1 and re.fullmatch(r"package:/data/app/[A-Za-z0-9=~_./+\-]+/base\.apk",path[0]),"unexpected installed package layout")
        data=run("exec-out","cat",path[0][8:],binary=True,timeout=25)
        check(data.startswith(b"PK\x03\x04"),"installed APK unreadable")
        return hashlib.sha256(data).hexdigest()
    run_pid=None;installed=False;attempted_install=False;ui_owned=False;launcher=None;guard=None
    checkpoints=[]
    ui="/data/local/tmp/aneb_owned_lab_"+uuid.uuid4().hex+".xml"
    def events(allow_exited=False):
        current_pid=sh("pidof",PACKAGE,ok=(0,1))
        check(run_pid and (current_pid==run_pid or (allow_exited and not current_pid and
            not any(re.match(r"^\s*"+run_pid+r"\s",s) for s in sh("ps","-A","-o","PID,NAME").splitlines()))),"lab PID changed")
        raw=run("logcat","-d","--pid",run_pid,"-T",since,"-v","raw","-s","AnebPlayerQual:I","*:S")
        # Whitelisted lab events only. No URL, SSID, account, unrelated package, or Chromium logs.
        allowed=("webview_ready","readiness_ok","control_ready","host_page_go_ready","host_trusted_go","native_go","player_navigation_dispatched","session_stop",
            "webview_error","metadata_error","control_error","renderer_gone","device_rate","device_preflight_rate","ssl_error","player_error",
            "official_player_ready","official_player_touch_up","host_navigation_blocked","resource_error","http_error","main_document_start","main_document_finished_not_playback",
            "main_document_visible_not_playback","webview_hardware_accelerated")
        lines=[l[:320] for l in raw.splitlines() if re.split(r"[ =]",l,maxsplit=1)[0] in allowed and not re.search(r"https?://|cookie|token=|authorization",l,re.I)]
        save("probe-events.json",lines)
        for item in lines:
            if not item.startswith(("device_rate","device_preflight_rate")) and item not in checkpoints:
                checkpoints.append(item)
        # The Huawei log buffer is bounded. Preserve events actually seen under this
        # PID before later reads lose them; never synthesize a missing event.
        save("app-checkpoints.json",{"pid":run_pid,"start_boundary":since,"observed":checkpoints})
        return list(dict.fromkeys(checkpoints+lines))
    def tree():
        nonlocal ui_owned
        own();ui_owned=True
        success=sh("uiautomator","dump",ui,timeout=10);check(ui in success,"UI snapshot not fresh")
        doc=ET.fromstring(run("exec-out","cat",ui,binary=True));own()
        return doc
    def saferect(raw):
        # Conservatively reject any visible non-system-bar window from another owner.
        check(foreground(raw)==(PACKAGE,ACTIVITY),"unknown foreground")
        active=None;bars=[]
        blocks=re.split(r"(?m)^\s*Window #\d+ ",raw)[1:]
        for block in blocks:
            head=block.splitlines()[0]
            if "isOnScreen=true" not in block and "isVisible=true" not in block: continue
            matched=re.search(r"\b(?:mFrame=|frame=)\[(\d+),(\d+)\]\[(\d+),(\d+)\]",block)
            check(matched,"unverified visible window frame")
            rect=tuple(map(int,matched.groups()))
            if PACKAGE+"/"+ACTIVITY in head: active=rect
            elif re.search(r"\b(?:StatusBar|NavigationBar\d*)\b",head): bars.append(rect)
            else: raise RuntimeError("unverified overlay; no image")
        check(active and bars,"insufficient app/chrome bounds; no image")
        l,t,r,b=active
        for x,y,X,Y in bars:
            if y<=t<Y and X-x>=(r-l)//2:t=Y
            elif y<b<=Y and X-x>=(r-l)//2:b=y
            elif x<=l<X and Y-y>=(b-t)//2:l=X
            elif x<r<=X and Y-y>=(b-t)//2:r=x
            elif max(x,l)<min(X,r) and max(y,t)<min(Y,b):raise RuntimeError("chrome intersection; no image")
        check(r>l and b>t,"empty verified crop")
        return l,t,r,b
    def photo(label):
        if args.own_window:
            check(label in {"ready","t01","t03","t05","t07","t12","t22","t29","t33"},"unknown private file")
            data=run("exec-out","run-as",PACKAGE,"cat","files/ownedframes/"+args.mode+"/"+label+".png",binary=True)
            check(data.startswith(b"\x89PNG\r\n\x1a\n") and len(data)<=2*1024*1024,"missing or invalid app-owned frame")
            with Image.open(io.BytesIO(data)) as img:
                check(img.format=="PNG" and 100<=img.width<=1600 and 100<=img.height<=2600,"invalid app-owned dimensions")
                img.verify()
            (out/(label+".png")).write_bytes(data)
            return {"image":label+".png","source":"application window PixelCopy; app-private PNG"}
        if not args.verified_viewport:return {"image":None,"reason":"no approved scoped image source"}
        before=saferect(sh("dumpsys","window"))
        data=run("exec-out","screencap","-p",binary=True,timeout=4)
        after=saferect(sh("dumpsys","window"))
        check(before==after,"UI moved; discard image")
        with Image.open(io.BytesIO(data)) as img:
            check(img.format=="PNG" and 0<=before[0]<before[2]<=img.width and 0<=before[1]<before[3]<=img.height,"bad viewport")
            img.crop(before).save(out/(label+".png"))
        return {"image":label+".png","source":"verified app viewport; transient whole framebuffer in memory","crop":before}
    def select_official():
        # No third-party DOM inspection, display-wide capture, or inferred tap coordinates.
        folder="files/ownedframes/official/"
        def private(name,binary=False):
            return run("exec-out","run-as",PACKAGE,"cat",folder+name,binary=binary)
        def cover_stamp():
            raw=private("events.jsonl")
            rows=[json.loads(line) for line in raw.splitlines() if line.strip()]
            covers=[v for v in rows if v.get("mode")=="official" and v.get("frame")=="cover" and v.get("state")=="saved" and v.get("pixelcopy_rc")==0]
            return covers[-1] if covers else None
        def current_cover():
            own()
            for attempt in range(4): # Synchronize app-private read only; never repeat input or refresh the player.
                first=cover_stamp(); g=json.loads(private("geometry.json")); official_key.geometry(g)
                data=private("cover.png",True); after=json.loads(private("geometry.json"));last=cover_stamp()
                if not first or first!=last or g!=after:continue
                check(data.startswith(b"\x89PNG\r\n\x1a\n") and len(data)<=2*1024*1024,"invalid current official cover")
                with Image.open(io.BytesIO(data)) as im:
                    check(im.format=="PNG" and 100<=im.width<=1600 and 100<=im.height<=2600,"unexpected official cover bounds"); im.verify()
                boot=clock()["device_boot_s"]*1000
                try:official_key.fresh_capture(g,first,boot)
                except ValueError:continue # New geometry may precede its matching PixelCopy callback by one vsync.
                own()
                return {**g,"cover_callback_boot_ms":first["callback_boot_ms"],"cover_request_boot_ms":first["request_boot_ms"]},data
            raise RuntimeError("could not bind a stable recent official cover to capture and geometry; no input")
        nonce=uuid.uuid4().hex; limit=time.monotonic()+150
        save("official-key-request.json",{"nonce":nonce,"mode":"official","pixel_space":"original app-window PNG","expires_host_monotonic_s":limit})
        # Immutable visual tickets allow re-inspecting a later visible cover, never an extra tap.
        time.sleep(5)
        serial=0;next_snapshot=0
        while time.monotonic()<limit:
            choice=out/"official-key-choice.json"
            if choice.exists():
                selected=json.loads(choice.read_text(encoding="utf8")); name=selected.get("frame","")
                check(selected.get("nonce")==nonce and re.fullmatch(r"cover-review(?:-\d{2,3})?\.png",name),"wrong session or unknown visual record")
                frame=out/name; before=frame.read_bytes()
                check(hashlib.sha256(before).hexdigest()==selected.get("frame_sha256"),"reviewed PNG identity changed")
                old=json.loads(frame.with_suffix(".json").read_text(encoding="utf8"))
                unlocked();own()
                check(sh("pidof",PACKAGE,ok=(0,1))==run_pid,"lab process changed before official playback key")
                g,after=current_cover()
                check(official_key.geometry(old)==official_key.geometry(g),"player or window moved after review")
                x,y=official_key.stable_target(before,after,(selected.get("x"),selected.get("y")),g)
                (out/"cover-preinput.png").write_bytes(after);save("cover-preinput.json",g)
                return x,y,limit
            if time.monotonic()>=next_snapshot:
                g,data=current_cover();name="cover-review" if serial==0 else "cover-review-%02d"%serial
                save(name+".json",g);(out/(name+".png")).write_bytes(data)
                serial+=1;next_snapshot=time.monotonic()+6
            time.sleep(.25)
        raise RuntimeError("official playback key was not selected within 150s; no input")
    try:
        receipt()
        check(run("get-state")=="device" and sh("getprop","sys.boot_completed")=="1","device unavailable")
        if args.emulator:
            check(run("emu","avd","name").splitlines()[0]==AVD and sh("getprop","ro.kernel.qemu")=="1","not dedicated AVD")
        else:
            check(sh("getprop","ro.product.model")=="ELS-AN00" and sh("getprop","ro.product.manufacturer").lower()=="huawei" and sh("getprop","ro.kernel.qemu")!="1","not approved physical P40")
        launcher=sh("cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME").splitlines()[-1].split("/")[0]
        check(launcher and (args.emulator or launcher=="com.huawei.android.launcher") and (current() or [None])[0]==launcher,"original Launcher not focused")
        unlocked()
        net=sh("dumpsys","connectivity")
        check(re.search(r"(?im)^\s*Active default network:\s*[1-9]\d*\s*$",net),"no verified default network")
        check(not conflicts(net),"business/capture/VPN or other session; no mutation")
        check(identity() is None,"target already installed; no replacement")
        rec["clean_preflight"]=True;receipt();attempted_install=True
        check("Success" in run("install",str(apk),timeout=60) and identity()==sha,"owned install not confirmed")
        installed=True
        # No permission grants, setting changes, force-stop of other packages or HOME keys.
        check((current() or [None])[0]==launcher,"foreground changed after install")
        since=sh("date","+%s.%N")
        check(re.fullmatch(r"\d{10}\.\d{1,9}",since),"missing device wall-clock log boundary")
        since=since[:17]
        package_info=sh("cmd","package","list","packages","-U",PACKAGE)
        pm_uid=re.search(r"(?m)^package:"+re.escape(PACKAGE)+r"\s+uid:(\d+)\s*$",package_info)
        # Do not launch until the actual package identity is consistent in both services.
        check(pm_uid and sh("run-as",PACKAGE,"id","-u")==pm_uid.group(1),"Android package UID not ready for launch")
        rec["uid_verified"]=True;receipt()
        extra=["--es","mode",args.mode]
        if args.own_window: extra+=["--ez","captureOwnWindow","true"]
        if args.host_page_go: extra+=["--ez","hostPageGo","true"]
        if official: extra+=["--ez","officialPlayKey","true"]
        if args.mode=="official":extra+=["--es","playerUrl","https://open.douyin.com/player/video?vid="+VIDEO,"--ez","officialEmbedVerified","true"]
        ready_deadline=time.monotonic()+75
        launch_ack=sh("am","start","-W","-n",args.component,*extra,timeout=68)
        check(re.search(r"(?im)^Status: ok\s*$",launch_ack) and PACKAGE in launch_ack,"Activity did not confirm startup")
        while time.monotonic()<ready_deadline:
            value=sh("pidof",PACKAGE,ok=(0,1))
            if re.fullmatch("[1-9][0-9]*",value):run_pid=value;break
            time.sleep(.3)
        check(run_pid,"no unique process")
        marker="control_ready" if args.mode=="control" else "readiness_ok"
        while time.monotonic()<ready_deadline:
            lines=events()
            check(not any(s.startswith(("metadata_error","control_error","renderer_gone","webview_error","ssl_error")) for s in lines),"preparation failed")
            markers={s.split(" ",1)[0] for s in lines}
            if {marker,"webview_ready"}<=markers and (not args.host_page_go or "host_page_go_ready" in markers) and (not official or "official_player_ready" in markers):break
            time.sleep(.35)
        else: raise RuntimeError("preparation timed out")
        unlocked()
        check(args.verified_viewport or args.own_window,"no scoped image authorization: no GO")
        if args.own_window:
            while time.monotonic()<ready_deadline and sh("run-as",PACKAGE,"ls","files/ownedframes/"+args.mode+"/ready.png",ok=(0,1,2)).strip()!="files/ownedframes/"+args.mode+"/ready.png":
                time.sleep(.4)
        rec["ready_frame"]=photo("ready");receipt()
        if official:
            x,y,ready_deadline=select_official()
        elif args.own_window:
            own()
            button=json.loads(run("exec-out","run-as",PACKAGE,"cat","files/ownedframes/"+args.mode+"/go.json"))
            dims=re.findall(r"(\d+)x(\d+)",sh("wm","size"))
            check(dims,"unknown viewport size")
            (x,y)=private_go(button,args.mode,tuple(map(int,dims[-1])),clock()["device_boot_s"],host_page=args.host_page_go)
            check(sh("pidof",PACKAGE,ok=(0,1))==run_pid,"lab process changed before native input")
        else:
            doc=tree();(x,y),nodes=native_go(doc)
        save("ready-go.json",{"x":x,"y":y,"mode":args.mode,"native":not args.host_page_go and not official,"source":rec["go_surface"]})
        rec["pre_input"]=clock();own()
        check(time.monotonic()<ready_deadline,"readiness expired")
        rec["go_commands"]=1;receipt();t0=time.monotonic()
        def owner_guard():
            # Candidate itself stops at 30 s. Independently bound external monitoring stalls, without
            # ever injecting a stop tap, switching applications, or stopping an unknown PID.
            try:
                if sh("pidof",PACKAGE,ok=(0,1),timeout=1)==run_pid:
                    sh("am","force-stop",PACKAGE,timeout=2)
                    rec["guard_stop_elapsed_s"]=round(time.monotonic()-t0,3)
            except Exception as err:rec["guard_error"]=str(err)
        guard=threading.Timer(48,owner_guard);guard.daemon=True;guard.start()
        try:
            sh("input","tap",str(x),str(y),timeout=3)
        except (RuntimeError,subprocess.TimeoutExpired) as exc:
            # Unknown dispatch is never a second tap. Keep the allotted observation
            # window and the Activity's own records even if the ADB reply was lost.
            rec["input_ack"]="unknown";rec["input_error_type"]=type(exc).__name__;receipt()
        if args.own_window:
            # Times are measured inside the Activity; harvesting later cannot shift the actual frame.
            time.sleep(max(0,t0+1.5-time.monotonic()))
            events()
            time.sleep(max(0,t0+35-time.monotonic()))
        for target in (1,3,5,7,12,22,29,33):
            time.sleep(max(0,t0+target-time.monotonic()))
            if not args.own_window and time.monotonic()-t0>=45:break
            if not args.own_window: own()
            entry={"requested_s":target}
            if not args.own_window: entry["before"]=clock()
            try:entry.update(photo("t%02d"%target))
            except Exception as err:entry["image"]=None;entry["reason"]=str(err)
            if not args.own_window: entry["after"]=clock()
            rec["captures"].append(entry);receipt()
        if args.own_window:
            times=run("exec-out","run-as",PACKAGE,"cat","files/ownedframes/"+args.mode+"/events.jsonl")
            check(0<len(times)<32000 and not re.search(r"https?://|cookie|token=",times,re.I),"invalid window capture timestamps")
            (out/"capture-times.jsonl").write_text(times+"\n",encoding="utf8")
            rows=[json.loads(line) for line in times.splitlines() if line.strip()]
            valid={v.get("frame") for v in rows if v.get("mode")==args.mode and v.get("state")=="saved" and v.get("pixelcopy_rc")==0}
            got={i.get("image","")[:-4] for i in rec["captures"] if i.get("image")}
            rec["verified_frame_names"]=sorted(got & valid)
            # A consistent device time identifies a capture session, not a DOM activation or native callback.
            rec["frame_go_boot_ms_observed"]=sorted({v["go_boot_ms"] for v in rows if v.get("mode")==args.mode
                and v.get("frame") in got & valid and type(v.get("go_boot_ms")) is int and v["go_boot_ms"]>=0})
            check("ready" in valid and "t33" in got & valid and len(got & valid)>=3,"missing in-window frames; no visual pass")
        lines=events(True);rec.update(gesture_evidence(lines))
        rec["player_navigation_dispatched"]=any(s.startswith("player_navigation_dispatched") for s in lines)
        rec["app_stop_seen"]=any(s.startswith("session_stop started=true") for s in lines)
        if official:
            rec["official_player_touch_up"]=any(re.fullmatch(r"official_player_touch_up(?: [a-zA-Z0-9_= .-]+)?",s) for s in lines)
            check(rec["official_player_touch_up"] and not rec["native_go"] and not rec["host_trusted_go"],"no exclusive official player touch-up; no retry")
        else:require_gesture(rec,args.host_page_go)
        check(rec["player_navigation_dispatched"],"no player navigation receipt")
        check(rec["app_stop_seen"],"no in-app bounded-window stop confirmed")
        if official:
            guard.cancel(); guard.join(timeout=3)
            check(not guard.is_alive() and "guard_stop_elapsed_s" not in rec,"guard intervened; normal exit not established")
            own();check(sh("pidof",PACKAGE,ok=(0,1))==run_pid,"lab process changed before normal exit")
            rec["normal_exit_back_commands"]=1;receipt()
            sh("input","keyevent","KEYCODE_BACK",timeout=3)
            until=time.monotonic()+3
            while time.monotonic()<until and (current() or [None])[0]!=launcher:time.sleep(.2)
            rec["launcher_before_uninstall"]=(current() or [None])[0]==launcher
            check(rec["launcher_before_uninstall"],"one normal BACK did not restore original launcher; no retry")
        rec["controller_complete"]=True
    except Exception as err:
        rec["failure"]=str(err)
    finally:
        if installed:
            try:
                if run_pid:
                    last=events(True)
                    rec.update(gesture_evidence(last))
            except Exception as err:rec["final_log_error"]=str(err)
            try:
                check(identity()==sha,"owned package changed; do not uninstall")
                check("Success" in run("uninstall",PACKAGE,timeout=40) and identity() is None,"uninstall not confirmed")
                rec["owned_package_absent"]=True
            except Exception as err:rec["cleanup_error"]=str(err)
            if guard is not None:
                if rec.get("owned_package_absent"):guard.cancel()
                guard.join(timeout=3)
        elif attempted_install: rec["ownership_uncertain"]="No unverified package was removed; inspect installation state."
        if ui_owned:
            try:sh("rm","-f",ui)
            except Exception as err:rec["ui_cleanup_error"]=str(err)
        if installed:
            try:
                rec["original_launcher_restored"]=(current() or [None])[0]==launcher
                check(rec["original_launcher_restored"],"other/unknown focus; did not send HOME")
                rec["postflight_clean"]=not conflicts(sh("dumpsys","connectivity"))
                check(rec["postflight_clean"],"postflight conflict")
            except Exception as err:rec["postflight_error"]=str(err)
        receipt()
    return 0 if rec.get("controller_complete") and rec.get("postflight_clean") and rec.get("owned_package_absent") and not rec.get("ui_cleanup_error") else 1

if __name__=="__main__":sys.exit(execute(cli()))
