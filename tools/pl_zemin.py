"""Zemin karolarını ve süs nesnelerini oyunun kullandığı hâle getirir.
- ground.png: PixelLab Wang setindeki 16 karo, köşe koduna göre yan yana dizilir.
  Kod = KB*8 + KD*4 + GB*2 + GD (köşe çimense 1, topraksa 0); karo x = kod * 32. Sonuna aynalı çeşitler eklenir.
- prop_<ad>.png: nesnenin boş kenarları kırpılır (alt kenar nesnenin tabanı olur).
  tasarim/pixellab/ruzgar/<ad>/ klasörü varsa (rüzgârda sallanma kareleri) görsel, kareleri yan yana dizili bir şerit olur:
  bütün kareler aynı kutuyla kırpılır, kare sayısı RUZGAR_KARE'dir.
Kullanım: python3 tools/pl_zemin.py [zemin]   (depo kökünden; zemin = tasarim/pixellab/zemin altındaki klasör)"""
import json, os, sys
from PIL import Image

KOK = os.path.join(os.path.dirname(__file__), '..')
SRC = os.path.join(KOK, 'tasarim', 'pixellab')
CIKTI = os.path.join(KOK, 'app', 'src', 'main', 'res', 'drawable-nodpi')

# Oyunda kullanılan zemin seti (adaylar yan klasörlerde durur)
ZEMIN = sys.argv[1] if len(sys.argv) > 1 else ''
RUZGAR_KARE = 8
meta = json.load(open(os.path.join(SRC, 'zemin', ZEMIN, 'meta.json'), encoding='utf-8'))
sheet = Image.open(os.path.join(SRC, 'zemin', ZEMIN, 'sheet.png')).convert('RGBA')
T = meta['tile_size']['width']
out = Image.new('RGBA', (T * 16, T), (0, 0, 0, 0))
seen = set()
for t in meta['tileset_data']['tiles']:
    c = t['corners']
    code = sum(bit for key, bit in (('NW', 8), ('NE', 4), ('SW', 2), ('SE', 1)) if c[key] == 'upper')
    b = t['bounding_box']
    out.paste(sheet.crop((b['x'], b['y'], b['x'] + b['width'], b['y'] + b['height'])), (code * T, 0))
    seen.add(code)
assert seen == set(range(16)), sorted(seen)
# Tekrar hissini kırmak için düz çimen (15) ve düz toprak (0) karolarının aynalanmış hâlleri eklenir:
# 16-18 çimen (yatay, dikey, ikisi), 19-21 toprak. Ayna kenarları yine kendisiyle uyuşur.
wide = Image.new('RGBA', (T * 22, T), (0, 0, 0, 0))
wide.paste(out, (0, 0))
i = 16
for code in (15, 0):
    tile = out.crop((code * T, 0, (code + 1) * T, T))
    for flip in (tile.transpose(Image.FLIP_LEFT_RIGHT), tile.transpose(Image.FLIP_TOP_BOTTOM), tile.transpose(Image.ROTATE_180)):
        wide.paste(flip, (i * T, 0)); i += 1
out = wide
out.save(os.path.join(CIKTI, 'ground.png'))
print('ground', out.size)

for f in sorted(os.listdir(os.path.join(SRC, 'nesne'))):
    ad = f[:-4]
    wind = os.path.join(SRC, 'ruzgar', ad)
    if os.path.isdir(wind):
        frames = [Image.open(os.path.join(wind, '%d.png' % i)).convert('RGBA') for i in range(RUZGAR_KARE)]
        box = None
        for im in frames:
            b = im.getbbox()
            box = b if box is None else (min(box[0], b[0]), min(box[1], b[1]), max(box[2], b[2]), max(box[3], b[3]))
        w = box[2] - box[0]; h = box[3] - box[1]
        im = Image.new('RGBA', (w * RUZGAR_KARE, h), (0, 0, 0, 0))
        for i, fr in enumerate(frames):
            im.paste(fr.crop(box), (i * w, 0))
        print('prop_' + ad, (w, h), 'x', RUZGAR_KARE, 'kare')
    else:
        im = Image.open(os.path.join(SRC, 'nesne', f)).convert('RGBA')
        im = im.crop(im.getbbox())
        print('prop_' + ad, im.size)
    im.save(os.path.join(CIKTI, 'prop_' + f))

# Eşyalar ve arayüz simgeleri (tasarim/pixellab/esya): boş kenarları kırpılır, adıyla kaydedilir.
for f in sorted(os.listdir(os.path.join(SRC, 'esya'))):
    im = Image.open(os.path.join(SRC, 'esya', f)).convert('RGBA')
    im = im.crop(im.getbbox())
    # Oyun alanında kahramana göre fazla büyük duranlar yarıya indirilir (sikkenin büyüğü arayüz simgesi olarak kalır)
    if f == 'px_spark.png':
        im = im.resize((im.width // 2, im.height // 2), Image.NEAREST)
    if f == 'px_coin.png':
        small = im.resize((im.width // 2, im.height // 2), Image.NEAREST)
        small.save(os.path.join(CIKTI, 'px_coin_small.png'))
    im.save(os.path.join(CIKTI, f))
    print(f[:-4], im.size)

# Kare kare animasyonlar (tasarim/pixellab/kare/<ad>/<n>.png): bütün kareler aynı kutuyla kırpılıp yan yana dizilir.
for ad in sorted(os.listdir(os.path.join(SRC, 'kare'))):
    d = os.path.join(SRC, 'kare', ad)
    frames = [Image.open(os.path.join(d, '%d.png' % i)).convert('RGBA') for i in range(len(os.listdir(d)))]
    if ad == 'fx_bolt':
        # Şimşeğin çevresindeki koyu hale silinir: yalnız parlak çizgi kalır
        for fr in frames:
            q = fr.load()
            for y in range(fr.height):
                for x in range(fr.width):
                    r, g, b, a = q[x, y]
                    if a and r + g + b < 330:
                        q[x, y] = (0, 0, 0, 0)
    box = None
    for im in frames:
        b = im.getbbox()
        box = b if box is None else (min(box[0], b[0]), min(box[1], b[1]), max(box[2], b[2]), max(box[3], b[3]))
    w = box[2] - box[0]; h = box[3] - box[1]
    im = Image.new('RGBA', (w * len(frames), h), (0, 0, 0, 0))
    for i, fr in enumerate(frames):
        im.paste(fr.crop(box), (i * w, 0))
    im.save(os.path.join(CIKTI, ad + '.png'))
    print(ad, (w, h), 'x', len(frames), 'kare')

# Sol üstteki gösterge (altın halkalı yuvarlak portre madalyonu + sağa uzanan ok uçlu can ve ruh çubukları,
# PixelLab'de tek görsel olarak çizildi): boş kenarlar kırpılır ve kahramanın yüzü madalyonun iç dairesine yerleştirilir
# (yalnız dairenin içindeki düz zemin pikselleri değişir, altın halka olduğu gibi kalır). Çubukların içi oyunda boyanır.
hud = Image.open(os.path.join(SRC, 'portre', 'hud.png')).convert('RGBA')
hud = hud.crop(hud.getbbox())
assert hud.size == (207, 64), hud.size
face = Image.open(os.path.join(SRC, 'portre', 'hero.png')).convert('RGBA')
px = hud.load(); fp = face.load()
CX, CY, R = 29.5, 30.5, 19.6
for y in range(hud.height):
    for x in range(56):
        r, g, b, a = px[x, y]
        d2 = (x - CX) ** 2 + (y - CY) ** 2
        gold = r > b + 40 and r > 110
        # İçte her şey (zeminin benekleri dahil), halkanın dibinde yalnız açık zemin pikselleri değişir: halkanın iç gölgesi kalır
        if a and not gold and (d2 <= 17.2 ** 2 or (d2 <= R * R and r + g + b >= 120)):
            fx, fy = x - 30 + 32, y - 31 + 25   # portredeki yüzün ortası dairenin ortasına gelir
            q = fp[fx, fy] if 0 <= fx < 64 and 0 <= fy < 64 else (0, 0, 0, 0)
            px[x, y] = q if q[3] else (11, 18, 14, 255)
hud.save(os.path.join(CIKTI, 'px_hud.png'))
print('px_hud', hud.size)

# Yetenek simgeleri (tasarim/pixellab/yetenek/<n>.png, World'deki yetenek sırasıyla): 32x32 tuvalde ortalanır.
for f in sorted(os.listdir(os.path.join(SRC, 'yetenek'))):
    im = Image.open(os.path.join(SRC, 'yetenek', f)).convert('RGBA')
    im = im.crop(im.getbbox())
    out = Image.new('RGBA', (32, 32), (0, 0, 0, 0))
    out.paste(im, ((32 - im.width) // 2, (32 - im.height) // 2))
    out.save(os.path.join(CIKTI, 'skill_' + f))
print('skill', len(os.listdir(os.path.join(SRC, 'yetenek'))))

# Yetenek efektleri (tasarim/pixellab/efekt): boş kenarları kırpılır, adıyla kaydedilir. Kılıç ve balta oyunda döndürülür.
for f in sorted(os.listdir(os.path.join(SRC, 'efekt'))):
    im = Image.open(os.path.join(SRC, 'efekt', f)).convert('RGBA')
    im = im.crop(im.getbbox())
    if f == 'fx_aura.png':
        # Halenin ortasındaki koyu dolgu saydamlaştırılır: yalnız alev halkası belirgin kalır, içi hafif gölge olur
        q = im.load()
        for y in range(im.height):
            for x in range(im.width):
                r, g, b, a = q[x, y]
                if a and g < 110:
                    q[x, y] = (r, g, b, 70)
    im.save(os.path.join(CIKTI, f))
    print(f[:-4], im.size)
