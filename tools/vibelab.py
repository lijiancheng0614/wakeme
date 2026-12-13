#!/usr/bin/env python3
"""出 Vibe Lab 物料：作品图标 + 16:9 宣传海报 + 详情页截图（均 2560×1440）。

三维底图由 core:preview 以 PREVIEW_W=2560 / PREVIEW_H=1440 渲染（core/preview-wide/），
这里只负责排版与配色：字号、留白、卡片、光晕。
"""
import json
import os

from PIL import Image, ImageDraw, ImageFilter, ImageFont

BASE = os.path.join(os.path.dirname(__file__), "..", "core", "preview-wide")
DOCS = os.path.join(os.path.dirname(__file__), "..", "docs")
OUT = os.path.join(DOCS, "vibelab")
W, H = 2560, 1440

SANS_B = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
SANS_M = "/usr/share/fonts/opentype/noto/NotoSansCJK-Medium.ttc"
SANS_L = "/usr/share/fonts/opentype/noto/NotoSansCJK-Light.ttc"
SERIF_B = "/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"

INK = (245, 243, 239)
SUB = (196, 192, 186)
SUB2 = (152, 156, 166)
WARM = (255, 199, 126)
WARM_T = (255, 229, 182)
DARK = (10, 11, 15)


def font(path, size):
    return ImageFont.truetype(path, size)


def tracked(d, xy, s, f, fill, tracking=0, anchor="la"):
    widths = [d.textlength(ch, font=f) for ch in s]
    total = sum(widths) + tracking * max(0, len(s) - 1)
    x, y = xy
    if anchor[0] == "m":
        x -= total / 2
    elif anchor[0] == "r":
        x -= total
    for ch, w in zip(s, widths):
        d.text((x, y), ch, font=f, fill=fill, anchor="l" + anchor[1])
        x += w + tracking
    return total


def fade(img, box, color=DARK, edge=205, far=0, horizontal=False, flip=False):
    """在 box 里铺一层线性渐变；edge 是起始边的透明度。"""
    x0, y0, x1, y1 = box
    w, h = x1 - x0, y1 - y0
    layer = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    n = w if horizontal else h
    for i in range(n):
        a = int(edge + (far - edge) * i / max(1, n - 1))
        if horizontal:
            x = w - 1 - i if flip else i
            ld.line([(x, 0), (x, h)], fill=color + (a,))
        else:
            y = h - 1 - i if flip else i
            ld.line([(0, y), (w, y)], fill=color + (a,))
    img.alpha_composite(layer, (x0, y0))


def glow(img, cx, cy, r, color, strength=90):
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    for i in range(6, 0, -1):
        rr = r * i / 6
        a = int(strength * (1 - i / 7))
        ld.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=color + (a,))
    layer = layer.filter(ImageFilter.GaussianBlur(r * 0.28))
    img.alpha_composite(layer)


def card(img, box, radius=26, fill=(18, 20, 26, 220), outline=(255, 255, 255, 40), width=2, shadow=True):
    w, h = box[2] - box[0], box[3] - box[1]
    if shadow:
        sh = Image.new("RGBA", (w + 120, h + 120), (0, 0, 0, 0))
        sd = ImageDraw.Draw(sh)
        sd.rounded_rectangle((60, 66, 60 + w, 60 + h), radius, fill=(0, 0, 0, 80))
        sh = sh.filter(ImageFilter.GaussianBlur(24))
        img.alpha_composite(sh, (box[0] - 60, box[1] - 56))
    layer = Image.new("RGBA", (w + 24, h + 24), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    ld.rounded_rectangle((12, 12, w + 12, h + 12), radius, fill=fill, outline=outline, width=width)
    img.alpha_composite(layer, (box[0] - 12, box[1] - 12))


def question_mark(img, x, y, size, alpha=120, color=(214, 220, 232)):
    f = font(SANS_B, size)
    hw, hh = int(size * 1.30), int(size * 1.32)
    layer = Image.new("RGBA", (hw, hh), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    ld.rounded_rectangle((0, 0, hw - 1, hh - 1), 22, fill=(12, 14, 20, 140), outline=color + (85,), width=3)
    ld.text((hw / 2, hh / 2 - 4), "?", font=f, fill=color + (alpha,), anchor="mm")
    img.alpha_composite(layer, (int(x - hw / 2), int(y - hh / 2 + size * 0.18)))


def leader(d, x0, y0, x1, y1, color=WARM + (170,), w=3, dot=7):
    d.line([(x0, y0), (x1, y1)], fill=color, width=w)
    d.ellipse([x1 - dot, y1 - dot, x1 + dot, y1 + dot], fill=color)


def load(stem):
    meta = json.load(open(os.path.join(BASE, f"{stem}-anchors.json")))
    png = {"shot1": "shot1-dormant.png", "shot2": "shot2-asking.png", "shot3": "shot3-awake.png"}[stem]
    return meta, Image.open(os.path.join(BASE, png)).convert("RGBA")


def anchor(anchors, label):
    return next(a for a in anchors if a["label"] == label)


def anchored_visible(anchors):
    return [a for a in anchors if -40 <= a["x"] <= W + 40 and a["z"] < 6]


def done(img, name):
    img.convert("RGB").save(os.path.join(OUT, name), optimize=True)


def header(img, title, sub):
    fade(img, (0, 0, W, 210), DARK, 130, 0)
    d = ImageDraw.Draw(img)
    tracked(d, (128, 62), title, font(SERIF_B, 50), INK, tracking=5)
    d.text((130, 130), sub, font=font(SANS_L, 30), fill=SUB)


def footer(img, main, sub):
    fade(img, (0, H - 340, W, H), DARK, 214, 0, flip=True)
    d = ImageDraw.Draw(img)
    d.text((128, H - 190), main, font=font(SERIF_B, 54), fill=INK)
    d.text((132, H - 112), sub, font=font(SANS_L, 36), fill=SUB)


# ------------------------------------------------------------------ 第一幕
def shot1():
    anchors, img = load("shot1")
    header(img, "请 唤 醒 我", "Wake Me · 你的房间，他们都睡着了")
    for a in anchored_visible(anchors):
        if a["z"] > 5.6 or a["y"] < 300 or a["y"] > H - 380:
            continue
        question_mark(img, a["x"], a["y"], int(max(52, 96 - a["z"] * 10)))
    footer(img, "十五件东西都还在沉睡。", "他们都认识你，只是在等你用英文唤醒他们。")
    done(img, "screen-1-dormant.png")


# ------------------------------------------------------------------ 第二幕
def shot2():
    anchors, img = load("shot2")
    lamp = anchor(anchors, "LAMP")
    header(img, "他 先 醒", "离你最近的那个，会先亮起来，等你叫他")
    glow(img, lamp["x"], lamp["y"] + 70, 220, WARM, 85)

    for a in anchored_visible(anchors):
        if a["label"] == "LAMP" or a["z"] > 5.6 or a["y"] < 300 or a["y"] > H - 380:
            continue
        question_mark(img, a["x"], a["y"], int(max(48, 84 - a["z"] * 9)), alpha=70)

    d = ImageDraw.Draw(img)
    chip_y = int(lamp["y"]) + 250
    chip = (int(lamp["x"]) - 190, chip_y, int(lamp["x"]) + 190, chip_y + 104)
    leader(d, lamp["x"], lamp["y"] + 140, lamp["x"], chip[1], WARM + (150,), 3, 5)
    card(img, chip, radius=30, fill=(44, 32, 15, 226), outline=WARM + (150,))
    d = ImageDraw.Draw(img)
    d.text((lamp["x"], chip[1] + 52), "_ _ _ _", font=font(SANS_B, 46), fill=WARM, anchor="mm")

    bx, by, bw, bh = 128, H - 660, 1020, 236
    card(img, (bx, by, bx + bw, by + bh), radius=36, fill=(16, 18, 24, 216), outline=(255, 255, 255, 60))
    d = ImageDraw.Draw(img)
    d.text((bx + 56, by + 40), "灯 · lamp", font=font(SANS_B, 46), fill=WARM_T)
    d.text((bx + 56, by + 116), "6 秒给首字母 · 13 秒给中文 · 20 秒给整词", font=font(SANS_L, 32), fill=SUB)

    footer(img, "他在等你叫他的名字。", "叫对了，他才肯动。")
    bx1, by1 = W - 128, H - 78
    card(img, (bx1 - 470, by1 - 104, bx1, by1), radius=52, fill=(16, 18, 24, 212))
    d = ImageDraw.Draw(img)
    d.text((bx1 - 235, by1 - 52), "听到：la…", font=font(SANS_M, 38), fill=(226, 214, 196), anchor="mm")
    done(img, "screen-2-asking.png")


# ------------------------------------------------------------------ 第三幕
def shot3():
    anchors, img = load("shot3")
    header(img, "他 应 你 一 声", "叫对了 → 他醒过来，并且回你一句话")

    chair = anchor(anchors, "CHAIR")
    table = anchor(anchors, "TABLE")
    lamp = anchor(anchors, "LAMP")
    glow(img, lamp["x"], lamp["y"] + 70, 210, WARM, 70)

    d = ImageDraw.Draw(img)
    for a, cy in ((chair, 552), (table, 462)):
        en, zh = a["en"], a["zh"]
        wcard = max(330, 80 + len(en) * 38)
        box = (int(a["x"] - wcard / 2), cy, int(a["x"] + wcard / 2), cy + 148)
        leader(d, a["x"], box[3], a["x"], a["y"] - 14, WARM + (110,), 3, 6)
        card(img, box, radius=30, fill=(44, 34, 16, 226), outline=WARM + (140,))
        d = ImageDraw.Draw(img)
        d.text((a["x"], cy + 58), en, font=font(SANS_B, 58), fill=WARM_T, anchor="mm")
        d.text((a["x"], cy + 116), zh, font=font(SANS_L, 30), fill=(218, 190, 152), anchor="mm")

    chip_y = int(lamp["y"]) + 190
    chip = (int(lamp["x"]) - 175, chip_y, int(lamp["x"]) + 175, chip_y + 100)
    card(img, chip, radius=30, fill=(44, 32, 15, 226), outline=WARM + (150,))
    d = ImageDraw.Draw(img)
    d.text((lamp["x"], chip[1] + 50), "lamp", font=font(SANS_B, 46), fill=WARM_T, anchor="mm")

    for a in anchored_visible(anchors):
        if a["label"] in ("CHAIR", "TABLE", "LAMP") or a["z"] > 5.6 or a["y"] < 300 or a["y"] > H - 380:
            continue
        question_mark(img, a["x"], a["y"], int(max(46, 82 - a["z"] * 9)), alpha=66)

    rx, ry, rw, rh = 300, H - 540, 980, 236
    card(img, (rx, ry, rx + rw, ry + rh), radius=36, fill=(14, 16, 22, 218), outline=WARM + (130,))
    d = ImageDraw.Draw(img)
    d.text((rx + 52, ry + 36), "lamp", font=font(SANS_B, 40), fill=WARM)
    d.text((rx + 52, ry + 92), "\u201cYou called, so I'll stay lit.\u201d", font=font(SERIF_B, 42),
           fill=(255, 238, 214))
    d.text((rx + 52, ry + 172), "你叫我，我就亮着。", font=font(SANS_L, 34), fill=SUB)

    footer(img, "他叫 lamp，他说：你叫我，我就亮着。", "十五件东西，每一件都有一句属于自己的回答。")

    px1, py = W - 210, H - 96
    d.text((px1, py), "3 / 15", font=font(SANS_B, 54), fill=WARM_T, anchor="ra")
    d.text((px1, py - 58), "已点亮", font=font(SANS_L, 30), fill=SUB, anchor="ra")
    d.rounded_rectangle([px1 - 420, py - 106, px1 - 20, py - 90], 8, fill=(255, 255, 255, 40))
    d.rounded_rectangle([px1 - 420, py - 106, px1 - 420 + 400 * 3 / 15, py - 90], 8, fill=WARM + (235,))
    done(img, "screen-3-awake.png")


# ------------------------------------------------------------------ 海报
def poster():
    _, img = load("shot2")
    scene = img.crop((980, 0, W, H)).filter(ImageFilter.GaussianBlur(0.5))
    canvas = Image.new("RGBA", (W, H), (0, 0, 0, 0))

    panel_w = 1120
    p = Image.new("RGBA", (panel_w, H))
    pd = ImageDraw.Draw(p)
    top, bottom = (17, 18, 24), (27, 25, 29)
    for y in range(H):
        t = y / (H - 1)
        pd.line([(0, y), (panel_w, y)],
                fill=tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)) + (255,))
    canvas.alpha_composite(p, (0, 0))

    warm = Image.new("RGBA", (panel_w, H), (0, 0, 0, 0))
    wd = ImageDraw.Draw(warm)
    wd.ellipse([panel_w - 640, 180, panel_w + 520, 1180], fill=(255, 176, 96, 32))
    canvas.alpha_composite(warm.filter(ImageFilter.GaussianBlur(150)), (0, 0))

    canvas.alpha_composite(scene, (980, 0))
    fade(canvas, (980, 0, 980 + 280, H), (22, 22, 27), 240, 0, horizontal=True)
    fade(canvas, (0, 0, W, 200), DARK, 110, 0)
    fade(canvas, (0, H - 300, W, H), DARK, 195, 0, flip=True)

    d = ImageDraw.Draw(canvas)
    tracked(d, (120, 146), "P I C O   S P A C E   P R O G R A M   2 0 2 6", font(SANS_M, 26),
            (226, 176, 118), tracking=3)
    tracked(d, (112, 228), "请 唤 醒 我", font(SERIF_B, 168), INK, tracking=10)
    tracked(d, (124, 466), "W A K E  M E", font(SANS_B, 52), (255, 208, 150), tracking=12)
    d.text((118, 562), "每一件东西，都在等你唤醒他。", font=font(SANS_L, 58), fill=(214, 208, 198))
    d.line([(122, 658), (218, 658)], fill=WARM + (190,), width=4)
    d.text((118, 700), "戴上头显站在自己家里，说出他的英文名：\n灯就亮，椅子晃一下，还会回你一句话。",
           font=font(SANS_L, 38), fill=(162, 166, 176), spacing=18)
    d.text((118, H - 150), "Android Spatial   ·   PICO 4 Ultra",
           font=font(SANS_M, 30), fill=(206, 200, 190))

    bw, bh = 470, 96
    bx, by = W - 128 - bw, H - 176
    card(canvas, (bx, by, bx + bw, by + bh), radius=48, fill=(38, 28, 14, 226), outline=WARM + (150,))
    d = ImageDraw.Draw(canvas)
    d.text((bx + bw / 2, by + bh / 2), "叫对了，他就醒", font=font(SANS_M, 34), fill=(255, 226, 184),
           anchor="mm")
    done(canvas, "poster-2560x1440.png")


# ------------------------------------------------------------------ 图标
def icon():
    cube = Image.open(os.path.join(DOCS, "icon-source.png")).convert("RGBA")
    bg = Image.new("RGBA", (1024, 1024))
    bd = ImageDraw.Draw(bg)
    c_top, c_bot = (253, 246, 236), (232, 223, 208)
    for y in range(1024):
        t = y / 1023
        bd.line([(0, y), (1024, y)],
                fill=tuple(int(c_top[i] + (c_bot[i] - c_top[i]) * t) for i in range(3)) + (255,))
    halo = Image.new("RGBA", (1024, 1024), (0, 0, 0, 0))
    hd = ImageDraw.Draw(halo)
    hd.ellipse([220, 110, 840, 730], fill=(255, 250, 240, 70))
    bg.alpha_composite(halo.filter(ImageFilter.GaussianBlur(150)))

    cube = cube.resize((980, 980), Image.LANCZOS)
    bg.alpha_composite(cube, (22, 22))
    bg.convert("RGB").save(os.path.join(OUT, "icon-1024.png"), optimize=True)


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    shot1()
    shot2()
    shot3()
    poster()
    icon()
    print("ok ->", os.path.abspath(OUT))
