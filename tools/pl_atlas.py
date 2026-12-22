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

def _kareler(yol):
    if not os.path.isdir(yol): return None
    fs = sorted(os.listdir(yol), key=lambda t: int(t[:-4]))
    return [Image.open(os.path.join(yol, f)).convert('RGBA') for f in fs]

def _ornekle(kareler, n, dongu):
    """Kareleri n kareye indirir ya da çıkarır: döngüde eşit aralıklı, tek seferlikte ilk ve son kare korunur."""
    m = len(kareler)
    if m == n: return kareler
    if dongu: return [kareler[int(round(i * m / n)) % m] for i in range(n)]
    return [kareler[int(round(i * (m - 1) / (n - 1)))] for i in range(n)]

def atlas8(karakter, ad, n, kaynaklar, CELL=CELL, dongu=True, atla=None):
    """
    Sekiz yönlü atlas (satırlar YONLER sırasıyla). kaynaklar: yön -> denenecek (klasör, yön) listesi; ilk bulunan kullanılır.
    Batıya bakan yönler doğudakilerin yatay aynasıdır. atla: klasör -> baştan atılacak kare sayısı (duruş karesi).
    Her satır n kareye örneklenir (çapraz yönler başka uzunlukta üretilmiş olabilir).
    """
    kok = os.path.join(KOK, 'tasarim', 'pixellab', karakter)
    atla = atla or {}
    def bul(yon):
        for klasor, d in kaynaklar[yon]:
            k = _kareler(os.path.join(kok, klasor, d))
            if k: return _ornekle(k[atla.get(klasor, 0):], n, dongu)
        raise SystemExit(f'{ad}: {yon} için kare yok')
    ayna = {'south-west': 'south-east', 'west': 'east', 'north-west': 'north-east'}
    rows = []
    for y in YONLER:
        if y in ayna: rows.append([im.transpose(Image.FLIP_LEFT_RIGHT) for im in bul(ayna[y])])
        else: rows.append(bul(y))
    out = Image.new('RGBA', (CELL * n, CELL * 8), (0, 0, 0, 0))
    for y, r in enumerate(rows):
        for x, im in enumerate(r):
            assert im.width <= CELL and im.height <= CELL, (ad, im.size)
            out.paste(im, (x * CELL + (CELL - im.width) // 2, y * CELL + (CELL - im.height) // 2), im)
    out.save(os.path.join(CIKTI, ad + '.png'))
    print(ad, out.size, n, 'kare x 8 yön')

def yonlu(ana, capraz):
    """Ana yönler [ana] klasöründen, çaprazlar [capraz] klasöründen; çapraz yoksa yan görünüş kullanılır."""
    return {'east': [(ana, 'east')], 'south': [(ana, 'south')], 'north': [(ana, 'north')],
            'south-east': [(capraz, 'south-east'), (ana, 'east')], 'north-east': [(capraz, 'north-east'), (ana, 'east')]}

def olum():
    """Ölüm: doğu ve kuzey yandan, güney önden; çaprazlar yana düşer. Yan ölüm yoksa hepsi güneydekini kullanır."""
    return {'east': [('olum_yan', 'east'), ('olum', 'south')], 'south': [('olum', 'south')], 'north': [('olum_yan', 'north'), ('olum', 'south')],
            'south-east': [('olum_yan', 'east'), ('olum', 'south')], 'north-east': [('olum_yan', 'east'), ('olum', 'south')]}

def bes(klasor):
    """Beş yönü de üretilmiş kısa animasyonlar (bekleme, sarsılma): duruş karesi atılır."""
    return {y: [(klasor, y)] for y in ('east', 'south-east', 'south', 'north-east', 'north')}

atlas('hero/bekleme', 'hero_idle', YONLER)
atlas('hero/yuruyus', 'hero_walk', YONLER)
atlas('hero/kilic_saldirisi', 'hero_attack', YONLER)
HERO_OLUM = len(os.listdir(os.path.join(KOK, 'tasarim', 'pixellab', 'hero', 'olum', 'south')))
atlas8('hero', 'hero_death', HERO_OLUM, olum(), dongu=False)
atlas8('hero', 'hero_hurt', 4, bes('sarsilma'), atla={'sarsilma': 1})

# Canavarlar: (karakter, yürüyüş klasörü, yürüyüş karesi, saldırı klasörü, saldırı karesi, ölüm karesi, hücre, yürüyüşte atılan duruş karesi)
for kr, yur, ny, sal, ns, no, hucre, at in [
    ('skeleton', 'yuruyus', 6, 'saldiri', 9, 7, 80, 0), ('ghoul', 'yuruyus', 8, 'saldiri', 9, 7, 80, 0),
    ('wraith', 'suzulme', 6, 'saldiri', 9, 9, 80, 0), ('archer', 'yuruyus', 6, 'atis', 9, 7, 80, 0),
    ('mage', 'yuruyus', 6, 'atis', 9, 7, 80, 0), ('boss', 'yuruyus', 6, 'saldiri', 8, 7, 144, 0),
    ('wolf', 'kosu', 6, 'isirma', 9, 9, 80, 0), ('giant', 'yuruyus', 8, 'yumruk', 9, 9, 100, 1)]:
    # Çapraz kliplerin ilk karesi duruş karesidir: yürüyüş döngüsüne girmez
    atlas8(kr, kr + '_walk', ny, yonlu(yur, yur + '_capraz'), hucre, atla={yur: at, yur + '_capraz': 1})
    atlas8(kr, kr + '_attack', ns, yonlu(sal, sal + '_capraz'), hucre, dongu=False)
    atlas8(kr, kr + '_death', no, olum(), hucre, dongu=False)
for kr, hucre in (('archer', 80), ('mage', 80)):
    atlas8(kr, kr + '_idle', 4, bes('bekleme'), hucre, atla={'bekleme': 1})
for kr, hucre in (('boss', 144), ('giant', 100)):
    atlas8(kr, kr + '_hurt', 4, bes('sarsilma'), hucre, atla={'sarsilma': 1})
