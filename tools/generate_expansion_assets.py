"""Reproducible expansion pack generator for Bloop.

Adds on top of tools/generate_assets.py:
  - 8 new multi-frame 48x48 Bloop animations (28 total!)
  - 8 crisp pixel FX particles (heart, sparkle, star, note, droplet, zzz, petal, confetti)
  - 16 crisp 24x24 pixel UI icons (nav + Deck categories + action icons)
  - 6 living sanctuary diorama props (mug, lantern, mushroom, cushion, birdhouse, mailbox)
  - Preview contact sheet for visual QC
"""
import math
import sys
from pathlib import Path
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parent))
import generate_assets as ga  # noqa: E402

SPRITES_OUT = ga.SPRITES_OUT
OUTLINE = ga.OUTLINE
WHITE = ga.WHITE
CREAM = ga.CREAM
GOLD = ga.GOLD
GOLD_LIGHT = ga.GOLD_LIGHT
GOLD_DARK = ga.GOLD_DARK
SKY = ga.SKY
SKY_LIGHT = ga.SKY_LIGHT
SKY_DARK = ga.SKY_DARK
VIOLET = ga.VIOLET
VIOLET_DARK = ga.VIOLET_DARK
VIOLET_LIGHT = ga.VIOLET_LIGHT
CORAL = ga.CORAL
CORAL_DARK = ga.CORAL_DARK
PEACH = ga.PEACH
LAVENDER = ga.LAVENDER
WOOD = ga.WOOD
WOOD_DARK = ga.WOOD_DARK
LEAF_LIGHT = ga.LEAF_LIGHT
LEAF_DARK = ga.LEAF_DARK
LEAF_STEM = ga.LEAF_STEM
BASE = ga.BASE
SHADE = ga.SHADE
GREEN_DOT = ga.GREEN_DOT
SLATE = ga.SLATE
TRANSPARENT = ga.TRANSPARENT


def make_extra_states():
    out = {}

    # 21. happy_jump (5 frames: joyous tap reaction with floating hearts!)
    fs = []
    seq = [
        (31.5, 13.4, 8.2, "happy", "open_happy", 0),
        (22.5, 10.8, 11.2, "heart", "open_happy", 1),
        (19.5, 11.4, 10.4, "heart", "open_happy", 2),
        (25.0, 11.6, 10.0, "happy", "smile", 1),
        (30.5, 13.0, 8.6, "happy", "smile", 0),
    ]
    for i, (cy, rx, ry, em, mm, h_lvl) in enumerate(seq):
        f = ga.new_canvas()
        ga.draw_shadow(f, 24, 41, max(5.5, 11 - (30 - cy) * 0.45))
        ga.draw_bloop_body(
            f, 24, cy, rx, ry,
            foot_l=(17, min(40, cy + ry + 1.4)), foot_r=(31, min(40, cy + ry + 1.4)),
            eye_mode=em, mouth_mode=mm,
            arm_l=(-12, -4 if cy < 25 else 2), arm_r=(12, -4 if cy < 25 else 2),
            sprout_sway=1 if i % 2 else -1
        )
        if h_lvl > 0:
            for ox, oy in ((11, 13 - h_lvl), (33, 11 - h_lvl)):
                for hx, hy in [(0, 0), (2, 0), (0, 1), (1, 1), (2, 1), (1, 2)]:
                    ga.px(f, ox + hx, oy + hy, CORAL)
            ga.px(f, 24 + (i - 2) * 5, 7, GOLD_LIGHT)
        fs.append(f)
    out["happy_jump"] = ga.save_strip("happy_jump", fs)

    # 22. shy_peek (4 frames: lowers down, hides behind leaves, blushing!)
    fs = []
    for i in range(4):
        f = ga.new_canvas()
        ga.draw_shadow(f, 24, 41, 10.5)
        dip = [0, 1.5, 2.2, 1.5][i]
        ga.draw_bloop_body(
            f, 24, 30.5 + dip, 12.2, 8.8 - dip * 0.3,
            eye_mode="open" if i in (0, 3) else "half",
            mouth_mode="tiny_o" if i == 2 else "smile",
            look_x=-1.5 if i < 2 else 1.5, sprout_droop=2.4 + dip * 0.4, sprout_sway=0
        )
        # Extra blushing dots
        ga.rect(f, 15, 31 + dip, 17, 31 + dip, CORAL)
        ga.rect(f, 31, 31 + dip, 33, 31 + dip, CORAL)
        fs.append(f)
    out["shy_peek"] = ga.save_strip("shy_peek", fs)

    # 23. yawn_stretch (4 frames: morning arms up + big cozy yawn!)
    fs = []
    for i in range(4):
        f = ga.new_canvas()
        ga.draw_shadow(f, 24, 41, 9.8)
        tall = [0, 1.2, 1.8, 0.6][i]
        ga.draw_bloop_body(
            f, 24, 29 - tall, 11.4 - tall * 0.4, 9.6 + tall,
            eye_mode="closed" if i in (1, 2) else "half",
            mouth_mode="open_happy" if i in (1, 2) else "tiny_o",
            arm_l=(-10, -5 - tall * 2), arm_r=(10, -5 - tall * 2),
            sprout_sway=-1 if i == 1 else 1
        )
        if i in (1, 2):
            ga.px(f, 37, 13, GOLD_LIGHT)
            ga.px(f, 36, 14, GOLD)
            ga.px(f, 38, 14, GOLD)
            ga.px(f, 37, 15, GOLD_LIGHT)
        fs.append(f)
    out["yawn_stretch"] = ga.save_strip("yawn_stretch", fs)

    # 24. tea_sip (4 frames: cozy evening mug with rising steam!)
    fs = []
    for i in range(4):
        f = ga.new_canvas()
        ga.draw_shadow(f, 24, 41, 10.5)
        sip = i in (1, 2)
        ga.draw_bloop_body(
            f, 24, 29 + (0.6 if sip else 0), 12.2, 9.4,
            eye_mode="closed" if sip else "happy",
            mouth_mode="tiny_o" if sip else "smile",
            arm_l=(-9, 3), arm_r=(9, 2 if sip else 4),
            sprout_droop=0.4
        )
        def draw_mug(l):
            my = 29 if sip else 33
            ga.rect(l, 29, my, 36, my + 7, CREAM)
            ga.rect(l, 30, my + 2, 35, my + 3, PEACH)
            ga.rect(l, 37, my + 2, 38, my + 5, CREAM)
        ga.draw_prop_with_outline(f, draw_mug)
        sy = 24 - (i % 4)
        ga.px(f, 31, sy, WHITE)
        ga.px(f, 34, sy - 2, (255, 255, 255, 180))
        fs.append(f)
    out["tea_sip"] = ga.save_strip("tea_sip", fs)

    # 25. read_book (4 frames: holds cozy violet book, flips page!)
    fs = []
    for i in range(4):
        f = ga.new_canvas()
        ga.draw_shadow(f, 24, 41, 11)
        ga.draw_bloop_body(
            f, 24, 27, 11.8, 9.2,
            eye_mode="focus", mouth_mode="smile", look_y=1.2,
            look_x=-1 if i < 2 else 1,
            arm_l=(-10, 4), arm_r=(10, 4)
        )
        def draw_book(l):
            ga.rect(l, 15, 33, 33, 41, VIOLET)
            ga.rect(l, 16, 34, 23, 40, CREAM)
            ga.rect(l, 25, 34, 32, 40, CREAM)
            ga.rect(l, 24, 34, 24, 40, VIOLET_DARK)
            # Text lines
            for y in (36, 38):
                ga.rect(l, 18, y, 22, y, SLATE)
                ga.rect(l, 26, y, 30, y, SLATE)
            if i == 2:
                ga.rect(l, 23, 32, 26, 39, WHITE)
        ga.draw_prop_with_outline(f, draw_book)
        fs.append(f)
    out["read_book"] = ga.save_strip("read_book", fs)

    # 26. sparkle_wave (4 frames: friendly greeting wave + sparkles)
    fs = []
    for i in range(4):
        f = ga.new_canvas()
        ga.draw_shadow(f, 24, 41, 10)
        wy = [-4, -7, -4, -7][i]
        ga.draw_bloop_body(
            f, 24, 29 - (i % 2), 12.0, 9.6,
            eye_mode="happy", mouth_mode="open_happy",
            arm_l=(-12, 3), arm_r=(12, wy),
            sprout_sway=[1, -1, 1, -1][i]
        )
        for sx, sy, c in ((10, 14 + (i % 2), GOLD_LIGHT), (38, 12 - (i % 2), SKY_LIGHT)):
            ga.px(f, sx, sy, c)
            ga.px(f, sx - 1, sy, c)
            ga.px(f, sx + 1, sy, c)
            ga.px(f, sx, sy - 1, c)
            ga.px(f, sx, sy + 1, c)
        fs.append(f)
    out["sparkle_wave"] = ga.save_strip("sparkle_wave", fs)

    # 27. battery_low (4 frames: sleepy droopy Bloop + blinking red battery icon)
    fs = []
    for i in range(4):
        f = ga.new_canvas()
        ga.draw_shadow(f, 24, 41, 11)
        ga.draw_bloop_body(
            f, 24, 31 + (i % 2) * 0.6, 12.6, 8.2,
            eye_mode="closed", mouth_mode="flat",
            sprout_droop=3.0, sprout_sway=-1
        )
        if i % 2 == 0:
            def draw_bat(l):
                ga.rect(l, 31, 11, 41, 17, CREAM)
                ga.rect(l, 42, 13, 43, 15, CREAM)
                ga.rect(l, 32, 12, 34, 16, CORAL)
            ga.draw_prop_with_outline(f, draw_bat)
        fs.append(f)
    out["battery_low"] = ga.save_strip("battery_low", fs)

    # 28. dance_party (4 frames: energetic side-to-side groove + pastel sparkles)
    fs = []
    for i in range(4):
        f = ga.new_canvas()
        sx = [-2, 0, 2, 0][i]
        sy = [0, -2, 0, -2][i]
        ga.draw_shadow(f, 24 + sx * 0.5, 41, 9.8 if sy < 0 else 10.8)
        ga.draw_bloop_body(
            f, 24 + sx, 29 + sy, 11.8, 9.6,
            eye_mode="sparkle" if i % 2 else "happy",
            mouth_mode="open_happy",
            arm_l=(-12, -4 if i % 2 == 0 else 3),
            arm_r=(12, 3 if i % 2 == 0 else -4),
            sprout_sway=sx
        )
        for px_x, px_y, c in ((8, 12 + (i % 3) * 2, CORAL), (39, 14 - (i % 2) * 2, GOLD), (22 + sx * 3, 7, VIOLET_LIGHT)):
            ga.rect(f, px_x, px_y, px_x + 1, px_y + 1, c)
        fs.append(f)
    out["dance_party"] = ga.save_strip("dance_party", fs)

    return out


def make_particles():
    def save(name, fn):
        img = ga.new_canvas(16, 16)
        fn(img)
        img.save(SPRITES_OUT / f"fx_{name}.png", "PNG", optimize=True)

    save("heart", lambda im: [
        ga.px(im, x, y, CORAL if (x + y) % 3 else (255, 178, 192, 255))
        for x, y in [(5, 4), (6, 4), (9, 4), (10, 4),
                     (4, 5), (5, 5), (6, 5), (7, 5), (8, 5), (9, 5), (10, 5), (11, 5),
                     (4, 6), (5, 6), (6, 6), (7, 6), (8, 6), (9, 6), (10, 6), (11, 6),
                     (5, 7), (6, 7), (7, 7), (8, 7), (9, 7), (10, 7),
                     (6, 8), (7, 8), (8, 8), (9, 8), (7, 9), (8, 9)]
    ])
    def draw_sp(im, c1, c2):
        for dx in range(-4, 5):
            ga.px(im, 8 + dx, 8, c1 if abs(dx) > 1 else c2)
        for dy in range(-4, 5):
            ga.px(im, 8, 8 + dy, c1 if abs(dy) > 1 else c2)
        ga.px(im, 7, 7, c2); ga.px(im, 9, 7, c2); ga.px(im, 7, 9, c2); ga.px(im, 9, 9, c2)
    save("sparkle", lambda im: draw_sp(im, GOLD, WHITE))
    save("star", lambda im: draw_sp(im, GOLD_LIGHT, GOLD))
    save("note", lambda im: (
        ga.rect(im, 7, 3, 8, 11, VIOLET),
        ga.ellipse_fill(im, 5.5, 11.5, 2.5, 2, VIOLET),
        ga.rect(im, 7, 3, 12, 5, VIOLET_LIGHT)
    ))
    save("droplet", lambda im: (
        ga.ellipse_fill(im, 8, 9.5, 3.8, 4.2, SKY),
        ga.rect(im, 7, 4, 9, 6, SKY),
        ga.px(im, 8, 3, SKY_LIGHT),
        ga.px(im, 6, 8, WHITE), ga.px(im, 6, 9, SKY_LIGHT)
    ))
    save("zzz", lambda im: (
        ga.rect(im, 4, 4, 11, 5, LAVENDER),
        ga.rect(im, 8, 6, 10, 7, LAVENDER),
        ga.rect(im, 6, 8, 8, 9, LAVENDER),
        ga.rect(im, 4, 10, 11, 11, LAVENDER)
    ))
    save("petal", lambda im: (
        ga.ellipse_fill(im, 8, 8, 3.5, 2.2, (255, 190, 214, 255)),
        ga.px(im, 6, 7, WHITE)
    ))
    save("confetti", lambda im: (
        ga.rect(im, 5, 5, 9, 9, GOLD),
        ga.rect(im, 6, 6, 8, 8, GOLD_LIGHT)
    ))


def make_pixel_icons():
    """Crisp 24x24 pixel UI icons for the liquid bottom nav bar & sorted category tabs."""
    def build(name, fn):
        img = ga.new_canvas(24, 24)
        layer = ga.new_canvas(24, 24)
        fn(layer)
        ga.add_outline(layer, OUTLINE)
        img.alpha_composite(layer)
        img.save(SPRITES_OUT / f"ic_px_{name}.png", "PNG", optimize=True)

    # home (cozy cottage)
    def i_home(l):
        for y in range(4, 11):
            hw = (y - 3) * 1.15
            ga.rect(l, 12 - hw, y, 12 + hw, y, CORAL)
        ga.rect(l, 6, 11, 18, 19, CREAM)
        ga.rect(l, 10, 14, 14, 19, WOOD)
        ga.px(l, 13, 17, GOLD)

    # deck (stacked glossy island cards)
    def i_deck(l):
        ga.rect(l, 4, 5, 19, 10, VIOLET)
        ga.rect(l, 6, 7, 9, 8, BASE)
        ga.rect(l, 4, 12, 19, 19, SLATE)
        ga.rect(l, 6, 14, 12, 17, SKY_LIGHT)
        ga.rect(l, 14, 14, 17, 17, GOLD)

    # clock (radial day wheel)
    def i_clock(l):
        ga.ellipse_fill(l, 12, 12, 8.2, 8.2, CREAM)
        for y in range(4, 12):
            for x in range(12, 20):
                if (x - 12)**2 + (y - 12)**2 <= 50:
                    ga.px(l, x, y, BASE)
        ga.rect(l, 11, 7, 12, 12, OUTLINE)
        ga.rect(l, 12, 11, 16, 12, VIOLET)

    # garden (pixel bloom)
    def i_garden(l):
        ga.rect(l, 11, 12, 12, 20, LEAF_STEM)
        ga.draw_leaf(l, 10, 17, -1, scale=0.7)
        for ox, oy in ((0, -4), (0, 4), (-4, 0), (4, 0), (-3, -3), (3, -3), (-3, 3), (3, 3)):
            ga.ellipse_fill(l, 11.5 + ox, 9 + oy, 2.2, 2.2, (255, 190, 214, 255))
        ga.ellipse_fill(l, 11.5, 9, 2.4, 2.4, GOLD)

    # studio (sparkles & palette wand)
    def i_studio(l):
        ga.ellipse_fill(l, 11, 13, 7.5, 6.2, PEACH)
        ga.ellipse_fill(l, 8, 11, 1.8, 1.8, CORAL)
        ga.ellipse_fill(l, 12, 9.5, 1.8, 1.8, SKY)
        ga.ellipse_fill(l, 15, 12.5, 1.8, 1.8, VIOLET)
        ga.ellipse_fill(l, 10, 15.5, 1.8, 1.8, BASE)

    def i_chat(l):
        ga.rect(l, 4, 5, 19, 15, SKY_LIGHT)
        ga.rect(l, 7, 16, 10, 18, SKY_LIGHT)
        ga.rect(l, 7, 9, 8, 11, VIOLET)
        ga.rect(l, 11, 9, 12, 11, VIOLET)
        ga.rect(l, 15, 9, 16, 11, VIOLET)

    def i_mail(l):
        ga.rect(l, 4, 6, 19, 18, CREAM)
        for k in range(8):
            ga.px(l, 4 + k, 6 + k * 0.7, SLATE)
            ga.px(l, 19 - k, 6 + k * 0.7, SLATE)
        ga.rect(l, 10, 11, 13, 13, CORAL)

    def i_music(l):
        ga.rect(l, 7, 5, 8, 17, VIOLET)
        ga.rect(l, 16, 4, 17, 15, VIOLET)
        ga.rect(l, 7, 4, 17, 7, VIOLET_LIGHT)
        ga.ellipse_fill(l, 6, 17, 2.5, 2.2, VIOLET_DARK)
        ga.ellipse_fill(l, 15, 15, 2.5, 2.2, VIOLET_DARK)

    def i_water(l):
        ga.ellipse_fill(l, 12, 14, 5.5, 5.8, SKY)
        ga.rect(l, 10, 6, 14, 10, SKY)
        ga.rect(l, 11, 4, 13, 6, SKY_LIGHT)
        ga.px(l, 9, 12, WHITE); ga.px(l, 9, 13, SKY_LIGHT)

    def i_focus(l):
        ga.rect(l, 9, 4, 15, 6, GOLD)
        ga.ellipse_fill(l, 12, 13, 6.8, 6.8, BASE)
        ga.rect(l, 11, 9, 12, 13, OUTLINE)
        ga.rect(l, 12, 12, 16, 13, OUTLINE)

    def i_torch(l):
        ga.rect(l, 9, 10, 14, 19, SLATE)
        ga.rect(l, 7, 5, 16, 10, GOLD)
        ga.rect(l, 9, 6, 14, 8, GOLD_LIGHT)

    def i_note(l):
        ga.rect(l, 5, 4, 18, 19, (255, 243, 167, 255))
        for y in (8, 11, 14):
            ga.rect(l, 8, y, 15, y, WOOD)

    def i_summon(l):
        ga.ellipse_fill(l, 12, 13, 6.5, 5.2, BASE)
        ga.rect(l, 11, 5, 12, 8, LEAF_STEM)
        ga.draw_leaf(l, 10, 5, -1, scale=0.65)
        ga.draw_leaf(l, 13, 5, 1, scale=0.65)
        ga.px(l, 9, 12, OUTLINE); ga.px(l, 14, 12, OUTLINE)

    def i_shield(l):
        for y in range(4, 19):
            hw = 7 if y < 12 else max(1, 7 - (y - 12))
            ga.rect(l, 12 - hw, y, 12 + hw, y, SKY_DARK if y > 10 else SKY)
        ga.rect(l, 11, 8, 13, 13, WHITE)

    def i_palette(l):
        i_studio(l)

    def i_bell(l):
        ga.ellipse_fill(l, 12, 10, 5.5, 6.0, GOLD)
        ga.rect(l, 6, 14, 18, 16, GOLD)
        ga.ellipse_fill(l, 12, 18, 2, 1.8, GOLD_DARK)

    for nm, fn in [
        ("home", i_home), ("deck", i_deck), ("clock", i_clock), ("garden", i_garden), ("studio", i_studio),
        ("chat", i_chat), ("mail", i_mail), ("music", i_music), ("water", i_water), ("focus", i_focus),
        ("torch", i_torch), ("note", i_note), ("summon", i_summon), ("shield", i_shield), ("palette", i_palette), ("bell", i_bell)
    ]:
        build(nm, fn)


def make_room_props():
    """6 cozy living-diorama pixel props for the Bloop Sanctuary room!"""
    def save(name, w, h, fn):
        img = ga.new_canvas(w, h)
        l = ga.new_canvas(w, h)
        fn(l)
        ga.add_outline(l, OUTLINE)
        img.alpha_composite(l)
        img.save(SPRITES_OUT / f"prop_{name}.png", "PNG", optimize=True)

    # Steaming mug
    save("mug", 20, 20, lambda l: (
        ga.rect(l, 5, 9, 13, 16, CREAM),
        ga.rect(l, 6, 11, 12, 13, PEACH),
        ga.rect(l, 14, 11, 15, 14, CREAM),
        ga.px(l, 7, 6, WHITE), ga.px(l, 11, 5, WHITE)
    ))

    # Cozy garden lantern (warm amber glow)
    save("lamp", 20, 32, lambda l: (
        ga.rect(l, 9, 12, 10, 29, WOOD_DARK),
        ga.rect(l, 6, 28, 13, 29, WOOD_DARK),
        ga.rect(l, 6, 5, 13, 12, GOLD),
        ga.rect(l, 7, 6, 12, 11, GOLD_LIGHT),
        ga.rect(l, 5, 4, 14, 5, SLATE),
        ga.rect(l, 6, 12, 13, 13, SLATE),
    ))

    # Spotted toadstool mushroom
    save("mushroom", 20, 20, lambda l: (
        ga.rect(l, 8, 11, 11, 16, CREAM),
        ga.ellipse_fill(l, 9.5, 9.5, 6.2, 4.2, CORAL),
        ga.px(l, 7, 8, WHITE), ga.px(l, 11, 7, WHITE), ga.px(l, 12, 10, WHITE)
    ))

    # Pastel flower picnic cushion
    save("cushion", 28, 18, lambda l: (
        ga.ellipse_fill(l, 14, 10, 11, 5.5, (255, 194, 214, 255)),
        ga.ellipse_fill(l, 14, 9.2, 9.2, 3.8, (255, 224, 236, 255)),
        ga.ellipse_fill(l, 14, 9.2, 2.5, 1.5, GOLD_LIGHT),
    ))

    # Wooden birdhouse on post
    save("birdhouse", 24, 34, lambda l: (
        ga.rect(l, 11, 16, 12, 31, WOOD_DARK),
        ga.rect(l, 7, 9, 16, 17, CREAM),
        ga.ellipse_fill(l, 11.5, 13, 2.0, 2.0, WOOD_DARK),
        ga.rect(l, 5, 6, 18, 9, CORAL),
        ga.rect(l, 8, 4, 15, 6, CORAL_DARK),
    ))

    # Cozy mailbox with flag
    save("mailbox", 26, 34, lambda l: (
        ga.rect(l, 12, 16, 13, 31, WOOD_DARK),
        ga.rect(l, 6, 8, 19, 17, SKY),
        ga.ellipse_fill(l, 12.5, 8.5, 6.5, 4.0, SKY_LIGHT),
        ga.rect(l, 19, 5, 21, 11, CORAL),
        ga.rect(l, 20, 5, 23, 7, CORAL_DARK),
    ))


def main():
    extra = make_extra_states()
    make_particles()
    make_pixel_icons()
    make_room_props()

    # Build preview sheet of the new pack
    preview = Image.new("RGBA", (600, 440), (244, 240, 232, 255))
    d = ImageDraw.Draw(preview)
    for idx, (nm, (path, n)) in enumerate(extra.items()):
        r, c = divmod(idx, 4)
        x, y = 12 + c * 145, 10 + r * 116
        d.rounded_rectangle((x, y, x + 135, y + 108), radius=10, fill=(255, 253, 248, 255), outline=(224, 218, 208, 255))
        strip = Image.open(path)
        mid = strip.crop((min(1, n - 1) * 48, 0, (min(1, n - 1) + 1) * 48, 48)).resize((96, 96), Image.Resampling.NEAREST)
        preview.alpha_composite(mid, (x + 19, y - 4))
        d.text((x + 8, y + 90), f"{nm} ({n}f)", fill=(40, 35, 60, 255))

    # Bottom icons + props strip
    ix = 12
    for ic in ("home", "deck", "clock", "garden", "studio", "chat", "mail", "music", "water", "focus", "torch", "note"):
        im = Image.open(SPRITES_OUT / f"ic_px_{ic}.png").resize((36, 36), Image.Resampling.NEAREST)
        preview.alpha_composite(im, (ix, 256))
        ix += 47
    px_x = 18
    for pr in ("mug", "lamp", "mushroom", "cushion", "birdhouse", "mailbox"):
        im = Image.open(SPRITES_OUT / f"prop_{pr}.png")
        scaled = im.resize((im.width * 2, im.height * 2), Image.Resampling.NEAREST)
        preview.alpha_composite(scaled, (px_x, 330))
        px_x += 92

    out_prev = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).parent / "preview_expansion.png"
    preview.save(out_prev, "PNG", optimize=True)
    print(f"Generated {len(extra)} new animations, 8 fx particles, 16 pixel icons, 6 room props -> {out_prev}")


if __name__ == "__main__":
    main()
