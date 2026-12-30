#!/usr/bin/env python3
"""Mühür simgesi: mum mühürü (kenarları tırtıklı daire) + anahtar deliği.
Yalnız PIL kullanır, harici varlık yok. Renkler Fluxer renk ailelerinden uyarlanmıştır
(hue 242 marka / hue 258 koyu nötr — bkz. TELIF.md, AGPL-3.0-or-later)."""
from PIL import Image, ImageDraw
import os, math

N = 1024

def hsl(h, s, l):
    h = (h % 360) / 360.0
    s = s / 100.0
    l = l / 100.0
    def f(n):
        k = (n + h * 12) % 12
        a = s * min(l, 1 - l)
        return int(round(255 * (l - a * max(-1, min(k - 3, 9 - k, 1)))))
    return (f(0), f(8), f(4))

MARKA_UST = hsl(242, 70, 60)   # Fluxer marka ailesi
MARKA_ALT = hsl(258, 62, 34)   # koyu nötr aileye doğru
MUHUR = hsl(40, 88, 62)        # sıcak balmumu
MUHUR_KOY = hsl(34, 78, 46)
DELIK = hsl(258, 42, 14)

def kar(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))

def arka():
    img = Image.new("RGB", (N, N))
    d = ImageDraw.Draw(img)
    for y in range(N):
        d.line([(0, y), (N, y)], fill=kar(MARKA_UST, MARKA_ALT, y / (N - 1)))
    return img

def yuvarlak_maske(boyut, oran=0.225):
    m = Image.new("L", (boyut, boyut), 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, boyut - 1, boyut - 1],
                                        radius=int(boyut * oran), fill=255)
    return m

def muhur_katmani():
    kat = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    d = ImageDraw.Draw(kat)
    cx = cy = N / 2
    R = N * 0.295
    # tırtıklı kenar: ana daire + çevresine dizilmiş küçük daireler (mum mühürü)
    d.ellipse([cx - R, cy - R, cx + R, cy + R], fill=MUHUR + (255,))
    r = R * 0.072
    for i in range(24):
        a = 2 * math.pi * i / 24
        px = cx + math.cos(a) * (R + r * 0.55)
        py = cy + math.sin(a) * (R + r * 0.55)
        d.ellipse([px - r, py - r, px + r, py + r], fill=MUHUR + (255,))
    # iç halka (oyma)
    R2 = R * 0.86
    d.ellipse([cx - R2, cy - R2, cx + R2, cy + R2], outline=MUHUR_KOY + (255,),
              width=int(N * 0.030))
    # anahtar deliği: daire + aşağı doğru genişleyen gövde
    rh = R * 0.175
    d.ellipse([cx - rh, cy - rh * 1.35, cx + rh, cy + rh * 0.65], fill=DELIK + (255,))
    d.polygon([(cx - rh * 0.52, cy + rh * 0.15), (cx + rh * 0.52, cy + rh * 0.15),
               (cx + rh * 0.92, cy + rh * 1.95), (cx - rh * 0.92, cy + rh * 1.95)],
              fill=DELIK + (255,))
    return kat

def launcher(boyut):
    img = arka().convert("RGBA")
    img.alpha_composite(muhur_katmani())
    sonuc = Image.new("RGBA", (N, N), (0, 0, 0, 0))
    sonuc.paste(img, (0, 0), yuvarlak_maske(N))
    return sonuc.resize((boyut, boyut), Image.LANCZOS)

def kucuk(boyut=96):
    kat = muhur_katmani()
    mask = Image.new("L", (N, N), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, N - 1, N - 1], radius=int(N * 0.20), fill=255)
    beyaz = Image.new("RGBA", (N, N), (255, 255, 255, 0))
    onceki = kat.getchannel("A")
    beyaz.putalpha(Image.composite(onceki, Image.new("L", (N, N), 0), mask))
    renk = Image.new("RGBA", (N, N), (255, 255, 255, 255))
    renk.putalpha(beyaz.getchannel("A"))
    return renk.resize((boyut, boyut), Image.LANCZOS)

def main():
    kok = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    res = os.path.join(kok, "app", "res")
    for klasor, px in (("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96),
                       ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)):
        yol = os.path.join(res, klasor, "ikon.png")
        os.makedirs(os.path.dirname(yol), exist_ok=True)
        launcher(px).save(yol, optimize=True)
    kucuk(96).save(os.path.join(res, "drawable", "ikon_kucuk.png"), optimize=True)
    launcher(512).save(os.path.join(kok, "simge-onizleme.png"))
    print("simge hazır")

if __name__ == "__main__":
    main()
