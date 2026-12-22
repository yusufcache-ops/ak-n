"""
Akın'ın müziklerini üretir (hazır kayıt yok; sesler burada sentezlenir): çekilen tel (lavta), yaylılar, davullar.

  python3 tools/muzik.py            -> app/src/main/res/raw/muzik_menu.ogg, muzik_oyun.ogg (kesintisiz dönen döngüler)

NOT: Oyundaki müzikler artık PixelLab'de üretilen parçalardır (tasarim/pixellab/muzik/). Bu betik onların yerine
geçen ilk sürümü üretir; çalıştırılırsa res/raw içindeki dosyaların üstüne yazar. Yedek olarak duruyor.

İki parça aynı ezgiyi paylaşır (Re minör): menüde yavaş ve yalnız, oyunda hızlı ve gergin. Döngü kesintisizdir: parçanın
sonundaki yankı kuyruğu başına eklenir, böylece baştan başlarken ses kopmaz.
"""
import numpy as np, wave, sys
SR = 44100
rng = np.random.default_rng(7)
def hz(n):  # 'D4', 'Bb3', 'C#4'
    names = {'C':0,'D':2,'E':4,'F':5,'G':7,'A':9,'B':11}
    s = names[n[0]]; i = 1
    if n[i] == '#': s += 1; i += 1
    elif n[i] == 'b': s -= 1; i += 1
    return 440.0 * 2 ** ((s - 9 + (int(n[i:]) - 4) * 12) / 12.0)

def pluck(f, dur, bright=0.5):
    """Karplus-Strong: gürültüyle dolu tel, her turda yumuşar."""
    n = int(SR / f); total = int(dur * SR)
    buf = rng.uniform(-1, 1, n)
    # parlaklık: başlangıç gürültüsünü yumuşat
    k = int(1 + (1 - bright) * 6)
    buf = np.convolve(np.r_[buf, buf[:k]], np.ones(k) / k, 'valid')[:n]
    out = np.empty(total + n)
    pos = 0
    decay = 0.996 if f < 200 else 0.994
    while pos < total:
        out[pos:pos + n] = buf
        buf = decay * 0.5 * (buf + np.roll(buf, -1))
        pos += n
    out = out[:total]
    out *= np.minimum(1, np.arange(total) / (0.002 * SR))
    return out

def bowed(f, dur, vib=5.2, depth=0.006, att=0.35, rel=0.5, bright=6):
    """Yaylı: titreşimli, yavaş giren, harmonikleri azalan ses."""
    t = np.arange(int((dur + rel) * SR)) / SR
    vibe = 1 + depth * np.sin(2 * np.pi * vib * t) * np.minimum(1, t / 0.6)
    ph = 2 * np.pi * np.cumsum(f * vibe) / SR
    out = np.zeros_like(t)
    for h in range(1, bright + 1):
        if f * h > 9000: break
        out += np.sin(ph * h + h * 0.7) / (h ** 1.35)
    env = np.minimum(1, t / att) * np.where(t > dur, np.exp(-(t - dur) / (rel / 3)), 1)
    return out * env

def drum(dur=1.6):
    t = np.arange(int(dur * SR)) / SR
    f = 46 + 40 * np.exp(-t / 0.05)
    body = np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-t / 0.45)
    skin = rng.normal(0, 1, t.size) * np.exp(-t / 0.03) * 0.15
    return body + np.convolve(skin, np.ones(40) / 40, 'same')

def lowpass(x, fc):
    a = np.exp(-2 * np.pi * fc / SR); y = np.empty_like(x); s = 0.0
    X = np.fft.rfft(x); fr = np.fft.rfftfreq(x.size, 1 / SR)
    return np.fft.irfft(X / (1 + (fr / fc) ** 2), x.size)


CHORDS = {  # kök, arpej notaları
    'Dm': ('D2', ['D3', 'A3', 'D4', 'F4', 'A3', 'D4', 'F4', 'A3']),
    'Bb': ('Bb1', ['Bb2', 'F3', 'Bb3', 'D4', 'F3', 'Bb3', 'D4', 'F3']),
    'F':  ('F2', ['F3', 'C4', 'F4', 'A4', 'C4', 'F4', 'A4', 'C4']),
    'Gm': ('G2', ['G3', 'D4', 'G4', 'Bb4', 'D4', 'G4', 'Bb4', 'D4']),
    'A':  ('A1', ['A2', 'E3', 'A3', 'C#4', 'E3', 'A3', 'C#4', 'E4']),
}
PROG = ['Dm', 'Dm', 'Bb', 'F', 'Gm', 'Dm', 'A', 'Dm']
MELODY = [  # (nota, vuruş)
    [('D4', 2), ('F4', 1), ('A4', 1)], [('G4', 1), ('F4', 1), ('E4', 2)],
    [('D4', 2), ('F4', 1), ('Bb4', 1)], [('A4', 3), ('G4', 1)],
    [('Bb4', 2), ('A4', 1), ('G4', 1)], [('F4', 2), ('D4', 2)],
    [('E4', 1), ('C#4', 1), ('E4', 1), ('A4', 1)], [('D4', 4)],
]

class Mix:
    def __init__(self, secs):
        self.n = int(secs * SR); self.L = np.zeros(self.n + 8 * SR); self.R = np.zeros(self.n + 8 * SR)
    def add(self, sig, at, gain, pan=0.0):
        i = max(0, int(at * SR)); n = min(sig.size, self.L.size - i)
        if n <= 0: return
        self.L[i:i + n] += sig[:n] * gain * (1 - max(0, pan)); self.R[i:i + n] += sig[:n] * gain * (1 + min(0, pan))

def tom(f=90, dur=0.5):
    t = np.arange(int(dur * SR)) / SR
    return np.sin(2 * np.pi * np.cumsum(f * (1 + 0.6 * np.exp(-t / 0.03))) / SR) * np.exp(-t / 0.12)

def menu(bars=16):
    """Menü: yavaş, yalnız. Lavta arpeji, çello zemini, viyola ezgisi, uzak davul, rüzgâr."""
    beat = 60.0 / 66.0
    m = Mix(bars * 4 * beat)
    for b in range(bars):
        root, arp = CHORDS[PROG[b % 8]]; t0 = b * 4 * beat
        m.add(bowed(hz(root), 4 * beat, vib=4.6, att=0.8, rel=1.2, bright=5), t0, 0.16, -0.25)
        m.add(bowed(hz(root) * 1.5, 4 * beat, vib=4.9, att=1.0, rel=1.2, bright=4), t0, 0.07, 0.25)
        for i, n in enumerate(arp):
            m.add(pluck(hz(n), 2.2, bright=0.55), t0 + i * beat / 2 + rng.normal(0, 0.008), 0.20 * (1.0 if i % 4 == 0 else 0.72), 0.3)
        # Ezgi ilk iki ölçüde susar (her turda bir nefes), ikinci turda bir oktav üstten ikinci bir ses katılır
        if b % 8 >= 2 or b >= 8:
            t = t0
            for n, beats in MELODY[b % 8]:
                m.add(bowed(hz(n), beats * beat * 0.96, vib=5.4, depth=0.007, att=0.22, rel=0.6, bright=7), t, 0.085, -0.15)
                if b >= 8: m.add(bowed(hz(n) * 2, beats * beat * 0.96, vib=5.8, depth=0.006, att=0.3, rel=0.6, bright=4), t, 0.03, 0.2)
                t += beats * beat
        m.add(drum(), t0, 0.5); m.add(drum(), t0 + 2.5 * beat, 0.22)
    wind = lowpass(rng.normal(0, 1, m.L.size), 500) * (0.5 + 0.5 * np.sin(2 * np.pi * np.arange(m.L.size) / SR / (m.n / SR / 6)))
    m.L += wind * 0.14; m.R += np.roll(wind, 3000) * 0.14
    return m

def flute(f, dur, att=0.07, rel=0.25):
    """Tahta flüt: neredeyse saf ses, hafif titreşim ve nefes."""
    t = np.arange(int((dur + rel) * SR)) / SR
    vibe = 1 + 0.004 * np.sin(2 * np.pi * 5.0 * t) * np.minimum(1, t / 0.4)
    ph = 2 * np.pi * np.cumsum(f * vibe) / SR
    tone = np.sin(ph) + 0.18 * np.sin(2 * ph) + 0.06 * np.sin(3 * ph)
    breath = lowpass(rng.normal(0, 1, t.size), 2500) * 0.6
    env = np.minimum(1, t / att) * np.where(t > dur, np.exp(-(t - dur) / (rel / 3)), 1)
    return (tone + breath) * env

def frame_drum(dur=0.7):
    """El davulu: yumuşak, kısa, derin olmayan vuruş."""
    t = np.arange(int(dur * SR)) / SR
    body = np.sin(2 * np.pi * np.cumsum(82 + 30 * np.exp(-t / 0.03)) / SR) * np.exp(-t / 0.16)
    skin = lowpass(rng.normal(0, 1, t.size) * np.exp(-t / 0.04), 1800) * 2.0
    return body + skin

def oyun(bars=32):
    """
    Oyun: aynı ezgi, ortaçağ havasında ve yumuşak. Sürekli dem (kök ve beşli), lavta arpeji, el davulu; ezgiyi tahta flüt
    çalar. Bölümler sırayla katılır, sonda sakin bir ara vardır. Sert yaylı vuruşlar ve savaş davulları yoktur.
    """
    beat = 60.0 / 92.0
    m = Mix(bars * 4 * beat)
    for b in range(bars):
        sec = b // 8          # 0: dem + lavta + el davulu, 1: + flüt, 2: + viyola (bir oktav alttan) ve ikinci lavta, 3: sakin ara
        root, arp = CHORDS[PROG[b % 8]]; t0 = b * 4 * beat
        f0 = hz(root)
        # Dem: kök ve beşli, hiç kesilmeden (çello yumuşaklığında)
        m.add(bowed(f0, 4 * beat, vib=4.4, att=0.5, rel=0.9, bright=4), t0, 0.13, -0.2)
        m.add(bowed(f0 * 1.5, 4 * beat, vib=4.7, att=0.6, rel=0.9, bright=3), t0, 0.06, 0.2)
        # Lavta: sekizlik arpej, ilk ve dördüncü vuruş belirgin
        for i, n in enumerate(arp):
            m.add(pluck(hz(n), 1.6, bright=0.5), t0 + i * beat / 2 + rng.normal(0, 0.006), 0.18 * (1.0 if i in (0, 3, 6) else 0.65), 0.3)
        # İkinci lavta: alçaktan kök, yarım ölçüde bir
        if sec == 2:
            m.add(pluck(f0 * 2, 2.0, bright=0.4), t0, 0.14, -0.35); m.add(pluck(f0 * 3, 2.0, bright=0.4), t0 + 2 * beat, 0.11, -0.35)
        # El davulu: ortaçağ dansı gibi (dum . tek tek | dum dum tek .), arada hafif
        if sec != 3:
            for i, g in ((0, 0.34), (1.5, 0.14), (2, 0.24), (3, 0.14), (3.5, 0.12)):
                m.add(frame_drum(), t0 + i * beat, g, 0.1)
        else:
            m.add(frame_drum(), t0, 0.22, 0.1)
        # Ezgi: tahta flüt
        if sec in (1, 2):
            t = t0
            for n, beats in MELODY[b % 8]:
                m.add(flute(hz(n) * 2, beats * beat * 0.92), t, 0.075, -0.1)
                if sec == 2: m.add(bowed(hz(n), beats * beat * 0.95, vib=5.4, depth=0.006, att=0.15, rel=0.4, bright=5), t, 0.05, 0.2)
                t += beats * beat
    return m

def finish(m, path):
    """Yankı ekler, kuyruğu başa sarar (kesintisiz döngü), düzeyi ayarlar ve Ogg olarak yazar."""
    import subprocess, tempfile, os
    out = []
    for x, seed in ((m.L, 1), (m.R, 2)):
        y = lowpass(reverb(x, seed=seed), 7000)
        loop = y[:m.n].copy()
        tail = y[m.n:]; k = min(tail.size, m.n)
        loop[:k] += tail[:k]
        out.append(loop)
    pk = max(np.abs(out[0]).max(), np.abs(out[1]).max())
    st = np.stack([np.tanh(c / pk * 1.4) * 0.89 for c in out], 1)
    tmp = tempfile.mktemp(suffix='.wav')
    with wave.open(tmp, 'wb') as w:
        w.setnchannels(2); w.setsampwidth(2); w.setframerate(SR); w.writeframes((st * 32767).astype('<i2').tobytes())
    subprocess.run(['ffmpeg', '-loglevel', 'error', '-y', '-i', tmp, '-codec:a', 'libvorbis', '-q:a', '4', path], check=True)
    os.remove(tmp)
    print(os.path.basename(path), round(m.n / SR, 1), 'sn', os.path.getsize(path) // 1024, 'KB')

def reverb(x, secs=3.2, wet=0.38, seed=1):
    r = np.random.default_rng(seed)
    n = int(secs * SR); t = np.arange(n) / SR
    ir = r.normal(0, 1, n) * np.exp(-t / (secs / 5.5)); ir[:int(0.012 * SR)] = 0
    ir = lowpass(ir, 3800); ir /= np.sqrt((ir ** 2).sum())
    m = 1 << int(np.ceil(np.log2(x.size + n)))
    y = np.fft.irfft(np.fft.rfft(x, m) * np.fft.rfft(ir, m), m)[:x.size + n]
    out = np.zeros(x.size + n); out[:x.size] = x * (1 - wet * 0.4); out += y * wet
    return out


if __name__ == '__main__':
    import os
    raw = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'res', 'raw')
    os.makedirs(raw, exist_ok=True)
    finish(menu(), os.path.join(raw, 'muzik_menu.ogg'))
    finish(oyun(), os.path.join(raw, 'muzik_oyun.ogg'))
