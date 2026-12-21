"""PixelLab karelerinden oyunun kullandığı atlasları üretir (res/drawable-nodpi/<ad>.png).
Atlas: her hücre CELL x CELL piksel, satır = yön (YONLER sırasıyla), sütun = kare.
Küçük tuvalli kareler hücrenin ortasına yerleştirilir (PixelLab kareleri merkezden hizalar); hiçbir şey ölçeklenmez.
Kullanım: python3 tools/pl_atlas.py   (depo kökünden)"""
import os
from PIL import Image

CELL = 80
# Oyundaki yön sırası: açı / 45 derece, y aşağı doğru (0 = doğu, 2 = güney, 4 = batı, 6 = kuzey)
YONLER = ['east', 'south-east', 'south', 'south-west', 'west', 'north-west', 'north', 'north-east']
KOK = os.path.join(os.path.dirname(__file__), '..')
CIKTI = os.path.join(KOK, 'app', 'src', 'main', 'res', 'drawable-nodpi')

def atlas(kaynak, ad, yonler):
    src = os.path.join(KOK, 'tasarim', 'pixellab', kaynak)
    rows = []
    for d in yonler:
        fs = sorted(os.listdir(os.path.join(src, d)), key=lambda s: int(s[:-4]))
        rows.append([Image.open(os.path.join(src, d, f)).convert('RGBA') for f in fs])
    n = max(len(r) for r in rows)
    out = Image.new('RGBA', (CELL * n, CELL * len(rows)), (0, 0, 0, 0))
    for y, r in enumerate(rows):
        for x, im in enumerate(r):
            assert im.width <= CELL and im.height <= CELL, (ad, im.size)
            out.paste(im, (x * CELL + (CELL - im.width) // 2, y * CELL + (CELL - im.height) // 2))
    out.save(os.path.join(CIKTI, ad + '.png'))
    print(ad, out.size, n, 'kare x', len(rows), 'yön')

atlas('hero/bekleme', 'hero_idle', YONLER)
atlas('hero/yuruyus', 'hero_walk', YONLER)
atlas('hero/kilic_saldirisi', 'hero_attack', YONLER)
atlas('hero/olum', 'hero_death', ['south'])
