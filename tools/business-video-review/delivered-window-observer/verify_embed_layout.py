"""Offline P40 owner-window geometry check. No device, network, DOM access, or playback claim."""
import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
SOURCE = ROOT / "app/probe/src/main/java/com/aneb/probe/ui/FixedWorkContract.kt"
PROBE = ROOT / "tools/business-video-review/live-player-probe-v3/src/com/aneb/lab/liveplayer/ProbeActivity.java"


def report(reference, candidate):
    ref = json.loads(reference.read_text(encoding="utf-8"))
    frame = json.loads(candidate.read_text(encoding="utf-8"))
    assert ref["mode"] == "official" and ref["source"] == "official_player" and ref["focused"] is True
    assert frame["focused"] is True
    base = [ref[f"player_{side}"] for side in ("l", "t", "r", "b")]
    assert base == [0, 154, 1200, 1397], "not the successful P40 physical reference"
    win = frame["content_screen"]
    rect = frame["web_screen"]
    full = bool(rect and win[0] == rect[0] == base[0] and win[2] == rect[2] == base[2]
                and win[1] <= rect[1] <= base[1] and rect[3] <= win[3]
                and rect[3] - rect[1] >= base[3] - base[1] - 1)
    src = SOURCE.read_text(encoding="utf-8")
    shell = re.search(r'return """(<!doctype html>.+?)""".toByteArray', src, re.S)[1]
    probe = PROBE.read_text(encoding="utf-8")
    css = re.search(r'private String officialPage\(\).*?<style>(.*?)</style>', probe)[1]
    native_fill = (f"<style>{css}</style>" in shell and "transform" not in shell and "<script" not in shell)
    return dict(reference_px=base, observed_px=rect, physical_host_matches=full,
                shell_matches_reference_layout=native_fill, playback_verified_by_this_check=False)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--reference", type=Path, required=True, help="successful probe cover-preinput.json")
    parser.add_argument("--frame", type=Path, required=True, help="delivered observer frame-NNNN.json")
    args = parser.parse_args()
    result = report(args.reference, args.frame)
    print(json.dumps(result))
    raise SystemExit(0 if result["physical_host_matches"] and result["shell_matches_reference_layout"] else 1)
