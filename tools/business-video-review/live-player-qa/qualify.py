"""One offline-account (online-network) Android WebView qualification; no physical device.

Only a native GO is tapped. Artwork is not a playback event. Local screen samples
are for independent review; never include them in a public APK or a Drive ZIP.
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import time
from datetime import datetime, timezone
from pathlib import Path
from xml.etree import ElementTree as ET

ADB = str(Path(os.environ["ANDROID_HOME"]) / "platform-tools/adb.exe")
SERIAL, AVD = "emulator-5588", "ANEBPlayerQual01"
PKG = "com.aneb.lab.liveplayer"
VIDEO = "7607319018776677682"
URL = "https://open.douyin.com/player/video?vid=" + VIDEO
UI = "/data/local/tmp/aneb_fixed_player_qual_01.xml"
OUT = Path(sys.argv[2]).resolve()

def run(args, binary=False, timeout=18):
    p = subprocess.run([ADB, "-s", SERIAL, *args], capture_output=True, timeout=timeout)
    if p.returncode:
        raise RuntimeError(f"adb returned {p.returncode}: {p.stderr.decode(errors='replace')[:300]}")
    return p.stdout if binary else p.stdout.decode("utf-8", errors="replace").strip()

def write_json(name, value):
    (OUT / name).write_text(json.dumps(value, ensure_ascii=False, indent=2), encoding="utf-8")

def screen(name):
    data = run(["exec-out", "screencap", "-p"], binary=True)
    if not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError("Invalid screencap response")
    (OUT / (name + ".png")).write_bytes(data)

def tree(name):
    run(["shell", "uiautomator", "dump", UI])
    data = run(["exec-out", "cat", UI], binary=True)
    doc = ET.fromstring(data)
    # Persist visible app text & bounds only, not the Chromium document or page URLs.
    rows = [{k: n.get(k, "") for k in ("text", "content-desc", "bounds", "enabled", "clickable")}
            for n in doc.iter("node") if n.get("package") == PKG]
    write_json(name + ".json", rows)
    return rows

def codec_lines():
    raw = run(["shell", "dumpsys", "media.metrics"])
    return [line[:1250] for line in raw.splitlines()
            if re.search(r"(framesRendered|framesReleased|framesDecoded|framesDropped|video/avc|video/hevc|video/av01|video/x-vnd\.on2)", line, re.I)
            and not re.search(r"url|https?:|token|cookie", line, re.I)][-100:]

def main():
    apk = Path(sys.argv[1]).resolve(strict=True)
    if hashlib.sha256(apk.read_bytes()).hexdigest() != "4f92e27ab76e86a38aecb0dfae935f8b5180c4204769ee9f30906cb5e73b7ac1":
        raise ValueError("Not the approved debug qualification APK")
    assert run(["emu", "avd", "name"]).splitlines()[0] == AVD
    assert run(["shell", "getprop", "sys.boot_completed"]) == "1"
    assert not run(["shell","pm","list","packages",PKG]), "fresh install required"
    OUT.mkdir(parents=True, exist_ok=False)
    result = {"target": VIDEO, "source": "Douyin official public-work iframe",
              "apk_sha256": hashlib.sha256(apk.read_bytes()).hexdigest(),
              "new_douyin_client_sample": False, "go_taps": 0, "player_taps": 0,
              "playback_verdict": "pending_independent_review", "captures": [],
              "emulator": AVD, "api": run(["shell","getprop","ro.build.version.sdk"]),
              "started_utc": datetime.now(timezone.utc).isoformat()}
    installed = False
    try:
        report = run(["shell", "dumpsys", "webviewupdate"])
        result["webview"] = [v.strip() for v in report.splitlines() if "Current WebView package" in v]
        result["install"] = run(["install", str(apk)], timeout=60)
        if "Success" not in result["install"]:
            raise ValueError("installation not confirmed")
        installed = True
        run(["shell", "am", "start", "-W", "-n", PKG + "/.ProbeActivity", "--es", "playerUrl", URL,
             "--ez", "officialEmbedVerified", "true"], timeout=45)
        go = []
        for _ in range(4):  # Readiness only; never repeat GO.
            nodes = tree("ready")
            go = [n for n in nodes if n["enabled"] == "true" and n["clickable"] == "true"
                  and any(re.search(r"\bGO\b", n[k], re.I) for k in ("text","content-desc"))]
            if go:
                break
            time.sleep(1)
        if len(go) != 1:
            raise ValueError("No unique visible native GO; no tap")
        a,b,c,d = map(int,re.findall(r"-?\d+",go[0]["bounds"]))
        write_json("codec-before.json", codec_lines())
        screen("ready")
        tick = time.monotonic()
        result["go_taps"] += 1
        run(["shell","input","tap",str((a+c)//2),str((b+d)//2)])
        for target in (2,6,10,15,20,25,29,33):
            time.sleep(max(0,tick+target-time.monotonic()))
            label = f"t{target:02d}"
            before = round(time.monotonic()-tick,3)
            screen(label)
            result["captures"].append({"file": label+".png","begin_s": before,
                                       "end_s": round(time.monotonic()-tick,3)})
        tree("finished")
        write_json("codec-after.json", codec_lines())
        result["run_finished"] = True
    except Exception as e:
        result["failure"] = str(e)
        raise
    finally:
        try:
            if installed:
                run(["shell","am","force-stop",PKG])
            run(["shell","rm","-f",UI])
        finally:
            if installed:
                try:
                    events = run(["logcat","-d","-v","brief","-s","AnebPlayerQual:I","*:S"])
                    write_json("probe-events.json",[s for s in events.splitlines() if "AnebPlayerQual" in s and not re.search(r"https?://|cookie|token=",s,re.I)])
                except Exception:
                    result["probe_events"] = "unavailable"
            write_json("run.json",result)

if __name__ == "__main__":
    main()
