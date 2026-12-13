#!/usr/bin/env python3
"""把三维底图和"提问—回答"的文字层叠在一起。

三维部分由 Kotlin 渲染（core:preview），这里只管排版：
问号、单词卡、他回你的那句话。分开做是因为排版要字体引擎，而渲染器不该管字。
"""
import json
import math
import os
from PIL import Image, ImageDraw, ImageFilter, ImageFont

BASE = os.path.join(os.path.dirname(__file__), "..", "core", "preview")
W, H = 1240, 930

SANS_B = "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc"
SANS_M = "/usr/share/fonts/opentype/noto/NotoSansCJK-Medium.ttc"
SANS_L = "/usr/share/fonts/opentype/noto/NotoSansCJK-Light.ttc"
SERIF_B = "/usr/share/fonts/opentype/noto/NotoSerifCJK-Bold.ttc"

INK = (238, 240, 246)
SUB = (150, 158, 172)
WARM = (255, 196, 112)
COLD = (128, 176, 255)


def font(path, size):
    return ImageFont.truetype(path, size)


def text(d, xy, s, f, fill, anchor="la", spacing=0):
    d.text(xy, s, font=f, fill=fill, anchor=anchor, spacing=spacing)


def card(d, box, radius=14, fill=(14, 16, 22, 214), outline=(255, 255, 255, 28), width=1):
    layer = Image.new("RGBA", (box[2] - box[0] + 12, box[3] - box[1] + 12), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    ld.rounded_rectangle((6, 6, box[2] - box[0] + 6, box[3] - box[1] + 6), radius, fill=fill, outline=outline, width=width)
    return layer, (box[0] - 6, box[1] - 6)


def paste_card(img, d, box, **kw):
    layer, pos = card(d, box, **kw)
    img.alpha_composite(layer, pos)
    return ImageDraw.Draw(img)


def _i(v):
    return int(v)


def leader(d, x0, y0, x1, y1, color=(255, 255, 255, 60), w=2):
    d.line([(x0, y0), (x1, y1)], fill=color, width=w)
    r = 4
    d.ellipse([x1 - r, y1 - r, x1 + r, y1 + r], fill=color)


def question_mark(img, d, x, y, size=54, alpha=110, color=(210, 216, 228)):
    """未点亮：一个问号，外面一圈虚的方框"""
    f = font(SANS_B, size)
    x, y = int(x), int(y)
    box = (x - 34, y - 40, x + 34, y + 26)
    layer = Image.new("RGBA", (box[2] - box[0], box[3] - box[1]), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    ld.rounded_rectangle((0, 0, box[2] - box[0] - 1, box[3] - box[1] - 1), 12,
                         fill=(10, 12, 18, 120), outline=color + (70,), width=2)
    ld.text(((box[2] - box[0]) / 2, (box[3] - box[1]) / 2 - 2), "?", font=f,
            fill=color + (alpha,), anchor="mm")
    img.alpha_composite(layer, (box[0], box[1]))


def glow(img, cx, cy, r, color, strength=90):
    """给亮点加一层光晕，不然只是"白字"，不像会发光"""
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ld = ImageDraw.Draw(layer)
    for i in range(6, 0, -1):
        rr = r * i / 6
        a = int(strength * (1 - i / 7))
        ld.ellipse([cx - rr, cy - rr, cx + rr, cy + rr], fill=color + (a,))
    layer = layer.filter(ImageFilter.GaussianBlur(r * 0.28))
    img.alpha_composite(layer)


def load(name):
    """name 形如 shot1-anchors.json，底图是同一目录下的 shot1-dormant.png"""
    stem = name.replace("-anchors.json", "")
    meta = json.load(open(os.path.join(BASE, name)))
    png = [f for f in os.listdir(BASE) if f.startswith(stem + "-") and f.endswith(".png")][0]
    return meta, Image.open(os.path.join(BASE, png)).convert("RGBA")


def vignette_text(d, x, y, s, f, fill, shadow=(0, 0, 0, 160)):
    d.text((x + 2, y + 2), s, font=f, fill=shadow, anchor="la")
    d.text((x, y), s, font=f, fill=fill, anchor="la")


def frame(img, d, cap_main, cap_sub):
    """统一的片头：左上角一行小字，底下一条更小的说明。"""
    f1 = font(SERIF_B, 30)
    f2 = font(SANS_L, 20)
    vignette_text(d, 54, 44, cap_main, f1, INK)
    vignette_text(d, 56, 84, cap_sub, f2, SUB)


# ---------------------------------------------------------------- 第一幕
def shot1():
    anchors, img = load("shot1-anchors.json")
    d = ImageDraw.Draw(img)
    frame(img, d, "请 唤 醒 我", "Wake Me — 每一件东西，都在等你唤醒他")

    # 所有东西都是灰的：每个上面一个问号
    for a in sorted(anchors, key=lambda v: v["z"], reverse=True):
        if a["z"] > 4.6:
            continue
        question_mark(img, d, a["x"], a["y"], size=int(max(34, 62 - a["z"] * 5)))

    d = ImageDraw.Draw(img)
    f = font(SANS_M, 26)
    f2 = font(SANS_L, 22)
    vignette_text(d, 54, H - 118, "你的房间里，有十五件东西还在沉睡。", font(SERIF_B, 26), INK)
    vignette_text(d, 54, H - 76, "他们都认识你，只是在等你用英文唤醒他们。", f2, SUB)

    # 右下角：音量条，示意"正在听"
    bx, by = W - 300, H - 84
    d.rounded_rectangle([bx, by, bx + 246, by + 44], 22, fill=(16, 18, 24, 190), outline=(255, 255, 255, 26))
    for i in range(5):
        h = 6 + [16, 26, 20, 30, 12][i]
        d.rounded_rectangle([bx + 22 + i * 9, by + 22 - h / 2, bx + 26 + i * 9, by + 22 + h / 2], 2, fill=WARM + (200,))
    d.text((bx + 78, by + 22), "正在听…", font=font(SANS_M, 19), fill=SUB, anchor="lm")

    img.convert("RGB").save(os.path.join(BASE, "final-1-dormant.png"))


# ---------------------------------------------------------------- 第二幕
def shot2():
    anchors, img = load("shot2-anchors.json")
    lamp = next(a for a in anchors if a["asked"])
    d = ImageDraw.Draw(img)
    frame(img, d, "他先醒", "离你最近的那个，会先亮起来等你叫他")

    glow(img, lamp["x"], lamp["y"] + 40, 96, WARM, 70)
    d = ImageDraw.Draw(img)

    # 其余的还是问号
    for a in sorted(anchors, key=lambda v: v["z"], reverse=True):
        if a["asked"] or a["z"] > 4.6:
            continue
        question_mark(img, d, a["x"], a["y"], size=int(max(32, 56 - a["z"] * 5)), alpha=70)

    # 被点到的：一个待填的空格
    x, y = lamp["x"], lamp["y"]
    box = (int(x - 118), int(y - 54), int(x + 118), int(y + 6))
    d = paste_card(img, d, box, fill=(26, 20, 12, 210), outline=WARM + (120,), width=2)
    d = ImageDraw.Draw(img)
    d.text(((box[0] + box[2]) / 2, (box[1] + box[3]) / 2 - 4), "_ _ _ _", font=font(SANS_B, 34),
           fill=WARM, anchor="mm")
    d.line([(x, box[3]), (x, y + 52)], fill=WARM + (140,), width=2)

    # 提示行
    tip_y = int(y) + 76
    d.rounded_rectangle([int(x) - 150, tip_y, int(x) + 150, tip_y + 76], 12,
                        fill=(16, 18, 24, 200), outline=(255, 255, 255, 30))
    d.text((x, tip_y + 26), "灯", font=font(SANS_B, 26), fill=INK, anchor="mm")
    d.text((x, tip_y + 56), "6 秒后给首字母 · 13 秒给中文", font=font(SANS_L, 16), fill=SUB, anchor="mm")

    f2 = font(SANS_L, 22)
    vignette_text(d, 54, H - 92, "他在等你叫他的名字。叫对了，他才肯动。", font(SERIF_B, 25), INK)

    bx, by = W - 330, H - 84
    d.rounded_rectangle([bx, by, bx + 276, by + 44], 22, fill=(16, 18, 24, 190), outline=(255, 255, 255, 26))
    d.text((bx + 18, by + 22), "听到：", font=font(SANS_L, 18), fill=SUB, anchor="lm")
    d.text((bx + 78, by + 22), "la…", font=font(SANS_M, 20), fill=WARM, anchor="lm")

    img.convert("RGB").save(os.path.join(BASE, "final-2-asking.png"))


# ---------------------------------------------------------------- 第三幕
def shot3():
    anchors, img = load("shot3-anchors.json")
    d = ImageDraw.Draw(img)
    frame(img, d, "他应你一声", "叫对了 → 他醒过来，并且回你一句话")

    asked = [a for a in anchors if a["asked"]]
    # 已唤醒的几张词卡：挑前面几个，排得开
    asked_labels = {a["label"] for a in anchors if a["asked"]}
    cand = [a for a in anchors if a["z"] < 4.3 and 150 < a["x"] < W - 150 and a["label"] not in asked_labels]
    cand.sort(key=lambda v: v["z"])
    shown, seen = [], set()
    for a in cand:
        if a["label"] in seen:
            continue
        seen.add(a["label"])
        shown.append(a["label"])
        if len(shown) == 4:
            break
    awake, used = [], set()
    for a in sorted([a for a in anchors if a["label"] in shown], key=lambda v: v["x"]):
        if a["label"] in used:
            continue
        used.add(a["label"])
        awake.append(a)

    glow(img, anchors[5]["x"] if len(anchors) > 5 else 600, 300, 120, WARM, 40)

    placed = []
    for a in awake:
        en = a["en"]
        zh = a["zh"]
        wcard = max(158, 30 + len(en) * 18)
        cx = max(wcard / 2 + 46, min(W - wcard / 2 - 46, a["x"]))
        cy = a["y"] - 92
        if cy < 176:
            cy = a["y"] + 118
        # 简易避让：跟已经放好的卡撞了就往下推
        for _ in range(6):
            box_try = (cx - wcard / 2, cy - 34, cx + wcard / 2, cy + 34)
            hit = any(not (box_try[2] < b[0] or box_try[0] > b[2] or box_try[3] < b[1] or box_try[1] > b[3]) for b in placed)
            if not hit:
                break
            cy += 78
        placed.append((cx - wcard / 2, cy - 34, cx + wcard / 2, cy + 34))
        box = (int(cx - wcard / 2), int(cy - 34), int(cx + wcard / 2), int(cy + 34))
        d.line([(a["x"], a["y"] + 6), (cx, cy + 34)], fill=WARM + (90,), width=2)
        d = paste_card(img, d, box, fill=(26, 22, 14, 216), outline=WARM + (110,), width=2)
        d = ImageDraw.Draw(img)
        d.text((cx, cy - 10), en, font=font(SANS_B, 30), fill=(255, 226, 176), anchor="mm")
        d.text((cx, cy + 20), zh, font=font(SANS_L, 16), fill=(214, 186, 148), anchor="mm")

    # 还没叫到的：一个问号（窗帘正被点）
    for a in anchors:
        if a["label"] in shown:
            continue
        if a["asked"]:
            continue
        if a["z"] > 4.4:
            continue
        question_mark(img, d, a["x"], a["y"], size=int(max(30, 52 - a["z"] * 5)), alpha=60)

    d = ImageDraw.Draw(img)
    # 被点到的那个：空位 + 提示词，等你出声
    for a in anchors:
        if not a["asked"]:
            continue
        ax, ay = a["x"], a["y"]
        box2 = (int(ax - 88), int(ay - 52), int(ax + 88), int(ay + 4))
        d.line([(ax, ay + 8), (ax, box2[3])], fill=(255, 255, 255, 80), width=2)
        d = paste_card(img, d, box2, fill=(16, 18, 24, 200), outline=(255, 255, 255, 70), width=2)
        d = ImageDraw.Draw(img)
        d.text((ax, box2[1] + 26), "_ _ _ _ _", font=font(SANS_B, 26), fill=(220, 226, 238), anchor="mm")

    # 回复语——整件事的情绪落点
    rx, ry = 54, H - 264
    d.rounded_rectangle([rx, ry, rx + 470, ry + 132], 16, fill=(12, 14, 20, 206), outline=WARM + (80,))
    d.text((rx + 26, ry + 22), "lamp", font=font(SANS_B, 22), fill=WARM)
    d.text((rx + 26, ry + 54), "\u201cYou called, so I'll stay lit.\u201d", font=font(SERIF_B, 25), fill=(255, 236, 210))
    d.text((rx + 26, ry + 96), "你叫我，我就亮着。", font=font(SANS_L, 19), fill=SUB)

    # 进度
    d.text((W - 54, H - 52), "3 / 15", font=font(SANS_B, 30), fill=(255, 226, 176), anchor="ra")
    d.text((W - 54, H - 92), "已点亮", font=font(SANS_L, 16), fill=SUB, anchor="ra")
    d.rounded_rectangle([W - 300, H - 128, W - 54, H - 120], 4, fill=(255, 255, 255, 24))
    d.rounded_rectangle([W - 300, H - 128, W - 300 + 246 * 3 / 15, H - 120], 4, fill=WARM + (220,))

    img.convert("RGB").save(os.path.join(BASE, "final-3-awake.png"))


if __name__ == "__main__":
    shot1()
    shot2()
    shot3()
    print("ok")