#!/usr/bin/env python3
"""生成「BILIBILI看世界」应用图标与 Android TV 桌面横幅（需要 Pillow）：
  python3 android/tools/make_icons.py

图案：蓝绿色渐变圆角方块 + 白色地球经纬环 + 中央白色播放三角形。
横幅：320×180（xhdpi），深蓝底色 + 图标 + 「BILIBILI看世界」。
"""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

RES = Path(__file__).resolve().parent.parent / "res"
# 蓝绿色渐变
C1, C2 = (14, 165, 164), (29, 111, 214)
NAVY = (11, 18, 32)

FONTS_CJK = [
    # Linux (Ubuntu / Debian)
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
    "/usr/share/fonts/noto-cjk/NotoSansCJK-Bold.ttc",
    "/usr/share/fonts/truetype/noto/NotoSansCJK-Bold.ttc",
    "/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc",
    # Windows
    "C:/Windows/Fonts/msyhbd.ttc",
    "C:/Windows/Fonts/msyh.ttc",
    "C:/Windows/Fonts/simhei.ttf",
    # macOS
    "/System/Library/Fonts/PingFang.ttc",
    "/System/Library/Fonts/Hiragino Sans GB.ttc",
    "/System/Library/Fonts/STHeiti Medium.ttc",
]


def load_font(cands, size, index=0):
    for f in cands:
        try:
            return ImageFont.truetype(f, size, index=index)
        except Exception:
            try:
                return ImageFont.truetype(f, size)
            except Exception:
                pass
    return ImageFont.load_default()


def gradient(w, h, a, b):
    g = Image.new("RGB", (w, h))
    px = g.load()
    denom = max(1, w + h - 2)
    for y in range(h):
        for x in range(w):
            t = (x + y) / denom
            px[x, y] = tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(3))
    return g


def draw_icon(size=1024):
    s = size
    base = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    mask = Image.new("L", (s, s), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, s - 1, s - 1], radius=int(s * 0.23), fill=255)
    base.paste(gradient(s, s, C1, C2), (0, 0), mask)

    layer = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    cx, cy = s / 2, s / 2
    r = s * 0.31
    sw = max(4, int(s * 0.036))

    # 地球外圈与经纬线（半透明白）
    globe_col = (255, 255, 255, 215)
    line_col = (255, 255, 255, 130)
    d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=globe_col, width=sw)
    # 经线椭圆
    rx = r * 0.52
    d.ellipse([cx - rx, cy - r, cx + rx, cy + r], outline=line_col, width=max(3, int(sw * 0.65)))
    # 赤道与南北纬线
    d.line([(cx - r, cy), (cx + r, cy)], fill=line_col, width=max(3, int(sw * 0.65)))
    lat_y = r * 0.48
    lat_x = r * 0.86
    d.line([(cx - lat_x, cy - lat_y), (cx + lat_x, cy - lat_y)], fill=line_col, width=max(2, int(sw * 0.55)))
    d.line([(cx - lat_x, cy + lat_y), (cx + lat_x, cy + lat_y)], fill=line_col, width=max(2, int(sw * 0.55)))

    # 中央圆底 + 播放三角形
    pr = r * 0.52
    d.ellipse([cx - pr, cy - pr, cx + pr, cy + pr], fill=(11, 24, 44, 150))
    tk = pr * 0.58
    tx = cx + tk * 0.16
    d.polygon([(tx - tk * 0.78, cy - tk), (tx - tk * 0.78, cy + tk), (tx + tk * 0.92, cy)], fill=(255, 255, 255, 255))

    return Image.alpha_composite(base, layer)


def main():
    big = draw_icon(1024)
    for name, px in (("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)):
        out = RES / f"mipmap-{name}" / "ic_launcher.png"
        out.parent.mkdir(parents=True, exist_ok=True)
        big.resize((px, px), Image.LANCZOS).save(out)

    # Android TV 桌面横幅 320×180（xhdpi），先画 4 倍 1280×720 再缩小
    W, H = 1280, 720
    ban = Image.new("RGB", (W, H), NAVY)
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(glow).ellipse([W * 0.42, -H * 0.55, W * 1.35, H * 0.95], fill=(14, 165, 164, 95))
    ImageDraw.Draw(glow).ellipse([-W * 0.25, H * 0.45, W * 0.55, H * 1.55], fill=(29, 111, 214, 80))
    blurred = glow.filter(ImageFilter.GaussianBlur(110))
    ban.paste(blurred, (0, 0), blurred)

    ic = draw_icon(360)
    ban.paste(ic, (90, (H - 360) // 2), ic)

    d = ImageDraw.Draw(ban)
    d.text((500, 215), "BILIBILI看世界", font=load_font(FONTS_CJK, 108), fill=(255, 255, 255))
    d.text((506, 385), "爸爸挑的节目单", font=load_font(FONTS_CJK, 60), fill=(178, 212, 224))

    out = RES / "drawable-xhdpi" / "banner.png"
    out.parent.mkdir(parents=True, exist_ok=True)
    ban.resize((320, 180), Image.LANCZOS).save(out)
    big.resize((512, 512), Image.LANCZOS).save(RES.parent / "tools" / "icon-512.png")
    print("已生成图标与横幅：", RES)


if __name__ == "__main__":
    main()
