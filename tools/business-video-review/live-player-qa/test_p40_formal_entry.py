import unittest
from xml.etree import ElementTree as ET
from p40_formal_entry_once import P,chip,inspect

def ui(extra="",parent="android.widget.RadioButton",package=P):
    return ET.fromstring(f'<hierarchy><node package="{P}" class="android.view.View">'
        f'<node package="{package}" class="{parent}" bounds="[10,10][150,90]" enabled="true" clickable="true">'
        f'<node package="{package}" class="android.widget.TextView" text="抖音" bounds="[30,30][120,60]"/></node>'
        f'<node package="{P}" text="secret-private-unrelated-label"/>{extra}</node></hierarchy>')

class NavigationOnly(unittest.TestCase):
    def test_safe_chip_and_projection(self):
        self.assertEqual(chip(ui(),"抖音"),(75,45));self.assertEqual(inspect(ui()),["抖音"])
    def test_disallow_non_native_and_non_choice(self):
        for tree,target in [(ui(parent="android.webkit.WebView"),"抖音"),(ui(parent="android.widget.Button"),"抖音"),
                            (ui(),"GO"),(ui(),"播放"),(ui(package="foreign.actor"),"抖音")]:
            with self.assertRaises(RuntimeError):chip(tree,target)
    def test_disallow_occluded_and_nonunique(self):
        for extra in (f'<node package="{P}" class="android.webkit.WebView" bounds="[1,1][140,100]"/>',
                      '<node package="com.android.systemui" bounds="[1,1][140,100]"/>',
                      f'<node package="{P}" class="android.widget.RadioButton" text="抖音" clickable="true" enabled="true" bounds="[200,80][240,140]"/>'):
            with self.assertRaises(RuntimeError):chip(ui(extra),"抖音")

if __name__=="__main__":unittest.main()
