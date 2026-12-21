"""Zemin karolarını ve süs nesnelerini oyunun kullandığı hâle getirir.
- ground.png: PixelLab Wang setindeki 16 karo, köşe koduna göre yan yana dizilir.
  Kod = KB*8 + KD*4 + GB*2 + GD (köşe çimense 1, topraksa 0); karo x = kod * 32. Sonuna aynalı çeşitler eklenir.
- prop_<ad>.png: nesnenin boş kenarları kırpılır (alt kenar nesnenin tabanı olur).
Kullanım: python3 tools/pl_zemin.py   (depo kökünden)"""
import json, os
from PIL import Image

KOK = os.path.join(os.path.dirname(__file__), '..')
SRC = os.path.join(KOK, 'tasarim', 'pixellab')
CIKTI = os.path.join(KOK, 'app', 'src', 'main', 'res', 'drawable-nodpi')

meta = json.load(open(os.path.join(SRC, 'zemin', 'meta.json'), encoding='utf-8'))
sheet = Image.open(os.path.join(SRC, 'zemin', 'sheet.png')).convert('RGBA')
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
    im = Image.open(os.path.join(SRC, 'nesne', f)).convert('RGBA')
    im = im.crop(im.getbbox())
    im.save(os.path.join(CIKTI, 'prop_' + f))
    print('prop_' + f[:-4], im.size)
