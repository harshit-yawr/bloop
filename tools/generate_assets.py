"""Reproducible pixel-art mascot, props, logo, adaptive icons, and cozy SFX generator for Bloop.

Generates:
  1. 20 multi-frame 48x48 lossless PNG sprite sheets in mascot-sprites/src/main/res/drawable-nodpi/
  2. 4 seasonal pixel trees (40x48) including winter bare branch + red cardinal
  3. 7 focus garden pixel flowers (24x24)
  4. 7 layered pixel accessories/hats (48x48)
  5. Brand logo + Android mipmap launcher icons (legacy + round + adaptive foreground)
  6. 4 tiny cozy synthesized WAV sound effects in core-system/src/main/res/raw/
  7. Visual preview contact sheet saved to tools/preview_sheet.png (and scratch dir if passed)
"""
import math
import os
import struct
import sys
import wave
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
SPRITES_OUT = ROOT / "mascot-sprites" / "src" / "main" / "res" / "drawable-nodpi"
APP_RES = ROOT / "app" / "src" / "main" / "res"
SFX_OUT = ROOT / "core-system" / "src" / "main" / "res" / "raw"

# --- Canonical Bloop Palette (key colors matched by CoatPalette.kt for runtime RGB coat swapping) ---
OUTLINE = (26, 36, 36, 255)      # Soft charcoal pixel contour
BASE = (140, 242, 196, 255)      # #8CF2C4 Seafoam mint body
SHADE = (85, 212, 155, 255)      # #55D49B Belly/bottom shade
DEEP = (53, 176, 122, 255)       # #35B07A Feet/deep shadow
HIGHLIGHT = (216, 255, 236, 255) # #D8FFEC Top-left shine arc
LEAF_LIGHT = (149, 235, 134, 255)
LEAF_DARK = (74, 194, 107, 255)
LEAF_STEM = (46, 117, 74, 255)
EYE = (24, 32, 34, 255)
EYE_SHINE = (255, 255, 255, 255)
BLUSH = (249, 168, 184, 255)
TONGUE = (238, 108, 128, 255)
TRANSPARENT = (0, 0, 0, 0)

# Prop colors
WHITE = (252, 253, 255, 255)
CREAM = (255, 247, 232, 255)
WOOD = (176, 122, 82, 255)
WOOD_DARK = (122, 78, 52, 255)
GOLD = (255, 206, 92, 255)
GOLD_LIGHT = (255, 236, 153, 255)
GOLD_DARK = (214, 150, 38, 255)
SKY = (125, 211, 252, 255)
SKY_LIGHT = (204, 240, 255, 255)
SKY_DARK = (56, 155, 224, 255)
VIOLET = (139, 117, 255, 255)
VIOLET_DARK = (93, 56, 253, 255)
VIOLET_LIGHT = (210, 199, 255, 255)
CORAL = (244, 114, 128, 255)
CORAL_DARK = (205, 68, 86, 255)
PEACH = (255, 199, 156, 255)
LAVENDER = (206, 194, 255, 255)
SLATE = (74, 84, 108, 255)
SLATE_LIGHT = (148, 162, 188, 255)
NOODLE = (248, 214, 128, 255)
BROTH = (214, 168, 104, 255)
GREEN_DOT = (110, 204, 96, 255)


def new_canvas(w=48, h=48):
    return Image.new("RGBA", (w, h), TRANSPARENT)


def px(img, x, y, color):
    if 0 <= x < img.width and 0 <= y < img.height and color[3] > 0:
        img.putpixel((int(x), int(y)), color)


def rect(img, x0, y0, x1, y1, color):
    for y in range(int(y0), int(y1) + 1):
        for x in range(int(x0), int(x1) + 1):
            px(img, x, y, color)


def ellipse_fill(img, cx, cy, rx, ry, color):
    for y in range(max(0, int(cy - ry - 1)), min(img.height, int(cy + ry + 2))):
        for x in range(max(0, int(cx - rx - 1)), min(img.width, int(cx + rx + 2))):
            dx = (x - cx) / max(rx, 0.01)
            dy = (y - cy) / max(ry, 0.01)
            if dx * dx + dy * dy <= 1.0:
                px(img, x, y, color)


def add_outline(img, color=OUTLINE):
    """Adds a crisp 4-neighbor outer pixel outline around all opaque pixels."""
    src = img.load()
    w, h = img.size
    to_outline = []
    for y in range(h):
        for x in range(w):
            if src[x, y][3] == 0:
                for nx, ny in ((x - 1, y), (x + 1, y), (x, y - 1), (x, y + 1)):
                    if 0 <= nx < w and 0 <= ny < h and src[nx, ny][3] > 180:
                        to_outline.append((x, y))
                        break
    for x, y in to_outline:
        img.putpixel((x, y), color)
    return img


def composite_layer(base, layer):
    base.alpha_composite(layer)


def draw_leaf(layer, x, y, dir_x=1, tilt=0, scale=1.0):
    """Cute curved sprout leaf pixel cluster."""
    pts = [
        (0, 0), (1, -1), (2, -2), (3, -2), (4, -2), (5, -1), (6, 0),
        (1, 0), (2, -1), (3, -1), (4, -1), (5, 0),
        (2, 0), (3, 0), (4, 0), (3, 1),
    ]
    for dx, dy in pts:
        xx = x + int(round(dx * dir_x * scale))
        yy = y + int(round((dy + tilt * (dx / 6.0)) * scale))
        c = LEAF_LIGHT if dy <= -1 else LEAF_DARK
        if dy == -2 and dx in (2, 3):
            c = HIGHLIGHT
        px(layer, xx, yy, c)


def draw_bloop_body(
    img,
    cx=24,
    cy=29,
    rx=12.2,
    ry=9.6,
    foot_l=(16, 39),
    foot_r=(32, 39),
    sprout_sway=0,
    sprout_droop=0,
    eye_mode="open",      # open, half, closed, happy, wide, focus, heart, sparkle
    mouth_mode="smile",   # smile, tiny_o, open_happy, chew, flat, gulp
    look_x=0,
    look_y=0,
    arm_l=None,           # (x, y) offset relative to body center
    arm_r=None,
    tilt_feet=False,
    hide_sprout=False,
    outline_body=True,
    blush=True,
    extra_body_fn=None,
):
    body = new_canvas(img.width, img.height)

    # Feet behind body
    for fx, fy in (foot_l, foot_r):
        if tilt_feet:
            ellipse_fill(body, fx, fy + 1, 2.3, 2.6, DEEP)
        else:
            ellipse_fill(body, fx, fy, 2.8, 2.2, DEEP)
            ellipse_fill(body, fx, fy - 0.5, 2.2, 1.4, SHADE)

    # Little stubby arms
    if arm_l is not None:
        ellipse_fill(body, cx + arm_l[0], cy + arm_l[1], 2.5, 2.1, BASE)
        ellipse_fill(body, cx + arm_l[0], cy + arm_l[1] + 0.8, 2.0, 1.1, SHADE)
    if arm_r is not None:
        ellipse_fill(body, cx + arm_r[0], cy + arm_r[1], 2.5, 2.1, BASE)
        ellipse_fill(body, cx + arm_r[0], cy + arm_r[1] + 0.8, 2.0, 1.1, SHADE)

    # Main mochi-droplet silhouette (slightly wider bottom, cozy rounded crown)
    for y in range(max(0, int(cy - ry - 1)), min(body.height, int(cy + ry + 2))):
        dy = (y - cy) / max(ry, 0.01)
        widen = 1.0 + max(0.0, dy) * 0.14 - max(0.0, -dy) * 0.06
        for x in range(max(0, int(cx - rx * 1.25)), min(body.width, int(cx + rx * 1.25 + 1))):
            dx = (x - cx) / max(rx * widen, 0.01)
            if dx * dx + dy * dy <= 1.0:
                # 3-value cel shading
                if dy > 0.55 or (dx > 0.45 and dy > 0.15):
                    c = SHADE
                else:
                    c = BASE
                px(body, x, y, c)

    # Soft inner bottom shade arc
    for y in range(int(cy + ry * 0.72), int(cy + ry + 1)):
        for x in range(body.width):
            if body.getpixel((x, y))[3] > 0 and body.getpixel((x, y)) == SHADE:
                if y >= int(cy + ry * 0.85):
                    px(body, x, y, DEEP)

    # Glossy top-left pixel highlight arc
    for hx, hy in [
        (cx - rx * 0.48, cy - ry * 0.62),
        (cx - rx * 0.36, cy - ry * 0.68),
        (cx - rx * 0.24, cy - ry * 0.70),
        (cx - rx * 0.54, cy - ry * 0.48),
        (cx - rx * 0.58, cy - ry * 0.32),
    ]:
        px(body, round(hx), round(hy), HIGHLIGHT)
    px(body, round(cx - rx * 0.42), round(cy - ry * 0.52), HIGHLIGHT)

    # Dual-leaf sprout on crown
    if not hide_sprout:
        sx = int(round(cx))
        top_y = int(round(cy - ry))
        stem_pts = [
            (sx, top_y),
            (sx + int(round(sprout_sway * 0.3)), top_y - 1),
            (sx + int(round(sprout_sway * 0.6)), top_y - 2),
            (sx + int(round(sprout_sway)), top_y - 3),
            (sx + int(round(sprout_sway)), top_y - 4),
        ]
        for stx, sty in stem_pts:
            px(body, stx, sty, LEAF_STEM)
        tip_x = sx + int(round(sprout_sway))
        tip_y = top_y - 4
        draw_leaf(body, tip_x - 1, tip_y, dir_x=-1, tilt=sprout_droop, scale=1.05)
        draw_leaf(body, tip_x + 1, tip_y + 1, dir_x=1, tilt=sprout_droop + 0.4, scale=0.95)

    if extra_body_fn:
        extra_body_fn(body)

    if outline_body:
        add_outline(body, OUTLINE)

    # Face drawn AFTER outline so eyes stay super crisp
    ey = int(round(cy + 0.5 + look_y))
    el = int(round(cx - 4.5 + look_x))
    er = int(round(cx + 4.5 + look_x))

    if eye_mode == "open":
        rect(body, el, ey - 1, el + 1, ey + 1, EYE)
        rect(body, er - 1, ey - 1, er, ey + 1, EYE)
        px(body, el, ey - 1, EYE_SHINE)
        px(body, er - 1, ey - 1, EYE_SHINE)
    elif eye_mode == "focus":
        rect(body, el, ey, el + 1, ey + 1, EYE)
        rect(body, er - 1, ey, er, ey + 1, EYE)
        px(body, el, ey - 1, OUTLINE)
        px(body, el + 1, ey - 1, OUTLINE)
        px(body, er - 1, ey - 1, OUTLINE)
        px(body, er, ey - 1, OUTLINE)
    elif eye_mode == "half":
        rect(body, el, ey, el + 1, ey, EYE)
        rect(body, er - 1, ey, er, ey, EYE)
    elif eye_mode == "closed":
        for bx in (el, er - 1):
            px(body, bx, ey, EYE)
            px(body, bx + 1, ey + 1, EYE)
            px(body, bx + 2, ey, EYE)
    elif eye_mode == "happy":
        for bx in (el - 1, er - 1):
            px(body, bx, ey + 1, EYE)
            px(body, bx + 1, ey, EYE)
            px(body, bx + 2, ey, EYE)
            px(body, bx + 3, ey + 1, EYE)
    elif eye_mode == "wide":
        rect(body, el - 1, ey - 2, el + 1, ey + 1, EYE)
        rect(body, er - 1, ey - 2, er + 1, ey + 1, EYE)
        px(body, el - 1, ey - 1, EYE_SHINE)
        px(body, er - 1, ey - 1, EYE_SHINE)
    elif eye_mode == "heart":
        for bx in (el - 1, er - 2):
            for hx, hy in [(0, 0), (2, 0), (0, 1), (1, 1), (2, 1), (1, 2)]:
                px(body, bx + hx, ey - 1 + hy, CORAL)
    elif eye_mode == "sparkle":
        for bx in (el, er - 1):
            px(body, bx, ey - 1, GOLD)
            px(body, bx - 1, ey, GOLD)
            px(body, bx + 1, ey, GOLD)
            px(body, bx, ey + 1, GOLD)
            px(body, bx, ey, WHITE)

    # Blush cheeks
    if blush:
        rect(body, el - 3, ey + 2, el - 2, ey + 2, BLUSH)
        rect(body, er + 2, ey + 2, er + 3, ey + 2, BLUSH)

    # Mouth
    mx = int(round(cx + look_x))
    my = ey + 2
    if mouth_mode == "smile":
        px(body, mx - 1, my, EYE)
        px(body, mx, my + 1, EYE)
        px(body, mx + 1, my, EYE)
    elif mouth_mode == "open_happy":
        rect(body, mx - 1, my, mx + 1, my, EYE)
        px(body, mx - 1, my + 1, EYE)
        px(body, mx + 1, my + 1, EYE)
        px(body, mx, my + 1, TONGUE)
    elif mouth_mode == "tiny_o":
        px(body, mx, my, EYE)
        px(body, mx - 1, my + 1, EYE)
        px(body, mx + 1, my + 1, EYE)
        px(body, mx, my + 2, EYE)
    elif mouth_mode == "chew":
        px(body, mx - 2, my + 1, EYE)
        px(body, mx - 1, my, EYE)
        px(body, mx, my + 1, EYE)
        px(body, mx + 1, my, EYE)
        px(body, mx + 2, my + 1, EYE)
    elif mouth_mode == "gulp":
        px(body, mx - 1, my + 1, EYE)
        px(body, mx, my, EYE)
        px(body, mx + 1, my + 1, EYE)
    elif mouth_mode == "flat":
        rect(body, mx - 1, my + 1, mx + 1, my + 1, EYE)

    composite_layer(img, body)


def draw_shadow(img, cx=24, cy=40, rx=10):
    sh = new_canvas(img.width, img.height)
    ellipse_fill(sh, cx, cy, rx, 1.5, (26, 36, 36, 65))
    img.alpha_composite(sh)


def draw_prop_with_outline(img, draw_fn):
    layer = new_canvas(img.width, img.height)
    draw_fn(layer)
    add_outline(layer, OUTLINE)
    composite_layer(img, layer)


def save_strip(name, frames):
    w, h = frames[0].size
    strip = Image.new("RGBA", (w * len(frames), h), TRANSPARENT)
    for i, f in enumerate(frames):
        strip.alpha_composite(f, (i * w, 0))
    out_path = SPRITES_OUT / f"bloop_sheet_{name}.png"
    strip.save(out_path, "PNG", optimize=True)
    return out_path, len(frames)


# ==================== 20 ANIMATION STATES ====================

def make_states():
    results = {}

    # 1. idle_breathe (4 frames)
    fs = []
    for i in range(4):
        f = new_canvas()
        dy = [0, 0.8, 1.1, 0.5][i]
        rx = [12.0, 12.4, 12.6, 12.2][i]
        ry = [9.8, 9.2, 8.9, 9.4][i]
        sway = [0, 1, 1, -1][i]
        draw_shadow(f, 24, 41, 10 + (rx - 12))
        draw_bloop_body(f, 24, 29 + dy, rx, ry, sprout_sway=sway)
        fs.append(f)
    results["idle_breathe"] = save_strip("idle_breathe", fs)

    # 2. blink (3 frames)
    fs = []
    for mode in ("half", "closed", "half"):
        f = new_canvas()
        draw_shadow(f, 24, 41, 10)
        draw_bloop_body(f, 24, 29.4, 12.2, 9.4, eye_mode=mode)
        fs.append(f)
    results["blink"] = save_strip("blink", fs)

    # 3. walk_right (4 frames)
    fs = []
    for i in range(4):
        f = new_canvas()
        bob = [0, -1.6, 0, -1.6][i]
        fl = [(16, 39), (18, 36.5), (17, 39), (15, 37.5)][i]
        fr = [(32, 39), (30, 38), (31, 39), (33, 36.5)][i]
        sway = [-1, 1.5, 1, -1.5][i]
        draw_shadow(f, 24, 41, 9.5 if bob < 0 else 10.5)
        draw_bloop_body(
            f, 24, 29 + bob, 11.8, 9.6, foot_l=fl, foot_r=fr,
            look_x=1.5, sprout_sway=sway,
            arm_l=(-12, 2 + bob * -0.4), arm_r=(12, 2 - bob * -0.4)
        )
        fs.append(f)
    results["walk_right"] = save_strip("walk_right", fs)

    # 4. turn_pivot (2 frames)
    fs = []
    for rx, lx in ((9.8, 1), (10.5, -1)):
        f = new_canvas()
        draw_shadow(f, 24, 41, 8.5)
        draw_bloop_body(f, 24, 29, rx, 9.9, look_x=lx, sprout_sway=-lx)
        fs.append(f)
    results["turn_pivot"] = save_strip("turn_pivot", fs)

    # 5. sleep_bubble (6 frames: bubble inflates, lifts, drifts, pops!)
    fs = []
    for i in range(6):
        f = new_canvas()
        inhale = [0, 0.5, 1.1, 0.8, 0.2, 0][i]
        draw_shadow(f, 24, 41, 11.5)
        draw_bloop_body(
            f, 24, 31 + inhale * 0.4, 13.0 + inhale * 0.5, 7.6 - inhale * 0.3,
            foot_l=(16, 39), foot_r=(32, 39),
            eye_mode="closed", mouth_mode="tiny_o", sprout_droop=1.8, sprout_sway=-1
        )
        # Rising translucent sleep bubble
        if i in (0, 1, 2):
            br = [1.8, 2.8, 3.6][i]
            bx, by = 32 + i * 0.8, 28 - i * 2.4
            bub = new_canvas()
            ellipse_fill(bub, bx, by, br, br, (165, 232, 255, 195))
            add_outline(bub, (58, 134, 196, 220))
            px(bub, int(bx - br * 0.4), int(by - br * 0.4), WHITE)
            composite_layer(f, bub)
        elif i in (3, 4):
            br = [3.6, 3.0][i - 3]
            bx, by = [31, 34][i - 3], [21, 14][i - 3]
            bub = new_canvas()
            ellipse_fill(bub, bx, by, br, br, (165, 232, 255, 170))
            add_outline(bub, (58, 134, 196, 195))
            px(bub, int(bx - br * 0.4), int(by - br * 0.4), WHITE)
            composite_layer(f, bub)
        else:
            # Tiny pop sparkle ring!
            for ox, oy in ((-3, -3), (3, -3), (-3, 3), (3, 3), (0, -4), (4, 0)):
                px(f, 36 + ox, 11 + oy, SKY_LIGHT)
        # Subtle pixel Z
        if i in (2, 3, 4):
            zy = 12 - (i - 2) * 2
            for zx, zy0 in [(0, 0), (1, 0), (2, 0), (1, 1), (0, 2), (1, 2), (2, 2)]:
                px(f, 10 + zx, zy + zy0, LAVENDER)
        fs.append(f)
    results["sleep_bubble"] = save_strip("sleep_bubble", fs)

    # 6. eat_bowl (4 frames: noodle bowl + chopsticks + steam)
    fs = []
    for i in range(4):
        f = new_canvas()
        draw_shadow(f, 24, 41, 11)
        chew = i % 2 == 1
        draw_bloop_body(
            f, 24, 27 + (0.6 if chew else 0), 12.0, 9.2,
            eye_mode="happy" if chew else "open",
            mouth_mode="chew" if chew else "smile",
            sprout_sway=1 if chew else 0,
            arm_l=(-10, 5), arm_r=(10, 5)
        )
        # Ramen/noodle bowl in front
        def draw_bowl(l):
            # Noodles mound
            ellipse_fill(l, 24, 34, 7.2, 2.5, NOODLE)
            ellipse_fill(l, 24, 35, 6.8, 1.8, BROTH)
            px(l, 21, 33, GREEN_DOT)
            px(l, 22, 34, GREEN_DOT)
            px(l, 27, 33, WHITE)  # egg slice
            px(l, 28, 33, GOLD)
            # Bowl body
            for y in range(35, 42):
                half_w = 8 - max(0, y - 37) * 1.15
                rect(l, 24 - half_w, y, 24 + half_w, y, WHITE if y < 38 else SKY_LIGHT)
            rect(l, 17, 37, 31, 37, SKY)
            rect(l, 20, 42, 28, 42, SKY_DARK)
            # Chopsticks lifted on frame 1/3
            lift = -1 if chew else 0
            for t in range(8):
                px(l, 26 + t, 31 - t * 0.6 + lift, WOOD)
        draw_prop_with_outline(f, draw_bowl)
        # Rising steam pixels
        sy_off = i % 4
        for sx in (19, 24, 28):
            sy = 29 - sy_off - (sx % 2)
            px(f, sx, sy, WHITE)
            px(f, sx + (1 if i % 2 == 0 else 0), sy - 2, (255, 255, 255, 160))
        fs.append(f)
    results["eat_bowl"] = save_strip("eat_bowl", fs)

    # 7. work_laptop (4 frames: tiny laptop + typing paws + screen glow)
    fs = []
    for i in range(4):
        f = new_canvas()
        draw_shadow(f, 24, 41, 11.5)
        bob = [0, 0.5, 0, 0.5][i]
        draw_bloop_body(
            f, 24, 27 + bob, 11.8, 9.2,
            eye_mode="focus", mouth_mode="flat",
            look_y=1.2, sprout_sway=[0, 0, 1, 0][i],
            arm_l=(-9, 5 + (i % 2)), arm_r=(9, 5 + ((i + 1) % 2))
        )
        def draw_lap(l):
            # Screen lid facing user (back visible)
            rect(l, 15, 31, 33, 39, SLATE_LIGHT)
            rect(l, 16, 32, 32, 38, SKY_LIGHT if i % 2 == 0 else VIOLET_LIGHT)
            # Tiny sparkle logo on laptop back
            px(l, 24, 35, WHITE)
            px(l, 23, 35, WHITE)
            px(l, 25, 35, WHITE)
            px(l, 24, 34, WHITE)
            px(l, 24, 36, WHITE)
            # Keyboard base
            rect(l, 13, 39, 35, 41, SLATE)
            rect(l, 14, 39, 34, 39, SLATE_LIGHT)
        draw_prop_with_outline(f, draw_lap)
        if i == 2:
            px(f, 36, 17, GOLD)
            px(f, 35, 18, GOLD)
            px(f, 37, 18, GOLD)
            px(f, 36, 19, GOLD)
        fs.append(f)
    results["work_laptop"] = save_strip("work_laptop", fs)

    # 8. drink_water (4 frames: glass lifted + happy gulp + heart)
    fs = []
    for i in range(4):
        f = new_canvas()
        draw_shadow(f, 24, 41, 10)
        drinking = i in (1, 2)
        draw_bloop_body(
            f, 24, 29 - (1 if i == 3 else 0), 12.0, 9.6,
            eye_mode="happy" if i >= 2 else "open",
            mouth_mode="gulp" if drinking else "smile",
            sprout_sway=1 if drinking else 0,
            arm_r=(10, -2 if drinking else 3)
        )
        # Water glass prop
        def draw_glass(l):
            gx, gy = (28, 25) if drinking else (33, 31)
            rect(l, gx, gy, gx + 6, gy + 8, SKY_LIGHT)
            rect(l, gx + 1, gy + (5 if i == 3 else 3), gx + 5, gy + 7, SKY)
            px(l, gx + 1, gy + 1, WHITE)
            px(l, gx + 1, gy + 2, WHITE)
        draw_prop_with_outline(f, draw_glass)
        # Happy heart / sparkle on finish
        if i == 3:
            for hx, hy in [(0, 0), (2, 0), (0, 1), (1, 1), (2, 1), (1, 2)]:
                px(f, 12 + hx, 14 + hy, CORAL)
            px(f, 36, 13, SKY_LIGHT)
        fs.append(f)
    results["drink_water"] = save_strip("drink_water", fs)

    # 9. water_nudge (4 frames: looks up + pulsing blue droplet)
    fs = []
    for i in range(4):
        f = new_canvas()
        hop = [0, -1.5, -2.0, -0.5][i]
        draw_shadow(f, 24, 41, 9.5 if hop < -1 else 10.2)
        draw_bloop_body(
            f, 24, 30 + hop, 12.0, 9.4,
            look_y=-1.2, eye_mode="open", mouth_mode="tiny_o",
            arm_r=(12, -4 + hop * 0.5), sprout_sway=1 if i % 2 == 0 else -1
        )
        # Floating droplet icon top-right
        def draw_drop(l):
            dy = 11 - (i % 2) * 2
            pts = [(0, -3), (0, -2), (-1, -1), (0, -1), (1, -1),
                   (-2, 0), (-1, 0), (0, 0), (1, 0), (2, 0),
                   (-2, 1), (-1, 1), (0, 1), (1, 1), (2, 1),
                   (-1, 2), (0, 2), (1, 2)]
            for dx, ddy in pts:
                px(l, 36 + dx, dy + ddy, SKY_LIGHT if dx < 0 and ddy <= 0 else SKY)
        draw_prop_with_outline(f, draw_drop)
        fs.append(f)
    results["water_nudge"] = save_strip("water_nudge", fs)

    # 10. breathe_guide (6 frames: calm expand -> hold -> exhale squash)
    fs = []
    scales = [(10.8, 8.8), (12.2, 9.8), (13.6, 10.8), (13.6, 10.8), (12.2, 9.8), (10.8, 8.8)]
    for i, (rx, ry) in enumerate(scales):
        f = new_canvas()
        # Calm glowing ring aura dots around Bloop
        aura_r = rx + 4 + (1 if i in (2, 3) else 0)
        for deg in range(0, 360, 45):
            rad = math.radians(deg + i * 15)
            ax = int(round(24 + math.cos(rad) * aura_r))
            ay = int(round(28 + math.sin(rad) * (ry + 3)))
            px(f, ax, ay, SKY_LIGHT if i in (1, 2, 3) else VIOLET_LIGHT)
        draw_shadow(f, 24, 41, rx * 0.85)
        draw_bloop_body(
            f, 24, 29, rx, ry,
            eye_mode="closed", mouth_mode="smile" if i in (2, 3) else "tiny_o",
            sprout_sway=0, sprout_droop=0.4 if i in (0, 5) else -0.4
        )
        fs.append(f)
    results["breathe_guide"] = save_strip("breathe_guide", fs)

    # 11. music_bop (4 frames: pixel headphones + head bop + floating eighth note)
    fs = []
    for i in range(4):
        f = new_canvas()
        bop = [0, 1.5, 0, 1.5][i]
        lx = [-1.5, 0, 1.5, 0][i]
        draw_shadow(f, 24, 41, 10.5)
        def draw_phones(b):
            # Headband arch
            for deg in range(200, 341, 8):
                rad = math.radians(deg)
                hx = int(round(24 + math.cos(rad) * 13.0))
                hy = int(round(27 + bop + math.sin(rad) * 11.0))
                rect(b, hx, hy, hx + 1, hy + 1, VIOLET)
            # Earcups
            rect(b, 9, 25 + bop, 12, 31 + bop, VIOLET_DARK)
            rect(b, 10, 26 + bop, 11, 30 + bop, VIOLET)
            rect(b, 36, 25 + bop, 39, 31 + bop, VIOLET_DARK)
            rect(b, 37, 26 + bop, 38, 30 + bop, VIOLET)
        draw_bloop_body(
            f, 24, 29 + bop, 12.2 - (0.3 if bop > 0 else 0), 9.6 - (0.6 if bop > 0 else 0),
            eye_mode="happy", mouth_mode="open_happy" if i in (0, 2) else "smile",
            look_x=lx, sprout_sway=lx, extra_body_fn=draw_phones
        )
        # Floating music note
        nx, ny = 37 + (1 if i % 2 == 0 else -1), 10 - i
        note_c = GOLD if i % 2 == 0 else CORAL
        rect(f, nx, ny, nx + 1, ny + 4, note_c)
        rect(f, nx - 2, ny + 3, nx, ny + 5, note_c)
        rect(f, nx, ny, nx + 3, ny + 1, note_c)
        fs.append(f)
    results["music_bop"] = save_strip("music_bop", fs)

    # 12. call_ring (4 frames: ringing handset + arcs)
    fs = []
    for i in range(4):
        f = new_canvas()
        shift = [-1, 1, -1, 1][i]
        draw_shadow(f, 24, 41, 10)
        draw_bloop_body(
            f, 24 + shift * 0.6, 29 - (i % 2), 11.8, 9.6,
            eye_mode="wide" if i % 2 == 0 else "happy", mouth_mode="open_happy",
            arm_r=(11, -1), sprout_sway=shift
        )
        def draw_phone(l):
            py = 25 + shift * 0.8
            rect(l, 34, py, 37, py + 7, GREEN_DOT)
            px(l, 35, py + 1, WHITE)
            px(l, 36, py + 5, WHITE)
        draw_prop_with_outline(f, draw_phone)
        # Ring vibration arcs
        if i % 2 == 0:
            for y in (19, 21, 23):
                px(f, 40 + (y == 21), y, GOLD)
            for y in (20, 22):
                px(f, 42, y, GOLD_LIGHT)
        fs.append(f)
    results["call_ring"] = save_strip("call_ring", fs)

    # 13. mail_peek (4 frames: cute envelope with violet wax heart)
    fs = []
    for i in range(4):
        f = new_canvas()
        draw_shadow(f, 24, 41, 10.5)
        draw_bloop_body(
            f, 24, 29, 12.0, 9.6,
            eye_mode="sparkle" if i == 2 else "open",
            look_x=1.0, mouth_mode="smile", arm_r=(10, 1)
        )
        def draw_env(l):
            ey = 20 - [0, 2, 3, 1][i]
            rect(l, 29, ey, 42, ey + 9, CREAM)
            # Envelope flap lines
            for k in range(7):
                px(l, 29 + k, ey + k * 0.7, SLATE_LIGHT)
                px(l, 42 - k, ey + k * 0.7, SLATE_LIGHT)
            rect(l, 34, ey + 3, 37, ey + 5, CORAL)
            px(l, 35, ey + 4, WHITE)
        draw_prop_with_outline(f, draw_env)
        fs.append(f)
    results["mail_peek"] = save_strip("mail_peek", fs)

    # 14. msg_wave (4 frames: waves stubby arm + pastel speech dot bubble)
    fs = []
    for i in range(4):
        f = new_canvas()
        draw_shadow(f, 24, 41, 10)
        wy = [-3, -6, -3, -6][i]
        draw_bloop_body(
            f, 24, 29, 12.0, 9.6, eye_mode="happy", mouth_mode="open_happy",
            arm_l=(-12, 3), arm_r=(12, wy), sprout_sway=[1, -1, 1, -1][i]
        )
        def draw_chat(l):
            by = 10 - (i % 2)
            rect(l, 30, by, 43, by + 7, WHITE)
            px(l, 32, by + 8, WHITE)
            px(l, 33, by + 8, WHITE)
            px(l, 32, by + 9, WHITE)
            # 3 typing dots
            for d, dx in enumerate((33, 36, 39)):
                dy_dot = -1 if d == (i % 3) else 0
                rect(l, dx, by + 3 + dy_dot, dx + 1, by + 4 + dy_dot, VIOLET)
        draw_prop_with_outline(f, draw_chat)
        fs.append(f)
    results["msg_wave"] = save_strip("msg_wave", fs)

    # 15. otp_sparkle (4 frames: golden pixel key + sparkle stars)
    fs = []
    for i in range(4):
        f = new_canvas()
        draw_shadow(f, 24, 41, 10)
        draw_bloop_body(
            f, 24, 29 - (i % 2), 12.0, 9.6, eye_mode="sparkle", mouth_mode="open_happy",
            arm_r=(11, 0)
        )
        def draw_key(l):
            ky = 15 - (i % 2)
            # Key head ring
            rect(l, 32, ky, 37, ky + 5, GOLD)
            rect(l, 34, ky + 2, 35, ky + 3, TRANSPARENT)
            # Key shaft
            rect(l, 34, ky + 6, 35, ky + 13, GOLD)
            rect(l, 36, ky + 10, 38, ky + 11, GOLD_DARK)
            rect(l, 36, ky + 13, 39, ky + 13, GOLD_DARK)
            px(l, 33, ky + 1, GOLD_LIGHT)
        draw_prop_with_outline(f, draw_key)
        # Twinkling stars
        if i % 2 == 0:
            px(f, 11, 14, GOLD_LIGHT)
            px(f, 10, 15, GOLD)
            px(f, 12, 15, GOLD)
            px(f, 11, 16, GOLD_LIGHT)
        else:
            px(f, 13, 18, WHITE)
        fs.append(f)
    results["otp_sparkle"] = save_strip("otp_sparkle", fs)

    # 16. charge_zap (4 frames: energized wiggle + yellow bolt)
    fs = []
    for i in range(4):
        f = new_canvas()
        wx = [-1, 1, -1, 1][i]
        draw_shadow(f, 24, 41, 10.5)
        draw_bloop_body(
            f, 24 + wx, 29, 12.2, 9.4,
            eye_mode="happy" if i % 2 == 0 else "sparkle",
            mouth_mode="open_happy", sprout_sway=wx * 2
        )
        def draw_bolt(l):
            by = 8 + (i % 2)
            pts = [
                (25, by), (24, by + 1), (23, by + 2), (22, by + 3), (23, by + 3),
                (24, by + 3), (25, by + 3), (26, by + 3), (24, by + 4),
                (23, by + 5), (22, by + 6), (21, by + 7),
            ]
            for bx, bby in pts:
                px(l, bx + 13, bby + 5, GOLD_LIGHT if bby < by + 3 else GOLD)
                px(l, bx + 14, bby + 5, GOLD)
        draw_prop_with_outline(f, draw_bolt)
        fs.append(f)
    results["charge_zap"] = save_strip("charge_zap", fs)

    # 17. focus_celebrate (5 frames: crouch -> high jump -> confetti -> landing squash)
    fs = []
    poses = [
        (31.5, 13.4, 8.2, "happy", 0),
        (22.0, 10.8, 11.2, "sparkle", 0),
        (19.0, 11.2, 10.6, "heart", 1),
        (24.0, 11.6, 10.0, "happy", 1),
        (31.0, 13.2, 8.4, "happy", 0),
    ]
    for i, (cy, rx, ry, em, conf) in enumerate(poses):
        f = new_canvas()
        draw_shadow(f, 24, 41, max(5.5, 11 - (30 - cy) * 0.45))
        draw_bloop_body(
            f, 24, cy, rx, ry,
            foot_l=(17, min(40, cy + ry + 1.5)), foot_r=(31, min(40, cy + ry + 1.5)),
            eye_mode=em, mouth_mode="open_happy",
            arm_l=(-12, -4 if cy < 25 else 2), arm_r=(12, -4 if cy < 25 else 2),
            sprout_sway=-1 if i % 2 == 0 else 1
        )
        if conf:
            dots = [(8, 11, CORAL), (12, 7, GOLD), (35, 8, SKY), (39, 13, VIOLET),
                    (6, 20, GOLD_LIGHT), (41, 21, CORAL)]
            for dx, dy, dc in dots:
                rect(f, dx, dy + (i - 2), dx + 1, dy + 1 + (i - 2), dc)
        fs.append(f)
    results["focus_celebrate"] = save_strip("focus_celebrate", fs)

    # 18. rain_umbrella (4 frames: pastel lavender umbrella + rain streaks)
    fs = []
    for i in range(4):
        f = new_canvas()
        draw_shadow(f, 24, 41, 10.5)
        draw_bloop_body(
            f, 24, 30, 11.8, 9.2,
            eye_mode="open", mouth_mode="smile", arm_r=(10, -2),
            hide_sprout=False, sprout_droop=0.8
        )
        def draw_umb(l):
            # Umbrella pole
            for y in range(16, 30):
                px(l, 33, y, WOOD_DARK)
            # Rounded dome canopy above Bloop
            for y in range(8, 17):
                dy = (16 - y) / 8.0
                hw = int(round(math.sqrt(max(0.0, 1.0 - (dy * 0.85) ** 2)) * 16))
                for x in range(24 - hw, 24 + hw + 1):
                    c = VIOLET_LIGHT if y < 12 else VIOLET
                    if (x // 6) % 2 == 0:
                        c = LAVENDER if y < 13 else VIOLET
                    px(l, x, y, c)
            # Tip
            px(l, 24, 6, GOLD)
            px(l, 24, 7, GOLD)
        draw_prop_with_outline(f, draw_umb)
        # Diagonal falling rain droplets
        for r_i in range(6):
            rx = (r_i * 9 + i * 3) % 44 + 2
            ry = (r_i * 11 + i * 7) % 38 + 2
            if ry > 17 or abs(rx - 24) > 17:
                px(f, rx, ry, SKY_LIGHT)
                px(f, rx - 1, ry + 1, SKY)
        fs.append(f)
    results["rain_umbrella"] = save_strip("rain_umbrella", fs)

    # 19. drag_dangle (4 frames: startled wide eyes, kicking stubby legs!)
    fs = []
    for i in range(4):
        f = new_canvas()
        sway = [-2, 0, 2, 0][i]
        fl = (18 + sway * 0.6, 37)
        fr = (30 + sway * 0.6, 36)
        draw_bloop_body(
            f, 24, 26, 10.6, 11.4, foot_l=fl, foot_r=fr,
            eye_mode="wide", mouth_mode="tiny_o", tilt_feet=True,
            arm_l=(-11, -3), arm_r=(11, -3), sprout_sway=-sway
        )
        fs.append(f)
    results["drag_dangle"] = save_strip("drag_dangle", fs)

    # 20. fall_squash (4 frames: vertical stretch -> pancake squash -> bounce -> settle)
    fs = []
    seq = [
        (22.0, 9.8, 12.2, "wide", "tiny_o"),
        (33.5, 14.8, 6.8, "happy", "flat"),
        (27.5, 11.2, 10.6, "open", "smile"),
        (29.0, 12.0, 9.8, "open", "smile"),
    ]
    for cy, rx, ry, em, mm in seq:
        f = new_canvas()
        draw_shadow(f, 24, 41, max(7, rx * 0.88))
        draw_bloop_body(
            f, 24, cy, rx, ry,
            foot_l=(16, min(40, cy + ry + 1)), foot_r=(32, min(40, cy + ry + 1)),
            eye_mode=em, mouth_mode=mm, sprout_droop=0.8 if rx > 13 else 0
        )
        fs.append(f)
    results["fall_squash"] = save_strip("fall_squash", fs)

    return results


# ==================== SEASONAL TREES (40x48) ====================

def make_trees():
    palettes = {
        "spring": ((255, 186, 214, 255), (244, 140, 186, 255), (255, 224, 236, 255)),
        "summer": ((112, 206, 118, 255), (68, 162, 86, 255), (168, 236, 144, 255)),
        "autumn": ((248, 152, 72, 255), (212, 96, 48, 255), (255, 208, 106, 255)),
        "winter": None,
    }
    for season, pal in palettes.items():
        img = new_canvas(40, 48)
        layer = new_canvas(40, 48)
        # Trunk & roots
        rect(layer, 17, 26, 22, 43, WOOD)
        rect(layer, 18, 26, 19, 43, (200, 144, 102, 255))
        rect(layer, 21, 27, 22, 43, WOOD_DARK)
        rect(layer, 14, 42, 25, 43, WOOD_DARK)

        if pal is not None:
            main_c, dark_c, hi_c = pal
            for cx, cy, rx, ry in [(20, 19, 12, 9), (12, 24, 7, 6), (28, 24, 7, 6), (20, 12, 8, 6)]:
                ellipse_fill(layer, cx, cy, rx, ry, dark_c)
            for cx, cy, rx, ry in [(19, 17, 10.5, 7.5), (12, 22, 5.5, 4.5), (27, 22, 5.5, 4.5), (19, 11, 6.5, 4.8)]:
                ellipse_fill(layer, cx, cy, rx, ry, main_c)
            for hx, hy in [(15, 11), (16, 10), (17, 10), (12, 16), (13, 15), (22, 12), (24, 18), (9, 21)]:
                px(layer, hx, hy, hi_c)
        else:
            # Bare winter branches + snow cap + tiny red cardinal (nod to Leaf!)
            branches = [
                [(19, 26), (14, 21), (10, 17), (7, 15)],
                [(14, 21), (13, 16), (12, 12)],
                [(21, 26), (27, 20), (31, 16), (34, 13)],
                [(27, 20), (28, 15), (30, 11)],
                [(20, 24), (20, 16), (18, 11)],
                [(20, 19), (23, 14)],
            ]
            for br in branches:
                for i in range(len(br) - 1):
                    x0, y0 = br[i]
                    x1, y1 = br[i + 1]
                    steps = max(abs(x1 - x0), abs(y1 - y0))
                    for s in range(steps + 1):
                        bx = int(round(x0 + (x1 - x0) * s / max(1, steps)))
                        by = int(round(y0 + (y1 - y0) * s / max(1, steps)))
                        rect(layer, bx, by, bx + 1, by + 1, WOOD_DARK)
                        if by < 23 and s % 2 == 0:
                            px(layer, bx, by - 1, WHITE)
            # Tiny red cardinal sitting on right branch!
            ellipse_fill(layer, 29, 17, 2.2, 1.8, CORAL_DARK)
            ellipse_fill(layer, 29, 16.5, 1.8, 1.4, CORAL)
            px(layer, 31, 17, GOLD)  # beak
            px(f := layer, 30, 16, EYE)
            px(layer, 27, 18, CORAL_DARK)  # tail

        add_outline(layer, OUTLINE)
        composite_layer(img, layer)
        img.save(SPRITES_OUT / f"tree_{season}.png", "PNG", optimize=True)


# ==================== FOCUS GARDEN FLOWERS (24x24) ====================

def make_flowers():
    def base_flower(stem_h=8):
        img = new_canvas(24, 24)
        layer = new_canvas(24, 24)
        rect(layer, 11, 21 - stem_h, 12, 21, LEAF_STEM)
        draw_leaf(layer, 10, 18, dir_x=-1, scale=0.75)
        draw_leaf(layer, 13, 19, dir_x=1, scale=0.7)
        return img, layer

    specs = {
        "sprout": None,
        "daisy": (WHITE, GOLD),
        "tulip": (CORAL, (255, 178, 188, 255)),
        "lavender": (VIOLET, VIOLET_LIGHT),
        "sunflower": (GOLD, WOOD_DARK),
        "sakura": ((255, 190, 214, 255), GOLD_LIGHT),
        "moonflower": (SKY_LIGHT, GOLD_LIGHT),
    }
    for name, colors in specs.items():
        img, layer = base_flower(6 if name == "sprout" else 10)
        if name == "sprout":
            draw_leaf(layer, 10, 14, dir_x=-1, scale=0.9)
            draw_leaf(layer, 13, 14, dir_x=1, scale=0.9)
        elif name == "tulip":
            ellipse_fill(layer, 11.5, 9, 4.2, 4.5, colors[0])
            rect(layer, 9, 5, 10, 7, colors[1])
            rect(layer, 13, 5, 14, 7, colors[1])
            px(layer, 11, 6, colors[1])
        elif name == "lavender":
            for y in range(4, 13, 2):
                ellipse_fill(layer, 11.5, y, 2.5 if y > 5 else 1.8, 1.5, colors[0] if y % 4 == 0 else colors[1])
        else:
            petal, center = colors
            for ox, oy in ((0, -4), (0, 4), (-4, 0), (4, 0), (-3, -3), (3, -3), (-3, 3), (3, 3)):
                ellipse_fill(layer, 11.5 + ox, 9 + oy, 2.2, 2.2, petal)
            ellipse_fill(layer, 11.5, 9, 2.4, 2.4, center)
        add_outline(layer, OUTLINE)
        composite_layer(img, layer)
        img.save(SPRITES_OUT / f"flower_{name}.png", "PNG", optimize=True)


# ==================== LAYERED HATS / ACCESSORIES (48x48) ====================

def make_hats():
    hats = ["beanie", "wizard", "glasses", "scarf", "flower", "crown", "headphones"]
    for h in hats:
        img = new_canvas(48, 48)
        layer = new_canvas(48, 48)
        if h == "beanie":
            ellipse_fill(layer, 24, 19, 9.5, 5.2, CORAL)
            rect(layer, 14, 19, 34, 21, CORAL_DARK)
            rect(layer, 15, 20, 33, 20, (255, 180, 190, 255))
            ellipse_fill(layer, 24, 12, 2.4, 2.4, CREAM)
        elif h == "wizard":
            ellipse_fill(layer, 24, 20, 12.5, 2.3, VIOLET_DARK)
            for y in range(9, 20):
                hw = int(round((y - 8) * 0.72))
                rect(layer, 24 - hw, y, 24 + hw, y, VIOLET if y < 17 else VIOLET_DARK)
            px(layer, 24, 14, GOLD)
            px(layer, 23, 15, GOLD)
            px(layer, 25, 15, GOLD)
            px(layer, 24, 16, GOLD)
        elif h == "glasses":
            rect(layer, 16, 28, 21, 32, SKY_LIGHT)
            rect(layer, 27, 28, 32, 32, SKY_LIGHT)
            rect(layer, 22, 29, 26, 29, GOLD_DARK)
            add_outline(layer, OUTLINE)
            layer.save(SPRITES_OUT / f"hat_{h}.png", "PNG", optimize=True)
            continue
        elif h == "scarf":
            rect(layer, 13, 34, 35, 37, CORAL)
            rect(layer, 14, 35, 34, 35, CREAM)
            rect(layer, 27, 37, 31, 42, CORAL_DARK)
            rect(layer, 28, 38, 30, 39, CREAM)
        elif h == "flower":
            for ox, oy in ((0, -2.5), (0, 2.5), (-2.5, 0), (2.5, 0)):
                ellipse_fill(layer, 16 + ox, 20 + oy, 1.8, 1.8, (255, 190, 214, 255))
            ellipse_fill(layer, 16, 20, 1.4, 1.4, GOLD)
        elif h == "crown":
            rect(layer, 17, 17, 31, 21, GOLD)
            for px_x in (17, 23, 29):
                rect(layer, px_x, 13, px_x + 2, 17, GOLD_LIGHT)
            px(layer, 24, 19, CORAL)
            px(layer, 19, 19, SKY)
            px(layer, 29, 19, SKY)
        elif h == "headphones":
            for deg in range(195, 346, 8):
                rad = math.radians(deg)
                hx = int(round(24 + math.cos(rad) * 13.0))
                hy = int(round(27 + math.sin(rad) * 11.0))
                rect(layer, hx, hy, hx + 1, hy + 1, VIOLET)
            rect(layer, 9, 25, 12, 31, VIOLET_DARK)
            rect(layer, 36, 25, 39, 31, VIOLET_DARK)
        add_outline(layer, OUTLINE)
        composite_layer(img, layer)
        img.save(SPRITES_OUT / f"hat_{h}.png", "PNG", optimize=True)


# ==================== BRAND LOGO & ADAPTIVE LAUNCHER ICONS ====================

def make_logos():
    size = 512
    # Background with soft OLED night gradient + cozy glow
    bg = Image.new("RGBA", (size, size), (14, 18, 30, 255))
    d = ImageDraw.Draw(bg)
    glow = Image.new("RGBA", (size, size), TRANSPARENT)
    gd = ImageDraw.Draw(glow)
    gd.ellipse((76, 88, 436, 448), fill=(93, 56, 253, 88))
    gd.ellipse((128, 150, 384, 406), fill=(76, 224, 179, 80))
    glow = glow.filter(ImageFilter.GaussianBlur(48))
    bg.alpha_composite(glow)

    # Subtle dynamic-island pill cradle behind Bloop (composited for true alpha border!)
    pill_layer = Image.new("RGBA", (size, size), TRANSPARENT)
    pd = ImageDraw.Draw(pill_layer)
    pd.rounded_rectangle((78, 72, 434, 152), radius=40, fill=(6, 7, 10, 248), outline=(255, 255, 255, 44), width=3)
    pd.ellipse((114, 100, 138, 124), fill=(140, 242, 196, 255))
    pd.rounded_rectangle((334, 104, 398, 120), radius=8, fill=(143, 117, 255, 235))
    bg.alpha_composite(pill_layer)

    # Draw crisp upscaled Bloop mascot peeking out happily
    mascot = new_canvas(48, 48)
    draw_bloop_body(
        mascot, 24, 28, 12.6, 10.2,
        eye_mode="open", mouth_mode="open_happy",
        sprout_sway=1, arm_l=(-12, 1), arm_r=(12, -2)
    )
    # Sparkles
    for sx, sy, c in ((7, 15, GOLD_LIGHT), (41, 13, SKY_LIGHT), (42, 27, VIOLET_LIGHT)):
        px(mascot, sx, sy, c)
        px(mascot, sx - 1, sy, c)
        px(mascot, sx + 1, sy, c)
        px(mascot, sx, sy - 1, c)
        px(mascot, sx, sy + 1, c)

    mascot_big = mascot.resize((352, 352), Image.Resampling.NEAREST)
    fg = Image.new("RGBA", (size, size), TRANSPARENT)
    fg.alpha_composite(mascot_big, (80, 118))

    full = bg.copy()
    full.alpha_composite(fg)
    full.save(SPRITES_OUT / "bloop_logo.png", "PNG", optimize=True)

    # Adaptive icon foreground (432x432, safe zone centered at 216,216)
    af = Image.new("RGBA", (432, 432), TRANSPARENT)
    af_mascot = mascot.resize((256, 256), Image.Resampling.NEAREST)
    af.alpha_composite(af_mascot, (88, 98))
    (APP_RES / "drawable-nodpi").mkdir(parents=True, exist_ok=True)
    af.save(APP_RES / "drawable-nodpi" / "ic_launcher_foreground_art.png", "PNG", optimize=True)

    # Legacy & round mipmap icons
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for dens, px_sz in densities.items():
        mdir = APP_RES / f"mipmap-{dens}"
        mdir.mkdir(parents=True, exist_ok=True)
        # Squircle mask
        mask_sq = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask_sq).rounded_rectangle((0, 0, size - 1, size - 1), radius=116, fill=255)
        sq = Image.new("RGBA", (size, size), TRANSPARENT)
        sq.paste(full, (0, 0), mask_sq)
        sq.resize((px_sz, px_sz), Image.Resampling.LANCZOS).save(mdir / "ic_launcher.png", "PNG", optimize=True)
        # Round mask
        mask_rd = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask_rd).ellipse((0, 0, size - 1, size - 1), fill=255)
        rd = Image.new("RGBA", (size, size), TRANSPARENT)
        rd.paste(full, (0, 0), mask_rd)
        rd.resize((px_sz, px_sz), Image.Resampling.LANCZOS).save(mdir / "ic_launcher_round.png", "PNG", optimize=True)

    return full


# ==================== COZY TINY WAV SFX ====================

def write_wav(path, samples, sr=22050):
    with wave.open(str(path), "w") as wf:
        wf.setnchannels(1)
        wf.setsampwidth(2)
        wf.setframerate(sr)
        frames = bytearray()
        for s in samples:
            v = int(max(-1.0, min(1.0, s)) * 32767)
            frames.extend(struct.pack("<h", v))
        wf.writeframes(bytes(frames))


def make_sfx():
    SFX_OUT.mkdir(parents=True, exist_ok=True)
    sr = 22050
    # 1. whisper-soft warm wooden marimba bloop (very gentle, never harsh)
    n = int(sr * 0.12)
    s1 = [
        math.sin(2 * math.pi * (310 + 180 * (i / n) ** 0.85) * (i / sr))
        * (math.sin(math.pi * i / n) ** 1.8) * 0.14
        for i in range(n)
    ]
    write_wav(SFX_OUT / "sfx_bloop.wav", s1, sr)

    # 2. gentle soft droplet
    n = int(sr * 0.16)
    s2 = [
        math.sin(2 * math.pi * (460 + 260 * min(1.0, (i / sr) / 0.10)) * (i / sr))
        * (math.sin(math.pi * i / n) ** 2.0) * 0.13
        for i in range(n)
    ]
    write_wav(SFX_OUT / "sfx_water.wav", s2, sr)

    # 3. soft warm bell chime (C5 + G5, airy decay)
    n = int(sr * 0.42)
    s3 = []
    for i in range(n):
        t = i / sr
        env = math.exp(-t * 9.5) * min(1.0, t / 0.015) * 0.11
        v = math.sin(2 * math.pi * 523.25 * t) * env
        if t > 0.08:
            t2 = t - 0.08
            v += math.sin(2 * math.pi * 783.99 * t2) * math.exp(-t2 * 9.0) * min(1.0, t2 / 0.015) * 0.09
        s3.append(v)
    write_wav(SFX_OUT / "sfx_bloom.wav", s3, sr)

    # 4. tiny muted cushion tap
    n = int(sr * 0.05)
    s4 = [
        math.sin(2 * math.pi * (420 - 120 * (i / n)) * (i / sr))
        * (math.sin(math.pi * i / n) ** 2.0) * 0.10
        for i in range(n)
    ]
    write_wav(SFX_OUT / "sfx_snap.wav", s4, sr)


# ==================== CONTACT PREVIEW SHEET ====================

def make_preview(states, logo, out_path):
    scale = 2
    cell = 48 * scale + 12
    cols = 5
    rows = 4 + 2  # 20 states + bottom row for trees/flowers/hats/logo
    sheet = Image.new("RGBA", (cols * cell + 20, rows * cell + 30), (244, 240, 232, 255))
    d = ImageDraw.Draw(sheet)

    for idx, (name, (path, nframes)) in enumerate(states.items()):
        r, c = divmod(idx, cols)
        x = 10 + c * cell
        y = 10 + r * cell
        d.rounded_rectangle((x, y, x + cell - 6, y + cell - 6), radius=10, fill=(255, 253, 248, 255), outline=(224, 218, 208, 255))
        strip = Image.open(path)
        mid = strip.crop((min(1, nframes - 1) * 48, 0, (min(1, nframes - 1) + 1) * 48, 48))
        mid_big = mid.resize((48 * scale, 48 * scale), Image.Resampling.NEAREST)
        sheet.alpha_composite(mid_big, (x + 3, y - 2))
        d.text((x + 6, y + cell - 20), f"{name} ({nframes}f)", fill=(40, 35, 60, 255))

    # Row 5: Seasonal trees + logo
    by = 10 + 4 * cell
    for i, s in enumerate(("spring", "summer", "autumn", "winter")):
        t = Image.open(SPRITES_OUT / f"tree_{s}.png").resize((80, 96), Image.Resampling.NEAREST)
        sheet.alpha_composite(t, (20 + i * 106, by + 2))
        d.text((28 + i * 106, by + 98), s, fill=(40, 35, 60, 255))
    sheet.alpha_composite(logo.resize((96, 96), Image.Resampling.LANCZOS), (20 + 4 * 106, by + 4))

    # Row 6: Flowers + Hats preview
    by2 = 10 + 5 * cell
    for i, fl in enumerate(("sprout", "daisy", "tulip", "lavender", "sunflower", "sakura", "moonflower")):
        im = Image.open(SPRITES_OUT / f"flower_{fl}.png").resize((48, 48), Image.Resampling.NEAREST)
        sheet.alpha_composite(im, (20 + i * 68, by2 + 10))
        d.text((16 + i * 68, by2 + 64), fl[:7], fill=(40, 35, 60, 255))

    sheet.save(out_path, "PNG", optimize=True)


def main():
    SPRITES_OUT.mkdir(parents=True, exist_ok=True)
    states = make_states()
    make_trees()
    make_flowers()
    make_hats()
    logo = make_logos()
    make_sfx()
    preview_out = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "tools" / "preview_sheet.png"
    preview_out.parent.mkdir(parents=True, exist_ok=True)
    make_preview(states, logo, preview_out)
    print(f"Generated {len(states)} sprite sheets, 4 trees, 7 flowers, 7 hats, logo/mipmaps, 4 SFX.")
    print(f"Preview: {preview_out}")


if __name__ == "__main__":
    main()
