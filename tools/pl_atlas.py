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

def atlas(kaynak, ad, yonler, CELL=CELL):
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

def atlas4(kaynak, ad, CELL=CELL, atla=0):
    """Canavarlar için 4 yön: satırlar doğu, güney, batı, kuzey. Batı, doğunun yatay aynasıdır."""
    src = os.path.join(KOK, 'tasarim', 'pixellab', kaynak)
    def kareler(d):
        fs = sorted(os.listdir(os.path.join(src, d)), key=lambda s: int(s[:-4]))
        # atla: baştaki duruş karesi (döngüye girmesin diye) atlanır
        return [Image.open(os.path.join(src, d, f)).convert('RGBA') for f in fs][atla:]
    east = kareler('east')
    rows = [east, kareler('south'), [im.transpose(Image.FLIP_LEFT_RIGHT) for im in east], kareler('north')]
    n = max(len(r) for r in rows)
    out = Image.new('RGBA', (CELL * n, CELL * 4), (0, 0, 0, 0))
    for y, r in enumerate(rows):
        for x, im in enumerate(r):
            assert im.width <= CELL and im.height <= CELL, (ad, im.size)
            out.paste(im, (x * CELL + (CELL - im.width) // 2, y * CELL + (CELL - im.height) // 2))
    out.save(os.path.join(CIKTI, ad + '.png'))
    print(ad, out.size, n, 'kare x 4 yön')

atlas('hero/bekleme', 'hero_idle', YONLER)
atlas('hero/yuruyus', 'hero_walk', YONLER)
atlas('hero/kilic_saldirisi', 'hero_attack', YONLER)
atlas('hero/olum', 'hero_death', ['south'])

atlas4('skeleton/yuruyus', 'skeleton_walk')
atlas('skeleton/olum', 'skeleton_death', ['south'])
atlas4('ghoul/yuruyus', 'ghoul_walk')
atlas('ghoul/olum', 'ghoul_death', ['south'])
atlas4('wraith/suzulme', 'wraith_walk')
atlas4('skeleton/saldiri', 'skeleton_attack')
atlas4('ghoul/saldiri', 'ghoul_attack')
atlas4('wraith/saldiri', 'wraith_attack')
atlas('wraith/olum', 'wraith_death', ['south'])
atlas4('archer/yuruyus', 'archer_walk')
atlas('archer/olum', 'archer_death', ['south'])
atlas4('mage/yuruyus', 'mage_walk')
atlas('mage/olum', 'mage_death', ['south'])
# Ölüm Şövalyesi 96 piksellik karakterdir: hücresi 144 piksel
atlas4('boss/yuruyus', 'boss_walk', 144)
atlas4('boss/saldiri', 'boss_attack', 144)
atlas('boss/olum', 'boss_death', ['south'], 144)
atlas4('archer/atis', 'archer_attack')
atlas4('mage/atis', 'mage_attack')
atlas4('wolf/kosu', 'wolf_walk')
atlas4('wolf/isirma', 'wolf_attack')
atlas('wolf/olum', 'wolf_death', ['south'])
# Mezar Devi 72 piksellik karakterdir: hücresi 100 piksel
atlas4('giant/yuruyus', 'giant_walk', 100, atla=1)
atlas4('giant/yumruk', 'giant_attack', 100)
atlas('giant/olum', 'giant_death', ['south'], 100)
