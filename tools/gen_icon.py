#!/usr/bin/env python3
"""
生成应用图标（自适应图标三层 + 各密度兼容图标）。

为什么要自己合成而不是直接丢一张图：
安卓的自适应图标是"背景层 + 前景层"两张图，系统按厂商形状（圆、方、水滴）裁中间 72dp。
主体必须落在中间那块安全区里，不然圆形遮罩会把边切掉。所以前景单独一张、透明底、
按安全区缩放；背景是一层自己的渐变，裁成什么形状都不会露白。

用法：
    python3 tools/gen_icon.py /tmp/icon/fg-raw.png       # 主体（透明底 PNG）
产物直接写进 app/src/main/res/。
"""
import os
import sys

from PIL import Image, ImageDraw, ImageFilter

BASE = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res")

# 和图里其他地方同一套马卡龙色
CREAM = (255, 233, 205)
CREAM_DEEP = (247, 199, 163)
MINT = (186, 226, 202)
PEACH = (247, 176, 150)

# 主体在画布里的占比：自适应图标可见区是中间 72dp（圆直径），主体要落在里头
RATIO = 0.66


def gradient(size):
    """背景：上暖白下淡杏，中间偏左上再压一层极淡的薄荷，别太花"""
    w = h = size
    img = Image.new("RGB", (w, h), CREAM)
    d = ImageDraw.Draw(img)
    for y in range(h):
        t = y / (h - 1)
        c = tuple(int(CREAM[i] + (CREAM_DEEP[i] - CREAM[i]) * t) for i in range(3))
        d.line([(0, y), (w, y)], fill=c)
    # 左上角一层柔光，让平的渐变有点球面感
    glow = Image.new("L", (w, h), 0)
    gd = ImageDraw.Draw(glow)
    gd.ellipse([-w * 0.35, -h * 0.55, w * 0.85, h * 0.65], fill=90)
    glow = glow.filter(ImageFilter.GaussianBlur(w * 0.10))
    img = Image.composite(Image.new("RGB", (w, h), (255, 252, 246)), img, glow)

    # 右下角一小片薄荷，暗示"房间"
    mint = Image.new("L", (w, h), 0)
    md = ImageDraw.Draw(mint)
    md.ellipse([w * 0.45, h * 0.60, w * 1.35, h * 1.5], fill=70)
    mint = mint.filter(ImageFilter.GaussianBlur(w * 0.09))
    img = Image.composite(Image.new("RGB", (w, h), MINT), img, mint)
    return img


def foreground(raw_path, size, ratio):
    """主体：裁到包围盒，等比放进 size×size 的画布中间，占 ratio"""
    fg = Image.open(raw_path).convert("RGBA")
    box = fg.split()[-1].getbbox()
    fg = fg.crop(box)
    target = int(size * ratio)
    s = target / max(fg.size)
    fg = fg.resize((max(1, int(fg.width * s)), max(1, int(fg.height * s))), Image.LANCZOS)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.paste(fg, ((size - fg.width) // 2, (size - fg.height) // 2), fg)
    return canvas


def rounded_mask(size, radius_ratio):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, size - 1, size - 1], radius=int(size * radius_ratio), fill=255)
    return m


def main(raw):
    # 自适应图标前景：108dp × 4 = 432px，主体只占 58%（安全区是中间 66%，留点余地给圆形遮罩）
    os.makedirs(os.path.join(BASE, "drawable"), exist_ok=True)
    fg432 = foreground(raw, 432, RATIO)
    fg432.save(os.path.join(BASE, "drawable", "ic_launcher_foreground.png"))

    os.makedirs(os.path.join(BASE, "mipmap-anydpi-v26"), exist_ok=True)
    with open(os.path.join(BASE, "mipmap-anydpi-v26", "ic_launcher.xml"), "w") as f:
        f.write(
            '<?xml version="1.0" encoding="utf-8"?>\n'
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@drawable/ic_launcher_background" />\n'
            '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
            '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
            "</adaptive-icon>\n"
        )

    # 背景层：108dp，px 数与前景一致
    gradient(432).save(os.path.join(BASE, "drawable", "ic_launcher_background.png"))

    # 单色层（安卓 13 主题图标）：只用主体剪影，系统自己上色
    fg432_mono = Image.new("RGBA", (432, 432), (0, 0, 0, 0))
    fg432_mono.paste((0, 0, 0, 255), (0, 0), fg432.split()[-1])
    fg432_mono.save(os.path.join(BASE, "drawable", "ic_launcher_monochrome.png"))

    # 兼容图标（API 26 以下 / 部分启动器直接读 mipmap）：整张图，自己切圆角
    legacy = {
        "mipmap-mdpi": 48,
        "mipmap-hdpi": 72,
        "mipmap-xhdpi": 96,
        "mipmap-xxhdpi": 144,
        "mipmap-xxxhdpi": 192,
    }
    for folder, px in legacy.items():
        os.makedirs(os.path.join(BASE, folder), exist_ok=True)
        bg = gradient(px).convert("RGBA")
        fg = foreground(raw, px, RATIO)
        bg.alpha_composite(fg)
        bg.putalpha(rounded_mask(px, 0.22))
        bg.save(os.path.join(BASE, folder, "ic_launcher.png"))
        bg.save(os.path.join(BASE, folder, "ic_launcher_round.png"))
    print("icon written")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "/tmp/icon/fg-raw.png")