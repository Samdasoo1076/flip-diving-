#!/usr/bin/env python3
"""Draws the launcher icon set (no design tools needed)."""
import math
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / 'app/src/main/res'
SIZE = 512


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def main():
    img = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)

    # Sky
    top, bottom = (36, 106, 178), (196, 238, 249)
    for y in range(SIZE):
        d.line([(0, y), (SIZE, y)], fill=lerp(top, bottom, y / SIZE) + (255,))

    # Sun glow
    glow = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for r, alpha in ((170, 26), (130, 40), (95, 60)):
        gd.ellipse([360 - r, 96 - r, 360 + r, 96 + r], fill=(255, 246, 200, alpha))
    img = Image.alpha_composite(img, glow)
    d = ImageDraw.Draw(img)
    d.ellipse([316, 52, 404, 140], fill=(255, 247, 193, 255))

    # Sea
    sea_top = 316
    sea = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sea)
    for y in range(sea_top, SIZE):
        t = (y - sea_top) / (SIZE - sea_top)
        sd.line([(0, y), (SIZE, y)], fill=lerp((60, 200, 216), (8, 52, 96), t) + (255,))
    mask = Image.new('L', (SIZE, SIZE), 0)
    md = ImageDraw.Draw(mask)
    pts = [(0, SIZE), (0, sea_top)]
    for x in range(0, SIZE + 1, 8):
        pts.append((x, sea_top + 12 * math.sin(x / 58.0)))
    pts.append((SIZE, SIZE))
    md.polygon(pts, fill=255)
    sea.putalpha(mask)
    img = Image.alpha_composite(img, sea)
    d = ImageDraw.Draw(img)

    # Board on the left
    d.polygon([(0, 196), (86, 214), (86, 232), (0, 218)], fill=(222, 201, 160, 255))
    d.line([(0, 216), (88, 232)], fill=(150, 120, 84, 255), width=6)

    # Tucked diver silhouette
    skin = (255, 226, 196, 255)
    suit = (255, 107, 87, 255)
    outline = (24, 48, 70, 255)

    def limb(a, b, w, color):
        d.line([a, b], fill=outline, width=w + 10)
        d.line([a, b], fill=color, width=w)
        for p in (a, b):
            d.ellipse([p[0] - w / 2, p[1] - w / 2, p[0] + w / 2, p[1] + w / 2], fill=color)

    pelvis = (206, 300)
    neck = (266, 232)
    head = (318, 200)
    knee = (330, 292)
    foot = (244, 352)
    elbow = (204, 238)
    hand = (298, 312)

    limb(elbow, neck, 26, skin)        # upper arm
    limb(elbow, hand, 24, skin)        # forearm
    limb(pelvis, neck, 54, skin)       # torso
    limb(pelvis, knee, 40, suit)       # thigh
    limb(knee, foot, 34, suit)         # shin
    d.line([pelvis, neck], fill=suit, width=54)
    d.ellipse([head[0] - 46, head[1] - 46, head[0] + 46, head[1] + 46], fill=outline)
    d.ellipse([head[0] - 38, head[1] - 38, head[0] + 38, head[1] + 38], fill=skin)
    # goggles
    d.rounded_rectangle([head[0] + 6, head[1] - 14, head[0] + 40, head[1] + 6], radius=8, fill=(40, 190, 210, 255))
    d.rounded_rectangle([head[0] + 14, head[1] - 8, head[0] + 28, head[1] + 1], radius=4, fill=(230, 255, 255, 255))

    # Foam where the diver meets the water
    for i, r in enumerate((70, 46, 26)):
        alpha = 190 - i * 50
        d.arc([pelvis[0] - r - 40, 300 - r, pelvis[0] + r + 40, 300 + r], 0, 180,
              fill=(240, 253, 255, alpha), width=8)

    # Circular frame climb
    frame = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    fd = ImageDraw.Draw(frame)
    fd.ellipse([4, 4, SIZE - 4, SIZE - 4], outline=(255, 255, 255, 60), width=10)
    img = Image.alpha_composite(img, frame)

    # Round mask for the legacy round icon
    round_mask = Image.new('L', (SIZE, SIZE), 0)
    ImageDraw.Draw(round_mask).ellipse([0, 0, SIZE, SIZE], fill=255)

    out = RES / 'drawable'
    out.mkdir(parents=True, exist_ok=True)
    img.save(out / 'ic_launcher_master.png')

    densities = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
    for name, px in densities.items():
        folder = RES / ('mipmap-' + name)
        folder.mkdir(parents=True, exist_ok=True)
        square = img.resize((px, px), Image.LANCZOS)
        square.save(folder / 'ic_launcher.png')
        circle = img.copy()
        circle.putalpha(round_mask)
        circle.resize((px, px), Image.LANCZOS).save(folder / 'ic_launcher_round.png')
    print('icons written')


if __name__ == '__main__':
    main()
