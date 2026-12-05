"""Bounded ordinary-launcher route check; no screenshot, player input, test start, or network setting changes."""
import argparse,hashlib,json,os,re,subprocess,time,uuid
from pathlib import Path
from xml.etree import ElementTree as ET
from qualify_p40_once import bounds,check,foreground,policy_ok,session_conflicts

P="com.aneb.probe.prototype"; A="com.aneb.probe.ui.MainActivity"; S="8MY0221126002537"; HOME="com.huawei.android.launcher"
WHITELIST={"选择一个应用","GO","抖音","短视频","AI 应用","实时语音","抖音 · 固定作品","官方播放器","整机实时网络 · 含其他应用与系统流量",
           "尚未配置获准使用的抖音作品。","停止","重新准备作品","未接入","红果短剧","点上方的抖音，进入固定作品播放器",
           "尚未选择应用，请从上方选择","正在准备官方播放器…","下行 — Mbps     上行 — Mbps","轻点作品上的播放键，开始 30 秒测量。",
           "播放器加载超时；未开始测量。","暂时无法核验这条作品；未开始测量。"}
def element_data(doc):
    rows=[]; masks=[]
    def walk(n,anc=(),web=False):
        pkg=n.get("package","");clazz=n.get("class",""); web=web or "WebView" in clazz
        if pkg:
            check(pkg in (P,"com.android.systemui"),"another UI package; no input")
            if web or pkg!=P:
                r=bounds(n.get("bounds"))
                if r:masks.append(r)
            else:
                labels=frozenset(v for key in ("text","content-desc") for v in [n.get(key,"").strip()] if v in WHITELIST)
                rows.append((n,anc,labels))
        for child in n:walk(child,anc+(n,),web)
    walk(doc);return rows,masks

def inspect(doc):
    rows,_=element_data(doc)
    return sorted({s for _,_,labels in rows for s in labels})

def has_neutral_ring(labels):
    return bool({"GO", "尚未选择应用，请从上方选择"}.intersection(labels))

def chip(doc,name):
    check(name in ("抖音","短视频"),"forbidden target")
    rows,masks=element_data(doc);candidates=set()
    for n,anc,labels in rows:
        if name not in labels:continue
        for btn in (n,)+tuple(reversed(anc)):
            if btn.get("package")!=P:break
            if btn.get("clickable")!="true":continue
            check(btn.get("enabled")=="true","disabled choice")
            if name=="抖音":
                check(btn.get("class")=="android.widget.RadioButton" or btn.get("checkable")=="true","not an app selection")
            outer=bounds(btn.get("bounds"));inner=bounds(n.get("bounds"))
            check(inner and outer,"unverified choice bounds")
            x=(inner[0]+inner[2])//2;y=(inner[1]+inner[3])//2
            check(outer[0]<=x<outer[2] and outer[1]<=y<outer[3] and
                  not any(l<=x<r and t<=y<b for l,t,r,b in masks),"overlapping system/player region")
            candidates.add((x,y));break
    check(len(candidates)==1,"no unique visible native choice: "+name)
    return candidates.pop()

def run(args):
    apk=Path(args.apk).resolve(strict=True)
    check(re.fullmatch("[0-9a-f]{64}",args.sha256) and hashlib.sha256(apk.read_bytes()).hexdigest()==args.sha256,"unrecognized APK digest")
    sdk=Path(os.environ["ANDROID_HOME"]);adb=sdk/"platform-tools/adb.exe"
    dirs=sorted([x for x in (sdk/"build-tools").iterdir() if re.fullmatch(r"\d+(?:\.\d+){2}",x.name)],key=lambda x:tuple(map(int,x.name.split("."))),reverse=True)
    bt=next(x for x in dirs if (x/"aapt.exe").is_file() and (x/"apksigner.bat").is_file())
    def cmd(arr,timeout=12,codes=(0,),raw=False):
        c=subprocess.run(arr,timeout=timeout,capture_output=True)
        check(c.returncode in codes,"command failed: "+str(Path(str(arr[0])).name)+" rc="+str(c.returncode))
        return c.stdout if raw else c.stdout.decode("utf8","replace").strip()
    manifest=cmd([str(bt/"aapt.exe"),"dump","badging",str(apk)],timeout=30)
    check(re.search(r"(?m)^package: name='"+re.escape(P)+"'",manifest) and re.search(r"(?m)^launchable-activity: name='"+re.escape(A)+"'",manifest),"not the dedicated package/ordinary launcher")
    sig=cmd([str(bt/"apksigner.bat"),"verify","--verbose","--print-certs",str(apk)],timeout=60)
    cert=re.search(r"Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]{64})",sig)
    check(cert and re.search(r"Verified using v[23] scheme[^\n]*: true",sig),"missing verified APK signature")
    out=Path(args.output).resolve();out.mkdir(parents=True,exist_ok=False)
    receipt=dict(certificate_sha256=cert.group(1),apk_sha256=args.sha256,package=P,
                 purpose="ordinary launcher navigation only; not playback",playback_inputs=0,inputs=[],evidence={},started_utc_s=time.time())
    def save():(out/"run.json").write_text(json.dumps(receipt,ensure_ascii=False,indent=2),encoding="utf8")
    def ad(*a,timeout=12,codes=(0,),raw=False):return cmd([str(adb),"-s",S,*a],timeout,codes,raw)
    def sh(*a,**kw):return ad("shell",*a,**kw)
    def focus():return foreground(sh("dumpsys","window"))
    def self_fg():check(focus()==(P,A),"foreign or unknown focused activity")
    def unlocked():check("mWakefulness=Awake" in sh("dumpsys","power") and policy_ok(sh("dumpsys","window","policy")),"not awake/unlocked")
    def clean():
        links=sh("ls","-1","/sys/class/net");check("lo" in links.splitlines(),"no interface inventory")
        return not session_conflicts(sh("ps","-A"),sh("dumpsys","activity","services"),sh("dumpsys","connectivity"),links,
                    sh("dumpsys","vpn_management",codes=(0,1)),sh("dumpsys","media_projection"),coexist=True)
    def pkg_identity():
        raw=sh("pm","path",P,codes=(0,1))
        if not raw:
            check(not sh("pm","list","packages","-u",P),"package present, retained, or ambiguous")
            return None
        check(re.fullmatch(r"package:/data/app/[a-zA-Z0-9_~=/+.\-]+/base\.apk",raw),"ambiguous installed APK path")
        apkpath=raw.removeprefix("package:");line=sh("sha256sum",apkpath,timeout=30)
        check(re.fullmatch("[0-9a-f]{64}\\s+"+re.escape(apkpath),line),"could not confirm installed APK hash")
        return line[:64]
    base="/data/local/tmp/aneb_own_entry_"+uuid.uuid4().hex
    xml_owned=[];installed=False;install_attempted=False;pid=None
    def same():
        self_fg();check(pid and sh("pidof",P)==pid,"target process changed")
    def snapshot(tag):
        same(); path=base+"_"+str(len(xml_owned))+".xml"
        check(sh("test","!","-e",path,codes=(0,))=="","refusing existing UI path")
        xml_owned.append(path)
        ok=sh("uiautomator","dump",path,timeout=15);check(path in ok,"no fresh hierarchy")
        same()
        blob=ad("exec-out","cat",path,raw=True)
        try: doc=ET.fromstring(blob)
        finally:sh("rm","-f",path);xml_owned.remove(path)
        same()
        receipt["evidence"][tag]=inspect(doc);save()
        return doc
    def press_choice(doc,name):
        initial=chip(doc,name);repeat=snapshot("before-"+name)
        check(chip(repeat,name)==initial,"choice geometry changed; no input")
        same();unlocked();same()
        receipt["inputs"].append({"kind":"native choice","label":name,"xy":initial,"dispatched_or_unknown":True});save()
        sh("input","tap",str(initial[0]),str(initial[1]),timeout=4)
    def back(label):
        same();receipt["inputs"].append({"kind":"BACK","purpose":label,"dispatched_or_unknown":True});save()
        sh("input","keyevent","KEYCODE_BACK",timeout=4)
    try:
        save()
        check(ad("get-state")=="device" and sh("getprop","ro.product.model")=="ELS-AN00" and sh("getprop","ro.product.manufacturer").lower()=="huawei" and
              sh("getprop","sys.boot_completed")=="1" and sh("getprop","ro.kernel.qemu")!="1","not the approved P40")
        home=sh("cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME").splitlines()[-1].split("/")[0]
        check(home==HOME and (focus() or (None,))[0]==HOME,"original Huawei launcher not focused")
        unlocked();check(clean(),"conflicting process/service/VPN/capture");check(pkg_identity() is None,"never replace an installed package")
        receipt["clean_preflight"]=True;receipt["confirmed_absent_before_install"]=True;save();install_attempted=True
        check("Success" in ad("install",str(apk),timeout=75) and pkg_identity()==args.sha256,"owned installation not confirmed")
        installed=True;check((focus() or (None,))[0]==HOME,"focus changed at install")
        info=sh("cmd","package","list","packages","-U",P);uid=re.search(r"(?m)^package:"+re.escape(P)+r"\s+uid:(\d+)\s*$",info)
        check(uid and sh("run-as",P,"id","-u")==uid.group(1),"dedicated debug UID mismatch")
        ack=sh("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",P+"/"+A,timeout=35)
        check(re.search(r"(?im)^Status: ok\s*$",ack),"ordinary launcher start not confirmed")
        pid=sh("pidof",P);check(re.fullmatch("[1-9][0-9]*",pid),"no unique owned PID")
        home_doc=snapshot("home"); ls=inspect(home_doc)
        if "抖音" not in ls and "短视频" in ls:
            press_choice(home_doc,"短视频");home_doc=snapshot("video-home");ls=inspect(home_doc)
        check({"抖音","短视频","选择一个应用"}<=set(ls) and has_neutral_ring(ls) and "抖音 · 固定作品" not in ls,"no verified neutral short-video home")
        press_choice(home_doc,"抖音")
        panel=snapshot("panel");ls=set(inspect(panel))
        check({"抖音 · 固定作品","官方播放器","整机实时网络 · 含其他应用与系统流量"}<=ls and not has_neutral_ring(ls) and "尚未配置获准使用的抖音作品。" not in ls,"actual fixed-work panel not confirmed")
        # The panel deliberately provides a Stop button even before a gesture, so its presence is not playback.
        receipt["panel_verified_without_play_input"]=True
        # No tap or second navigation. Report the host's current page-preparation state separately;
        # a ready top-level shell is not independent proof of a painted cover or playback.
        for i in range(3):
            if "轻点作品上的播放键，开始 30 秒测量。" in ls or "重新准备作品" in ls: break
            time.sleep(.5); ls=set(inspect(snapshot("panel-ready-%d"%i)))
        receipt["host_signalled_player_ready"]= "轻点作品上的播放键，开始 30 秒测量。" in ls
        receipt["prepare_stopped"]= "重新准备作品" in ls
        save()
        back("leave fixed-work panel")
        restored=inspect(snapshot("restored-home"))
        check("选择一个应用" in restored and has_neutral_ring(restored) and "抖音 · 固定作品" not in restored,"BACK did not close panel")
        back("exit ordinary home")
        limit=time.monotonic()+5
        while time.monotonic()<limit and (focus() or (None,))[0]!=HOME:time.sleep(.25)
        receipt["launcher_before_uninstall"]=(focus() or (None,))[0]==HOME
        check(receipt["launcher_before_uninstall"],"normal exit failed; no blind HOME")
        receipt["navigation_pass"]=True
    except Exception as e:receipt["failure"]=str(e)
    finally:
        for path in xml_owned:
            try:sh("rm","-f",path)
            except Exception:receipt["temp_xml_cleanup_failed"]=True
        if installed or install_attempted:
            try:
                value=pkg_identity()
                if value is not None:
                    check(installed and value==args.sha256,"ambiguous install ownership; refusing uninstall")
                    check("Success" in ad("uninstall",P,timeout=45),"owned uninstall not confirmed")
                receipt["owned_package_absent"]=pkg_identity() is None
                receipt["original_launcher_restored"]=(focus() or (None,))[0]==HOME
                receipt["postflight_clean"]=receipt["original_launcher_restored"] and clean()
            except Exception as e:receipt["cleanup_error"]=str(e)
        save()
    return 0 if receipt.get("navigation_pass") and receipt.get("owned_package_absent") and receipt.get("postflight_clean") and not receipt.get("temp_xml_cleanup_failed") else 1

if __name__=="__main__":
    p=argparse.ArgumentParser(description=__doc__)
    for k in ("apk","sha256","output"):p.add_argument("--"+k,required=True)
    raise SystemExit(run(p.parse_args()))
