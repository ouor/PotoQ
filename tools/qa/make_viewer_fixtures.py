"""Viewer QA fixtures (feature/viewer androidTest assets). Synthetic only: no real photos.

Every fixture carries the same measurable pattern in *display* space (s = min(W, H)):
  - background: video blue (0,60,200) / photo green (0,160,60) / motion still orange (230,120,0)
  - corner squares (0.12 s): TL red, TR yellow, BL magenta, BR white
  - centre circle: video white, d = 0.4 s / photos red, d = 0.2 s
  - video only: a cyan square (0.1 s) at y = 0.75 H moving x = 0.2 W -> 0.8 W over the clip
The androidTest code (ViewerFixtures.kt) hard-codes the same palette and geometry.

Usage: python tools/qa/make_viewer_fixtures.py   (needs ffmpeg + Pillow; writes into
feature/viewer/src/androidTest/assets/qa and self-checks the outputs).
"""
import io
import json
import os
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
OUT = os.path.join(ROOT, "feature", "viewer", "src", "androidTest", "assets", "qa")

BLUE = (0, 60, 200)
GREEN = (0, 160, 60)
ORANGE = (230, 120, 0)
RED = (230, 0, 0)
YELLOW = (255, 230, 0)
MAGENTA = (230, 0, 230)
WHITE = (255, 255, 255)
CYAN = (0, 230, 230)
FPS = 30


def pattern(w, h, bg, circle, circle_frac, moving_t=None):
    s = min(w, h)
    img = Image.new("RGB", (w, h), bg)
    d = ImageDraw.Draw(img)
    m = round(0.12 * s)
    d.rectangle([0, 0, m - 1, m - 1], fill=RED)
    d.rectangle([w - m, 0, w - 1, m - 1], fill=YELLOW)
    d.rectangle([0, h - m, m - 1, h - 1], fill=MAGENTA)
    d.rectangle([w - m, h - m, w - 1, h - 1], fill=WHITE)
    r = circle_frac * s / 2
    d.ellipse([w / 2 - r, h / 2 - r, w / 2 + r - 1, h / 2 + r - 1], fill=circle)
    if moving_t is not None:
        q = round(0.1 * s)
        cx = w * (0.2 + 0.6 * moving_t)
        cy = 0.75 * h
        d.rectangle([round(cx - q / 2), round(cy - q / 2), round(cx + q / 2) - 1, round(cy + q / 2) - 1], fill=CYAN)
    return img


def run(args, stdin=None):
    p = subprocess.run(args, input=stdin, capture_output=True)
    if p.returncode != 0:
        sys.stderr.write(p.stderr.decode(errors="replace"))
        raise SystemExit(f"failed: {' '.join(args[:6])}")
    return p.stdout


def encode(path, w, h, seconds, vf=None, bg=BLUE, extra_out=()):
    """Display-space frames (w x h) piped to x264 + a 440 Hz AAC track. [vf] maps display -> stored."""
    n = int(FPS * seconds)
    raw = b"".join(pattern(w, h, bg, WHITE, 0.4, i / (n - 1)).tobytes() for i in range(n))
    args = ["ffmpeg", "-y", "-loglevel", "error",
            "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{w}x{h}", "-r", str(FPS), "-i", "-",
            "-f", "lavfi", "-i", f"sine=frequency=440:sample_rate=44100:duration={seconds}"]
    if vf:
        args += ["-vf", vf]
    args += ["-c:v", "libx264", "-preset", "slow", "-crf", "28", "-pix_fmt", "yuv420p", "-g", str(FPS),
             "-c:a", "aac", "-b:a", "32k", "-shortest", "-movflags", "+faststart", *extra_out, path]
    run(args, stdin=raw)


def probe(path):
    return json.loads(run(["ffprobe", "-v", "error", "-print_format", "json", "-show_streams", path]))


def first_frame(path):
    """Decode frame 0 the way a player shows it: rotation applied, SAR expanded to square pixels."""
    png = run(["ffmpeg", "-loglevel", "error", "-i", path, "-frames:v", "1",
               "-vf", "scale=trunc(iw*sar/2)*2:ih,setsar=1", "-f", "image2pipe", "-c:v", "png", "-"])
    return Image.open(io.BytesIO(png)).convert("RGB")


def near(px, c, tol=60):
    return all(abs(a - b) <= tol for a, b in zip(px, c))


def check_display(img, w, h, name):
    assert img.size == (w, h), f"{name}: display {img.size} != {(w, h)}"
    m = round(0.12 * min(w, h)) // 2
    for (x, y), c in [((m, m), RED), ((w - m, m), YELLOW), ((m, h - m), MAGENTA), ((w - m, h - m), WHITE)]:
        assert near(img.getpixel((x, y)), c), f"{name}: corner at {(x, y)} is {img.getpixel((x, y))}, want {c}"


def save_jpeg(img, path, quality=92):
    img.save(path, "JPEG", quality=quality)


def motion_photo(path, tmp):
    """Google-style motion photo: JPEG + XMP (GCamera:MicroVideoOffset and Container:Directory) + appended MP4."""
    mp4 = os.path.join(tmp, "motion.mp4")
    encode(mp4, 320, 240, 1.5)
    video = open(mp4, "rb").read()
    still = io.BytesIO()
    save_jpeg(pattern(320, 240, ORANGE, RED, 0.2), still)
    jpeg = still.getvalue()
    n = len(video)
    xmp = (
        '<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">'
        '<rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" '
        'xmlns:Container="http://ns.google.com/photos/1.0/container/" '
        'xmlns:Item="http://ns.google.com/photos/1.0/container/item/" '
        f'GCamera:MotionPhoto="1" GCamera:MotionPhotoVersion="1" GCamera:MotionPhotoPresentationTimestampUs="0" '
        f'GCamera:MicroVideo="1" GCamera:MicroVideoVersion="1" GCamera:MicroVideoOffset="{n}">'
        '<Container:Directory><rdf:Seq>'
        '<rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li>'
        f'<rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="{n}" Item:Padding="0"/></rdf:li>'
        '</rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>'
    ).encode("utf-8")
    body = b"http://ns.adobe.com/xap/1.0/\x00" + xmp
    app1 = b"\xff\xe1" + (len(body) + 2).to_bytes(2, "big") + body
    assert jpeg[:2] == b"\xff\xd8"
    data = jpeg[:2] + app1 + jpeg[2:] + video
    open(path, "wb").write(data)
    assert data[len(data) - n + 4:len(data) - n + 8] == b"ftyp"
    return n


def main():
    os.makedirs(OUT, exist_ok=True)
    with tempfile.TemporaryDirectory() as tmp:
        p = lambda name: os.path.join(OUT, name)
        # 16:9 landscape and 9:16 portrait.
        encode(p("video_land.mp4"), 320, 180, 2)
        encode(p("video_port.mp4"), 180, 320, 2)
        # Stored 320x180 (portrait pattern turned 90 deg counter-clockwise), rotate=90 tag -> displays 180x320.
        encode(p("video_rot90.mp4"), 180, 320, 2, vf="transpose=cclock")
        stored = os.path.join(tmp, "rot.mp4")
        os.replace(p("video_rot90.mp4"), stored)
        run(["ffmpeg", "-y", "-loglevel", "error", "-display_rotation", "-90", "-i", stored, "-c", "copy", p("video_rot90.mp4")])
        # Non-square pixels: stored 240x180 with SAR 4:3 -> displays 320x180.
        encode(p("video_sar.mp4"), 320, 180, 2, vf="scale=240:180,setsar=4/3")

        displays = {"land": (320, 180), "port": (180, 320), "rot90": (180, 320), "sar": (320, 180)}
        for key, (w, h) in displays.items():
            mp4 = p(f"video_{key}.mp4")
            frame = first_frame(mp4)
            check_display(frame, w, h, mp4)
            # Poster = what the system thumbnail would be: the first displayed frame, square pixels.
            save_jpeg(frame, p(f"poster_{key}.jpg"))
        v = probe(p("video_rot90.mp4"))["streams"][0]
        rot = [sd.get("rotation") for sd in v.get("side_data_list", []) if "rotation" in sd]
        assert v["width"] == 320 and v["height"] == 180 and rot and int(rot[0]) == -90, (v["width"], v["height"], rot)
        v = probe(p("video_sar.mp4"))["streams"][0]
        assert v["width"] == 240 and v["height"] == 180 and v["sample_aspect_ratio"] == "4:3", v

        # Photos for the double-tap steps (viewport in the test is 300x500 dp, ratio 0.6).
        save_jpeg(pattern(320, 180, GREEN, RED, 0.2), p("photo_land.jpg"))   # cover ~2.96
        save_jpeg(pattern(120, 320, GREEN, RED, 0.2), p("photo_tall.jpg"))   # cover 1.6
        save_jpeg(pattern(180, 320, GREEN, RED, 0.2), p("photo_916.jpg"))    # cover ~1.07 -> cover step skipped

        n = motion_photo(p("motion.jpg"), tmp)

    for f in sorted(os.listdir(OUT)):
        size = os.path.getsize(os.path.join(OUT, f))
        assert size < 300_000, f"{f} is {size} bytes"
        print(f"{f:20s} {size:7d} B")
    print(f"motion.jpg video length {n}")


if __name__ == "__main__":
    main()
