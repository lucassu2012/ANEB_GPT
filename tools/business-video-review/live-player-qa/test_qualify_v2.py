"""Offline controller checks; no ADB invocation or device access."""
import hashlib,json,os,subprocess,sys,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
import qualify_v2 as q

class ControllerTest(unittest.TestCase):
    def exercise(self,mode):
        with tempfile.TemporaryDirectory() as tmp:
            path=Path(tmp)/"new.apk";new=b"PK\x03\x04candidate";old=b"PK\x03\x04previous";path.write_bytes(new)
            out=Path(tmp)/"result"; installed=old if mode!="foreign" else b"PK\x03\x04other"
            proc=False; taps=0;replace=False
            def emulate(argv,**kwargs):
                nonlocal installed,proc,taps,replace
                self.assertEqual(argv[1:3],["-s",q.SERIAL]); cmd=argv[3:]
                data="";rc=0
                if cmd[:2]==["emu","avd"]: data=q.AVD
                elif cmd[1:2]==["getprop"]: data="1"
                elif cmd[1:3]==["dumpsys","connectivity"]: data="Active default network: 100"
                elif cmd[1:3]==["dumpsys","window"]: data="mCurrentFocus=Window{a u0 "+(q.PKG+"/.ProbeActivity" if proc else "com.launcher/.Home")+"}"
                elif cmd[1:3]==["cmd","package"]: data="com.launcher/.Home"
                elif cmd[1:2]==["pidof"]: data="1234" if proc else "";rc=0 if proc else 1
                elif cmd[1:3]==["pm","path"]: data="package:/data/app/owned/base.apk"
                elif cmd[0]=="install": self.assertEqual(cmd[1],"-r");installed=new;replace=True;data="Success"
                elif cmd[1:2]==["cat"] and cmd[-1].endswith(".apk"): data=installed
                elif cmd[1:2]==["date"]: data="1800000000.123456789"
                elif cmd[1:3]==["am","start"]: proc=True
                elif cmd[1:3]==["am","force-stop"]: proc=False
                elif cmd[0]=="logcat":
                    self.assertIn("--pid",cmd);self.assertIn("1234",cmd)
                    data="metadata_error code=invalid" if mode=="meta" else "webview_ready\n"+q.READY
                    if taps and mode=="ok": data+="\nnative_go\nplayer_navigation_dispatched"
                elif cmd[1:2]==["screencap"]: data=b"\x89PNG\r\n\x1a\nfixture"
                elif cmd[1:2]==["uiautomator"]: data=cmd[-1]
                elif cmd[1:2]==["cat"]: data=f'<hierarchy><node package="{q.PKG}" text="GO" class="android.widget.Button" enabled="true" clickable="true" bounds="[0,10][10,30]"/></hierarchy>'
                elif cmd[1:3]==["input","tap"]: taps+=1
                elif cmd[1:2]!=["rm"]: raise AssertionError(cmd)
                return subprocess.CompletedProcess(argv,rc,data if isinstance(data,bytes) else data.encode(),b"")
            with patch.object(q.subprocess,"run",side_effect=emulate),patch.object(q.time,"sleep"),patch.object(
                    q,"OLD",hashlib.sha256(old).hexdigest()),patch.dict(os.environ,{"ANDROID_HOME":tmp}),patch.object(
                    sys,"argv",["qa",str(path),str(out),"--sha256",hashlib.sha256(new).hexdigest()]):
                rc=q.main()
            self.assertEqual(replace,mode!="foreign");self.assertEqual(taps,int(mode in ("ok","noack")))
            result=json.loads((out/"run.json").read_text("utf8"))
            self.assertEqual(rc,0 if mode=="ok" else 1);self.assertFalse(proc)
            self.assertEqual(result["native_go"],mode=="ok")
            if mode=="noack": self.assertEqual(result["failure"],"native_go_not_received_no_retry")
    def test_single_accepted(self): self.exercise("ok")
    def test_metadata_denied_no_click(self): self.exercise("meta")
    def test_unknown_installed_no_replace(self): self.exercise("foreign")
    def test_unconfirmed_click_never_repeats(self): self.exercise("noack")

if __name__=="__main__": unittest.main()
