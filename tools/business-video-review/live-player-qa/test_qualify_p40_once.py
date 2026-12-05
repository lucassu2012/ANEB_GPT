"""Synthetic, read-only controller tests: no ADB or image capture."""
import unittest
from xml.etree import ElementTree as ET
from qualify_p40_once import PACKAGE,ACTIVITY,foreground,native_go,session_conflicts,policy_ok,private_go,gesture_evidence,require_gesture

class Prechecks(unittest.TestCase):
    def test_host_page_gesture_is_not_native_and_must_be_active(self):
        good="host_trusted_go trusted=true active=true"
        for lines in ([],["native_go"],["host_page_go_ready"],["host_trusted_go trusted=false active=true"],
                      ["host_trusted_go trusted=true active=false"],[good+" extra=1"],[good,"native_go"]):
            with self.assertRaises(RuntimeError):require_gesture(gesture_evidence(lines),True)
        self.assertFalse(gesture_evidence([good])["native_go"])
        require_gesture(gesture_evidence([good]),True)
        require_gesture(gesture_evidence(["native_go"]),False)
        with self.assertRaises(RuntimeError):require_gesture(gesture_evidence([good]),False)
        with self.assertRaises(RuntimeError):require_gesture({"native_go":False,"host_trusted_go":False,"frame_go_boot_ms_observed":[712]},True)
    def test_go_geometry_rejects_surface_substitution(self):
        native=dict(mode="official",button="GO",enabled=True,focused=True,l=40,r=740,t=710,b=780,boot_ms=10000)
        host={**native,"source":"host_page"}
        self.assertEqual(private_go(host,"official",(800,1800),21,host_page=True),(390,745))
        for record,is_host in ((native,True),(host,False),({**host,"source":"third_party"},True)):
            with self.assertRaises(RuntimeError):private_go(record,"official",(800,1800),21,host_page=is_host)
    def test_named_background_coexistence_only(self):
        ps="u0_a304 23683 com.aneb.experiencelab\nu0_a303 23807 com.aneb.e1stimulus"
        self.assertTrue(session_conflicts(ps,"","","lo"))
        self.assertFalse(session_conflicts(ps,"","","lo",coexist=True))
        for other in ("com.aneb.experiencelab2","com.aneb.e1stimulus:capture","com.aneb.probe","com.ss.android.ugc.aweme"):
            self.assertTrue(session_conflicts(ps+"\nu0 80 "+other,"","","lo",coexist=True))
        self.assertTrue(session_conflicts(ps,"* ServiceRecord{a0 u0 com.aneb.e1stimulus/.Unknown}","","lo",coexist=True))
        self.assertTrue(session_conflicts(ps,"","","lo\ntun0",coexist=True))
    def test_visible_owned_button(self):
        item=dict(mode="control",button="GO",enabled=True,focused=True,l=40,r=740,t=710,b=780,boot_ms=10000)
        self.assertEqual(private_go(item,"control",(800,1800),21),(390,745))
        for bad in (dict(focused=False), dict(button="PLAY"),dict(mode="official"),dict(b=2800),dict(boot_ms=22000),dict(l=True)):
            with self.assertRaises(RuntimeError):private_go({**item,**bad},"control",(800,1800),21)
        with self.assertRaises(RuntimeError):private_go(item,"control",(800,1800),80)
    def test_native_go(self):
        btn=f'<node package="{PACKAGE}" class="android.widget.Button" clickable="true" enabled="true" text="GO" bounds="[12,38][84,95]"/>'
        self.assertEqual(native_go(ET.fromstring("<hierarchy>"+btn+"</hierarchy>"))[0],(48,66))
        for invalid in (btn+btn,f'<node package="{PACKAGE}" class="android.webkit.WebView">{btn}</node>',
                        btn+'<node package="com.android.systemui" bounds="[0,0][1080,1900]"/>',
                        btn+'<node package="another.app"/>'):
            with self.assertRaises(RuntimeError):native_go(ET.fromstring("<hierarchy>"+invalid+"</hierarchy>"))
    def test_focus_and_lock(self):
        self.assertEqual(foreground("mCurrentFocus=Window{a2bcf u0 "+PACKAGE+"/"+ACTIVITY+"}"),(PACKAGE,ACTIVITY))
        self.assertIsNone(foreground("mCurrentFocus=null"));self.assertTrue(policy_ok("showing=false"))
        self.assertFalse(policy_ok("mShowingLockscreen=false\nshowing=true"));self.assertFalse(policy_ok("unknown"))
    def test_session_scope(self):
        self.assertFalse(session_conflicts("shell","exempt: com.aneb.probe","NetworkRequest Transports: VPN\nNetworkAgentInfo WIFI Transports: WIFI NOT_VPN","lo\nwlan0","mInterface=null","Media Projection: null"))
        for params in [("com.ss.android.ugc.aweme","","","lo"),("","* ServiceRecord{a0 u0 com.aneb.probe/.Foo}","","lo"),
                       ("","","NetworkAgentInfo [... Transports: VPN]","lo"),("","","","lo\ntun0"),
                       ("","","","lo","mInterface=tun0"),("","","","lo","","Media Projection: owner")]:
            self.assertTrue(session_conflicts(*params))

if __name__=="__main__":unittest.main()
