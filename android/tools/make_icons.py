# -*- coding: utf-8 -*-
"""올인U+ 런처 아이콘 생성 — 마젠타 그라데이션 배경 + 흰색 U+ (legacy PNG + adaptive foreground PNG)."""
from PIL import Image, ImageDraw, ImageFont
import pathlib

RES = pathlib.Path(__file__).resolve().parent.parent / 'app' / 'src' / 'main' / 'res'
FONT = '/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf'

DENS = {'mdpi': 1.0, 'hdpi': 1.5, 'xhdpi': 2.0, 'xxhdpi': 3.0, 'xxxhdpi': 4.0}

def grad_bg(size):
    """대각선(135deg) 그라데이션 #FF2D9C -> #E6007E(55%) -> #BD0066, 슈퍼샘플 4x."""
    S = size * 4
    c0 = (0xFF, 0x2D, 0x9C); c1 = (0xE6, 0x00, 0x7E); c2 = (0xBD, 0x00, 0x66)
    img = Image.new('RGB', (S, S))
    px = img.load()
    for y in range(S):
        for x in range(S):
            t = (x + y) / (2 * (S - 1))  # 0..1 along diagonal
            if t < 0.55:
                k = t / 0.55
                a, b = c0, c1
            else:
                k = (t - 0.55) / 0.45
                a, b = c1, c2
            px[x, y] = tuple(int(a[i] + (b[i] - a[i]) * k) for i in range(3))
    return img.convert('RGBA')

def draw_glyph(img, box_frac=1.0, text='U+'):
    """정사각 이미지 중앙에 흰색 U+ 그리기. box_frac=글자 영역 비율."""
    S = img.size[0]
    d = ImageDraw.Draw(img)
    # 폰트 크기는 'U+' 너비/높이가 box_frac 영역에 들어가도록 조정
    target = S * box_frac
    fs = int(target * 0.95)
    font = ImageFont.truetype(FONT, fs)
    l, t, r, b = d.textbbox((0, 0), text, font=font)
    w, h = r - l, b - t
    # 가로는 넓으면 줄이고, 세로 높이 기준으로 맞춤
    while w > target or h > target:
        fs = int(fs * 0.96)
        font = ImageFont.truetype(FONT, fs)
        l, t, r, b = d.textbbox((0, 0), text, font=font)
        w, h = r - l, b - t
    x = (S - w) // 2 - l
    y = (S - h) // 2 - t - int(target * 0.02)
    d.text((x, y), text, font=font, fill=(255, 255, 255, 255))
    return img

def rounded_mask(S, radius):
    m = Image.new('L', (S, S), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, S - 1, S - 1), radius=radius, fill=255)
    return m

def make_legacy(px):
    S = px * 4
    bg = grad_bg(px)  # supersampled internally; resize
    bg = bg.resize((S, S), Image.LANCZOS)
    draw_glyph(bg, box_frac=0.52)
    out = bg.resize((px, px), Image.LANCZOS)
    mask = rounded_mask(px, radius=int(px * 0.22))
    res = Image.new('RGBA', (px, px), (0, 0, 0, 0))
    res.paste(out, (0, 0), mask)
    return res

def make_foreground(px):
    # adaptive foreground = 108dp 캔버스, 안전영역 66dp(약 61%) 중앙에 글자
    S = px * 4
    fg = Image.new('RGBA', (S, S), (0, 0, 0, 0))
    draw_glyph(fg, box_frac=0.40)
    return fg.resize((px, px), Image.LANCZOS)

for name, k in DENS.items():
    d = RES / f'mipmap-{name}'
    d.mkdir(parents=True, exist_ok=True)
    legacy = make_legacy(int(round(48 * k)))
    legacy.save(d / 'ic_launcher.png')
    fg = make_foreground(int(round(108 * k)))
    fg.save(d / 'ic_launcher_foreground.png')
    print(name, legacy.size, fg.size)
