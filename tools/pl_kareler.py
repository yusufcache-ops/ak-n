"""get_character çıktısındaki animasyon karelerini indirir. Kullanım: pl_kareler.py <çıktı dosyası> <hedef klasör>
Hedefte <animasyon>/<yön>/<n>.png oluşur."""
import re, sys, os, subprocess
src, out = sys.argv[1], sys.argv[2]
anim = None
n = 0
for line in open(src, encoding='utf-8'):
    m = re.match(r'\s{2}(\S.*?) — .*?(\d+)f .*\[group: ([0-9a-f-]+)\]', line)
    if m:
        anim = re.sub(r'[^a-z0-9]+', '_', m.group(1).lower().replace('ü','u').replace('ı','i').replace('ş','s').replace('ç','c').replace('ö','o').replace('ğ','g')).strip('_')
        continue
    m = re.match(r'\s{4}([a-z-]+): (https://backblaze\.pixellab\.ai/\S+?\{i\}\.png\S*) \(i=0\.\.(\d+)\)', line)
    if m and anim:
        d = os.path.join(out, anim, m.group(1)); os.makedirs(d, exist_ok=True)
        for i in range(int(m.group(3)) + 1):
            p = os.path.join(d, f'{i}.png')
            subprocess.run(['curl', '-sS', '-m', '30', '-o', p, m.group(2).replace('{i}', str(i))], check=True)
            n += 1
print(n, 'kare')
