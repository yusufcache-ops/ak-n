"""Arayüz takımını (PixelLab: oyma taş ve demir) parçalara ayırır: tasarim/pixellab/arayuz/kit.png -> res/drawable-nodpi/ui_*.png

Taş yüzeyler koyulaştırılır (açık renkli yazılar okunsun, gece temasına uysun); demir ve altın olduğu gibi kalır.
Yuvarlak çerçevenin içine kahramanın portresi yerleştirilir (oyun içi gösterge).
Kullanım: python3 tools/pl_arayuz.py   (depo kökünden)"""
import os
from PIL import Image, ImageDraw

KOK = os.path.join(os.path.dirname(__file__), '..')
SRC = os.path.join(KOK, 'tasarim', 'pixellab')
OUT = os.path.join(KOK, 'app', 'src', 'main', 'res', 'drawable-nodpi')
# Parçaların görseldeki yeri: x, y, genişlik, yükseklik
PARCA = {'window': (99, 67, 229, 165), 'btn1': (338, 68, 167, 47), 'btn2': (338, 123, 167, 47), 'slot': (515, 68, 73, 67),
         'close': (515, 146, 50, 46), 'avatar': (101, 238, 85, 80), 'bar1': (338, 180, 168, 24), 'bar2': (338, 212, 168, 20),
         'title': (200, 248, 199, 39), 'knob': (416, 245, 31, 43), 'toggle': (466, 248, 84, 37), 'dot': (562, 254, 26, 23)}

def tas(p):
    r, g, b, a = p
    return a > 0 and max(r, g, b) - min(r, g, b) < 34 and max(r, g, b) > 84

def koyu(p):
    r, g, b, a = p
    return (int(r * 0.39), int(g * 0.41), int(b * 0.45), a) if tas(p) else p

kit = Image.open(os.path.join(SRC, 'arayuz', 'kit.png')).convert('RGBA')
for ad, (x, y, w, h) in PARCA.items():
    ham = kit.crop((x, y, x + w, y + h))
    im = ham.copy(); px = im.load()
    for j in range(h):
        for i in range(w): px[i, j] = koyu(px[i, j])
    if ad == 'avatar':
        # Yüzsüz hâli de saklanır: joystick'in tabanı ve topuzu aynı çerçevedir
        im.save(os.path.join(OUT, 'ui_ring.png'))
        # İçteki taş daire: merkezden taşan taş pikselleri. Oraya kahramanın yüzü gelir.
        hp = ham.load()
        ic = set(); kuyruk = [(w // 2, h // 2)]
        while kuyruk:
            i, j = kuyruk.pop()
            if (i, j) in ic or not (0 <= i < w and 0 <= j < h) or not tas(hp[i, j]): continue
            ic.add((i, j)); kuyruk += [(i + 1, j), (i - 1, j), (i, j + 1), (i, j - 1)]
        xs = [i for i, _ in ic]; ys = [j for _, j in ic]
        l, t, r, b = min(xs), min(ys), max(xs) + 1, max(ys) + 1
        yuz = Image.open(os.path.join(SRC, 'portre', 'hero.png')).convert('RGBA')
        # Portrenin üst-orta kısmı (yüz) dairenin boyutunda kesilir; ölçeklenmez
        fw, fh = r - l, b - t
        fx = (yuz.width - fw) // 2
        yuz = yuz.crop((fx, 0, fx + fw, fh))
        yp = yuz.load()
        for (i, j) in ic:
            q = yp[i - l, j - t]
            px[i, j] = q if q[3] > 0 else (20, 24, 32, 255)
        print('  yüz', (fw, fh), 'merkez', ((l + r) / 2, (t + b) / 2))
    im.save(os.path.join(OUT, 'ui_' + ad + '.png'))
    print('ui_' + ad, im.size)
