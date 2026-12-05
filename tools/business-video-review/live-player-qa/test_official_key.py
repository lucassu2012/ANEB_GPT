"""No phone, third-party request or display access: immutable review ticket and tap mapping."""
import io,json,tempfile,unittest
from pathlib import Path
from PIL import Image,ImageDraw
from choose_official_key import confirm,geometry,map_point,stable_target,fresh_capture

G=dict(source="official_player",mode="official",focused=True,screen_l=0,screen_t=96,screen_r=1200,screen_b=2496,
       player_l=0,player_t=96,player_r=1200,player_b=1400)
def sample(background="black"):
    im=Image.new("RGB",(600,1200),background)
    ImageDraw.Draw(im).polygon([(270,170),(270,240),(330,205)],fill="white")
    b=io.BytesIO();im.save(b,format="PNG");return b.getvalue()
class ReviewTicket(unittest.TestCase):
    def test_fresh_capture(self):
        g={**G,"boot_ms":15002};stamp={"request_boot_ms":15010,"callback_boot_ms":15030}
        fresh_capture(g,stamp,15035)
        for now in (22000,14700):
            with self.assertRaises(ValueError):fresh_capture(g,stamp,now)
        with self.assertRaises(ValueError):fresh_capture({**g,"boot_ms":12000},stamp,15035)
    def test_mapping(self):
        self.assertEqual(map_point(G,(600,1200),(300,206)),(601,509))
        for point in ((-1,2),(39,700),(True,10),(600,10)):
            with self.assertRaises(ValueError):map_point(G,(600,1200),point)
        with self.assertRaises(ValueError):map_point(G,(600,900),(10,10))
        for change in ({"source":"host_page"},{"focused":False},{"player_t":-3}):
            with self.assertRaises(ValueError):geometry({**G,**change})
    def test_no_tap_on_changed_key_or_flat_field(self):
        a=sample()
        self.assertEqual(stable_target(a,a,(300,206),G),(601,509))
        with self.assertRaises(ValueError):stable_target(a,sample("red"),(300,206),G)
        with self.assertRaises(ValueError):stable_target(a,a,(120,40),G)
    def test_ticket_is_single_and_bound_to_specific_frame(self):
        with tempfile.TemporaryDirectory() as tmp:
            out=Path(tmp)
            (out/"run.json").write_text(json.dumps({"go_surface":"official_player","go_commands":0}))
            (out/"official-key-request.json").write_text(json.dumps({"nonce":"123"}))
            (out/"cover-review-01.png").write_bytes(sample())
            (out/"cover-review-01.json").write_text(json.dumps(G))
            confirm(out,"cover-review-01.png",301,205)
            row=json.loads((out/"official-key-choice.json").read_text())
            self.assertEqual((row["frame"],row["nonce"],row["x"]),("cover-review-01.png","123",301))
            with self.assertRaises(FileExistsError):confirm(out,"cover-review-01.png",300,205)
            with self.assertRaises(ValueError):confirm(out,"../ready.png",300,205)

if __name__=="__main__":unittest.main()
