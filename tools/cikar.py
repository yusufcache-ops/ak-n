"""Tasarım sayfalarındaki satır içi SVG'leri dosya adlarıyla ayırır. Kullanım: cikar.py <tasarım klasörü>"""
import re, sys, os
d = sys.argv[1]
out = os.path.join(d, 'svg')
names = []
for f in ['Characters', 'World', 'Icons']:
    s = open(os.path.join(d, f + '.html'), encoding='utf-8').read()
    body = s[s.find('<x-dc>'):s.find('</x-dc>')]
    for c in re.split(r'<div class="card"', body)[1:]:
        svgs = re.findall(r'<svg.*?</svg>', c, re.S)
        fn = re.findall(r'class="fn"[^>]*>([^<]*)<', c)
        if not fn or not re.fullmatch(r'[a-z0-9_]+', fn[0]): continue
        for i, svg in enumerate(svgs[:2]):
            name = fn[0] + ('_locked' if i == 1 else '')
            vb = re.search(r'viewBox="([^"]*)"', svg).group(1)
            inner = svg[svg.find('>') + 1:svg.rfind('</svg>')]
            open(os.path.join(out, name + '.svg'), 'w', encoding='utf-8').write(
                f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="{vb}">{inner}</svg>')
            names.append(name)
print(len(names), ' '.join(names))
