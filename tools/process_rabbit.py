#!/usr/bin/env python3
"""Tách ảnh thỏ Hala thành các lớp hoạt ảnh cho Android.

Đầu ra (trong android/app/src/main/res):
  drawable-nodpi/rabbit_base.webp          thân thỏ, miệng khép, mắt mở
  drawable-nodpi/rabbit_mouth_1..4.png     sprite miệng mở dần (4 = ảnh gốc)
  drawable-nodpi/rabbit_eye_l.png, _r.png  sprite mắt nhắm (chớp mắt)
  mipmap-*/ic_launcher_foreground.png, ic_launcher_monochrome.png
  .../ui/components/RabbitLayout.kt        toạ độ các lớp (sinh tự động)
Dùng: python3 tools/process_rabbit.py [thư_mục_preview]
"""
import sys
from pathlib import Path

import cv2
import numpy as np
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "docs/rabbit_source.png"
RES = ROOT / "android/app/src/main/res"
KT = ROOT / "android/app/src/main/java/com/hala/multilingual/ui/components/RabbitLayout.kt"
PREVIEW = Path(sys.argv[1]) if len(sys.argv) > 1 else None

CROP = (268, 0, 1108, 1254)   # vùng cắt trong ảnh gốc 1254x1254
SCALE = 0.8                    # ảnh base cuối: 672 x 1003

img = Image.open(SRC).convert("RGBA")
rgba = np.array(img)
rgb = rgba[..., :3].copy()
alpha = rgba[..., 3].copy()
H, W = alpha.shape


def poly(pts):
    m = np.zeros((H, W), np.uint8)
    cv2.fillPoly(m, [np.array(pts, np.int32)], 255)
    return m


def ell(cx, cy, ax, ay, ang):
    m = np.zeros((H, W), np.uint8)
    cv2.ellipse(m, (int(cx), int(cy)), (int(ax), int(ay)), ang, 0, 360, 255, -1)
    return m


def dil(m, k=5):
    return cv2.dilate(m, np.ones((k, k), np.uint8))


# --------------------------------------------------------------------------- miệng
MOUTH_POLY = [(637, 499), (660, 500), (680, 496), (699, 487), (718, 486), (731, 481), (741, 473), (749, 468),
              (752, 478), (749, 490), (741, 506), (731, 528), (722, 546), (708, 556), (688, 557), (670, 549),
              (656, 534), (643, 516), (634, 505)]
mouth_mask = poly(MOUTH_POLY)
LIP = [(641, 502), (655, 506), (680, 505), (698, 497), (720, 494), (735, 486), (746, 473)]

base = cv2.inpaint(rgb, dil(mouth_mask, 7), 7, cv2.INPAINT_TELEA)
line = np.zeros((H, W), np.float32)
cv2.polylines(line, [np.array(LIP, np.int32)], False, 1.0, 2, cv2.LINE_AA)
line = cv2.GaussianBlur(line, (0, 0), 0.9)[..., None]
base = (base * (1 - 0.85 * line) + np.array([150, 62, 78], np.float32) * 0.85 * line).astype(np.uint8)

MX0, MY0, MX1, MY1 = 626, 464, 766, 568
mouth_sprites = []
for s in (0.30, 0.55, 0.80, 1.00):
    ys, xs = np.mgrid[MY0:MY1, MX0:MX1].astype(np.float32)
    ya = 502 - 0.2762 * (xs - 641)
    sy = ya + (ys - ya) / s
    patch = cv2.remap(rgb, xs, sy, cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)
    m = cv2.remap(mouth_mask, xs, sy, cv2.INTER_LINEAR, borderValue=0).astype(np.float32) / 255.0
    m = cv2.GaussianBlur(m, (0, 0), 1.6)
    sp = np.dstack([patch, np.clip(m * 255, 0, 255).astype(np.uint8)])
    mouth_sprites.append(sp)

# --------------------------------------------------------------------------- mắt nhắm
EYES = {
    "l": dict(mask=ell(573, 441, 64, 56, -8), lid=[(518, 452), (572, 492), (630, 448)],
              lashes=[((519, 452), (504, 464)), ((528, 459), (517, 473)), ((538, 464), (531, 478))]),
    "r": dict(mask=ell(766, 390, 52, 58, 14), lid=[(722, 410), (766, 444), (805, 400)],
              lashes=[((804, 402), (815, 412)), ((796, 411), (805, 423)), ((786, 418), (792, 430))]),
}
_hp = ((rgb[..., 2].astype(int) - rgb[..., 0].astype(int) > 70) & (rgb[..., 0] < 110))
_hp[:, :803] = False
EYES["r"]["mask"][_hp] = 0     # không đụng vào tai nghe bên phải
closed = cv2.inpaint(base, dil(EYES["l"]["mask"], 9) | dil(EYES["r"]["mask"], 9), 9, cv2.INPAINT_TELEA)
eye_sprites, eye_boxes = {}, {}
for k, e in EYES.items():
    (p0, p1, p2) = e["lid"]
    t = np.linspace(0, 1, 40)[:, None]
    curve = ((1 - t) ** 2 * np.array(p0) + 2 * (1 - t) * t * np.array(p1) + t ** 2 * np.array(p2)).astype(np.int32)
    layer = np.zeros((H, W), np.float32)
    cv2.polylines(layer, [curve], False, 1.0, 5, cv2.LINE_AA)
    for a, b in e["lashes"]:
        cv2.line(layer, a, b, 1.0, 3, cv2.LINE_AA)
    layer = cv2.GaussianBlur(layer, (0, 0), 0.8)[..., None]
    col = np.array([38, 26, 48], np.float32)
    ec = (closed * (1 - layer) + col * layer).astype(np.uint8)
    m = cv2.GaussianBlur(dil(e["mask"], 9).astype(np.float32) / 255.0, (0, 0), 2.5)
    ys, xs = np.where(e["mask"] > 0)
    x0, y0, x1, y1 = xs.min() - 8, ys.min() - 8, xs.max() + 8, ys.max() + 8
    sp = np.dstack([ec[y0:y1, x0:x1], np.clip(m[y0:y1, x0:x1] * 255, 0, 255).astype(np.uint8)])
    eye_sprites[k] = sp
    eye_boxes[k] = (x0, y0, x1 - x0, y1 - y0)

# --------------------------------------------------------------------------- xuất ảnh
out_rgba = np.dstack([base, alpha])
base_img = Image.fromarray(out_rgba, "RGBA").crop(CROP)
BW, BH = round(base_img.width * SCALE), round(base_img.height * SCALE)
base_img = base_img.resize((BW, BH), Image.LANCZOS)
d = RES / "drawable-nodpi"
d.mkdir(parents=True, exist_ok=True)
base_img.save(d / "rabbit_base.webp", "WEBP", quality=92, alpha_quality=100, method=6)


def to_base(x, y):
    return (x - CROP[0]) * SCALE, (y - CROP[1]) * SCALE


def save_sprite(arr, name, box):
    x0, y0, w, h = box
    im = Image.fromarray(arr, "RGBA").resize((max(1, round(w * SCALE)), max(1, round(h * SCALE))), Image.LANCZOS)
    im.save(d / name, optimize=True)
    bx, by = to_base(x0, y0)
    return (bx, by, im.width, im.height)


mouth_box = (MX0, MY0, MX1 - MX0, MY1 - MY0)
mouth_l = [save_sprite(sp, f"rabbit_mouth_{i + 1}.png", mouth_box) for i, sp in enumerate(mouth_sprites)]
eye_l = {k: save_sprite(eye_sprites[k], f"rabbit_eye_{k}.png", eye_boxes[k]) for k in eye_sprites}

# --------------------------------------------------------------------------- icon launcher
head = Image.fromarray(np.dstack([rgb, alpha]), "RGBA").crop((278, 0, 912, 640))
glow = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
gm = Image.new("L", (432, 432), 0)
cv2_glow = np.zeros((432, 432), np.uint8)
cv2.circle(cv2_glow, (216, 222), 128, 255, -1)
gm = Image.fromarray(cv2_glow).filter(ImageFilter.GaussianBlur(34))
glow.paste(Image.new("RGBA", (432, 432), (60, 220, 255, 170)), (0, 0), gm)
for px, folder in ((108, "mdpi"), (162, "hdpi"), (216, "xhdpi"), (324, "xxhdpi"), (432, "xxxhdpi")):
    k = px / 432
    hh = int(288 * k)
    hw = int(head.width * (hh / head.height))
    canvas = glow.resize((px, px), Image.LANCZOS)
    h2 = head.resize((hw, hh), Image.LANCZOS)
    canvas.alpha_composite(h2, ((px - hw) // 2, int((px - hh) / 2 + 6 * k)))
    (RES / f"mipmap-{folder}").mkdir(parents=True, exist_ok=True)
    canvas.save(RES / f"mipmap-{folder}" / "ic_launcher_foreground.png", optimize=True)
    a = np.array(h2)[..., 3]
    mono = Image.new("RGBA", (px, px), (0, 0, 0, 0))
    sil = Image.fromarray(np.dstack([np.full_like(a, 255)] * 3 + [a]), "RGBA")
    mono.alpha_composite(sil, ((px - hw) // 2, int((px - hh) / 2 + 6 * k)))
    mono.save(RES / f"mipmap-{folder}" / "ic_launcher_monochrome.png", optimize=True)
store = Image.new("RGBA", (512, 512), (10, 77, 219, 255))
g512 = glow.resize((512, 512), Image.LANCZOS)
store.alpha_composite(g512)
h512 = head.resize((int(head.width * 360 / head.height), 360), Image.LANCZOS)
store.alpha_composite(h512, ((512 - h512.width) // 2, 76))
(ROOT / "docs/store").mkdir(exist_ok=True)
store.convert("RGB").save(ROOT / "docs/store/hala_icon_512.png")

# --------------------------------------------------------------------------- RabbitLayout.kt
def f(v):
    return f"{v:.1f}f"


lm = {
    "HEAD_CX": to_base(640, 420)[0], "HEAD_CY": to_base(640, 420)[1], "NECK_Y": to_base(0, 590)[1],
    "EAR_L_X": to_base(380, 0)[0], "EAR_L_Y": to_base(0, 110)[1],
    "EAR_R_X": to_base(790, 0)[0], "EAR_R_Y": to_base(0, 40)[1],
    "HAND_X": to_base(1030, 0)[0], "HAND_Y": to_base(0, 560)[1],
    "CUP_L_X": to_base(450, 0)[0], "CUP_L_Y": to_base(0, 480)[1],
    "CUP_R_X": to_base(865, 0)[0], "CUP_R_Y": to_base(0, 410)[1],
    "FEET_Y": to_base(0, 1241)[1],
}
rect = lambda r: "floatArrayOf(" + ", ".join(f(v) for v in r) + ")"  # noqa: E731
lines = [
    "package com.hala.multilingual.ui.components",
    "",
    "/** Sinh tự động bởi tools/process_rabbit.py — đừng sửa tay. Toạ độ theo pixel của rabbit_base.webp. */",
    "object RabbitLayout {",
    f"    const val BASE_W = {BW}",
    f"    const val BASE_H = {BH}",
    "    /** left, top, width, height */",
    f"    val MOUTH: FloatArray = {rect(mouth_l[0])}",
    f"    val EYE_L: FloatArray = {rect(eye_l['l'])}",
    f"    val EYE_R: FloatArray = {rect(eye_l['r'])}",
] + [f"    const val {k} = {f(v)}" for k, v in lm.items()] + ["}", ""]
KT.parent.mkdir(parents=True, exist_ok=True)
KT.write_text("\n".join(lines), encoding="utf-8")

# --------------------------------------------------------------------------- preview
if PREVIEW:
    PREVIEW.mkdir(parents=True, exist_ok=True)
    tiles = []
    full = Image.open(d / "rabbit_base.webp").convert("RGBA")

    def comp(mouth_idx=None, blink=False):
        im = Image.new("RGBA", full.size, (30, 70, 160, 255))
        im.alpha_composite(full)
        if mouth_idx is not None:
            sp = Image.open(d / f"rabbit_mouth_{mouth_idx}.png").convert("RGBA")
            im.alpha_composite(sp, (round(mouth_l[0][0]), round(mouth_l[0][1])))
        if blink:
            for k in ("l", "r"):
                sp = Image.open(d / f"rabbit_eye_{k}.png").convert("RGBA")
                im.alpha_composite(sp, (round(eye_l[k][0]), round(eye_l[k][1])))
        return im

    fx0, fy0, fx1, fy1 = to_base(380, 180) + to_base(900, 640)
    for mi, bl in ((None, False), (1, False), (2, False), (3, False), (4, False), (None, True)):
        tiles.append(comp(mi, bl).crop((int(fx0), int(fy0), int(fx1), int(fy1))))
    w, h = tiles[0].size
    sheet = Image.new("RGB", (w * 3, h * 2))
    for i, t in enumerate(tiles):
        sheet.paste(t.convert("RGB"), ((i % 3) * w, (i // 3) * h))
    sheet.save(PREVIEW / "faces.png")
    comp(2).convert("RGB").resize((BW // 2, BH // 2)).save(PREVIEW / "full.png")
print("OK", BW, BH, "mouth", [round(v, 1) for v in mouth_l[0]], "eyeL", [round(v, 1) for v in eye_l["l"]])
