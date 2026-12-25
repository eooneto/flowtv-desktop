"""Cria todos os sons do Nite do zero (sem gravações de terceiros). Uso: python3 gerar.py  (precisa de numpy e ffmpeg)"""
import subprocess, os
import numpy as np

SR = 48000
rng = np.random.default_rng(7)
HERE = os.path.dirname(os.path.abspath(__file__))
NAMES = {'C': 0, 'C#': 1, 'D': 2, 'D#': 3, 'E': 4, 'F': 5, 'F#': 6, 'G': 7, 'G#': 8, 'A': 9, 'A#': 10, 'B': 11}
hz = lambda n: 440 * 2 ** ((NAMES[n[:-1]] + 12 * (int(n[-1]) + 1) - 69) / 12)
t_ = lambda s: np.arange(int(s * SR)) / SR
smooth = lambda x: (lambda c: c * c * (3 - 2 * c))(np.clip(x, 0, 1))

def pan(x, p):
    a = (p + 1) * np.pi / 4
    return np.stack([x * np.cos(a), x * np.sin(a)]) * 1.2

def band(x, lo, hi, order=2):
    """Filtro suave no domínio da frequência."""
    f = np.fft.rfftfreq(x.shape[-1], 1 / SR); f[0] = 1e-3
    g = 1 / np.sqrt(1 + (f / hi) ** (2 * order))
    if lo: g = g / np.sqrt(1 + (lo / f) ** (2 * order))
    return np.fft.irfft(np.fft.rfft(x) * g, x.shape[-1])

def room(seconds, bright=4200):
    n = int(seconds * SR); t = np.arange(n) / SR
    ir = band(rng.standard_normal((2, n)), 180, bright, 1) * np.exp(-6.9 * t / seconds) * smooth(t / .025)
    return ir / np.sqrt((ir ** 2).sum(-1, keepdims=True))

def reverb(x, ir, wet, circular=False):
    n = x.shape[1] if circular else x.shape[1] + ir.shape[1]
    k = np.zeros((2, n)); 
    for i in range(0, ir.shape[1], n): k[:, :ir[:, i:i + n].shape[1]] += ir[:, i:i + n]
    y = np.fft.irfft(np.fft.rfft(x, n) * np.fft.rfft(k, n), n)
    dry = np.zeros((2, n)); dry[:, :x.shape[1]] = x
    return dry + wet * y

def pad(f, dur, bright=1.0):
    """Cordas sintéticas: vozes levemente desafinadas, agudos entrando e saindo devagar."""
    t = t_(dur); out = np.zeros((2, len(t)))
    env = smooth(t / 2.6) * smooth((dur - t) / 3.6)
    for cents, p in ((-7, -.8), (-3, .5), (0, 0), (4, -.4), (8, .8)):
        v = np.zeros(len(t)); ff = f * 2 ** (cents / 1200)
        for k in range(1, 13):
            if ff * k > 7000: break
            v += np.sin(2 * np.pi * ff * k * t + rng.uniform(0, 6.28)) * k ** -1.25 * np.exp(-ff * k / (1100 * bright)) * env ** (1 + .22 * k)
        out += pan(v, p)
    return out * .2

def key(f, dur=3.0, soft=1.0):
    """Tecla macia, entre piano elétrico e sino."""
    t = t_(dur)
    x = np.sin(2 * np.pi * f * t + 1.1 * soft * np.exp(-t * 7) * np.sin(2 * np.pi * f * 2 * t)) * np.exp(-t * 2.1)
    x += .16 * soft * np.sin(2 * np.pi * f * 4.003 * t) * np.exp(-t * 9)
    return x * smooth(t / .006) * smooth((dur - t) / .4)

def tick(f, decay=38, dur=.22):
    t = t_(dur)
    x = np.sin(2 * np.pi * f * t) * np.exp(-t * decay) + .3 * np.sin(2 * np.pi * f * 2.76 * t) * np.exp(-t * decay * 2.4)
    return x * smooth(t / .0015) * smooth((dur - t) / .03)

def air(dur, rise, lo=300, hi=6000):
    """Sopro de ar: ruído com o brilho abrindo ou fechando."""
    n = int(dur * SR); t = np.arange(n) / dur / SR
    a, b, c = band(rng.standard_normal((2, n)), lo, hi * .15), band(rng.standard_normal((2, n)), lo, hi * .45), band(rng.standard_normal((2, n)), lo * 3, hi)
    s = t if rise else 1 - t
    x = a * (1 - s) + b * np.sin(np.pi * s) + c * s ** 2 * .6
    return x * np.sin(np.pi * np.clip(t, 0, 1) ** (1.5 if rise else .6)) ** 2

def boom(f=55, dur=2.2):
    t = t_(dur)
    return np.sin(2 * np.pi * (f * t + 9 * (1 - np.exp(-t * 14)) / 14 * 2)) * np.exp(-t * 2.4) * smooth(t / .012) * smooth((dur - t) / .5)

def add(mix, x, at, gain=1.0, circular=False):
    if x.ndim == 1: x = np.stack([x, x])
    i = int(at * SR); n = mix.shape[1]
    if circular:
        idx = (i + np.arange(x.shape[1])) % n
        np.add.at(mix[0], idx, x[0] * gain); np.add.at(mix[1], idx, x[1] * gain)
    else:
        m = min(x.shape[1], n - i); mix[:, i:i + m] += x[:, :m] * gain

def save(name, x, peak, q=6, fade=.05):
    x = band(x, 28, 16000)
    if fade: x = x * smooth((x.shape[1] - np.arange(x.shape[1])) / SR / fade)
    x = x / np.abs(x).max() * peak
    x = np.tanh(x * 1.1) / 1.1
    subprocess.run(['ffmpeg', '-y', '-loglevel', 'error', '-f', 'f32le', '-ar', str(SR), '-ac', '2', '-i', '-', '-map_metadata', '-1', '-c:a', 'libvorbis', '-q:a', str(q), f'{HERE}/{name}.ogg'],
                   input=x.T.astype('<f4').tobytes(), check=True)

def music():
    """Oito acordes de 7 s em ré maior. Tudo que passa do fim volta para o começo, então repete sem emenda."""
    bar = 7.0
    chords = [('D2', 'A3 D4 E4 F#4'), ('B1', 'F#3 B3 D4 A4'), ('G1', 'G3 B3 D4 F#4'), ('A1', 'A3 D4 E4 B4'),
              ('D2', 'F#3 A3 C#4 E4'), ('F#1', 'A3 C#4 E4 F#4'), ('G1', 'B3 D4 F#4 A4'), ('A1', 'G3 B3 D4 E4')]
    tune = [[(.6, 'F#5'), (3.2, 'E5')], [(.6, 'D5'), (2.4, 'F#5'), (4.9, 'A5')], [(1.3, 'B5'), (4.1, 'F#5')], [(.6, 'E5'), (4.1, 'D5')],
            [(.6, 'C#6'), (2.4, 'A5')], [(1.3, 'E5'), (4.1, 'F#5'), (5.8, 'A5')], [(.6, 'D6'), (3.2, 'B5')], [(.6, 'A5'), (3.2, 'E5')]]
    mix = np.zeros((2, int(bar * 8 * SR))); plucks = np.zeros_like(mix)
    for i, (bass, notes) in enumerate(chords):
        at = i * bar; notes = notes.split()
        for n in notes: add(mix, pad(hz(n), bar + 3.6, 1.25 if i > 3 else 1), at - 1.6, .2, True)
        t = t_(bar + 2); b = hz(bass)
        low = (np.sin(2 * np.pi * b * t) + .35 * np.sin(4 * np.pi * b * t) + .12 * np.sin(6 * np.pi * b * t)) * smooth(t / 1.2) * smooth((bar + 2 - t) / 2.4)
        add(mix, low, at - .6, .13, True)
        for j in range(16):
            n = hz(notes[(j * 3 + i) % 4]) * (2 if j % 4 == 3 else 1)
            add(plucks, pan(tick(n, 11, .7), .7 * np.sin(j * 1.9)), at + j * bar / 16, .035 * (.55 + .45 * np.sin((i * 16 + j) / 128 * 2 * np.pi - 1.5)), True)
        for when, n in tune[i]:
            x = key(hz(n), 3.4, .7)
            for e in range(5): add(plucks, pan(x, (-.55, .55)[e % 2] if e else .1), at + when + e * bar / 16 * 1.5, .085 * .42 ** e, True)
    n = mix.shape[1]; t = np.arange(n) / n
    sea = band(rng.standard_normal((2, n)), 250, 1500, 1) * (.35 + .65 * np.sin(np.pi * t * 6) ** 4) * .02
    out = reverb(mix + sea, room(4.5, 3000), .5, True) + reverb(plucks, room(5.5, 5000), .9, True)
    save('guia', out, .72, 5, 0)

def effects():
    small, hall = room(.7, 6500), room(3.6, 5200)
    m = np.zeros((2, int(.3 * SR))); add(m, pan(tick(hz('A5'), 44), 0), 0, .8); add(m, pan(tick(hz('D6'), 60), .1), .012, .3)
    save('toque', reverb(m, small, .22), .5)
    m = np.zeros((2, int(1.3 * SR))); add(m, air(.62, True), 0, .5); add(m, pan(key(hz('A5'), .9, .6), -.25), .17, .36); add(m, pan(key(hz('D6'), .9, .6), .25), .27, .42)
    save('avancar', reverb(m, hall, .4), .6)
    m = np.zeros((2, int(1.2 * SR))); add(m, air(.55, False), 0, .4); add(m, pan(key(hz('D6'), .8, .5), .25), .05, .3); add(m, pan(key(hz('A5'), .8, .5), -.25), .15, .34)
    save('voltar', reverb(m, hall, .35), .5)
    m = np.zeros((2, int(.9 * SR))); add(m, key(hz('E4'), .5, 1), 0, .6); add(m, key(hz('D#4'), .6, 1), .13, .6)
    save('erro', reverb(m, small, .3), .5)
    m = np.zeros((2, int(5 * SR))); add(m, air(1.7, True, 200, 5000), 0, .55); add(m, boom(), 1.35, 1.1)
    for i, n in enumerate('D3 A3 D4 F#4 A4 E5'.split()): add(m, pad(hz(n), 4.4 - .1 * i, 2), .5, .2)
    for i, n in enumerate('D5 A5 E6'.split()): add(m, pan(key(hz(n), 2.6, .8), (-.5, .5, 0)[i]), 1.38 + i * .11, .3)
    save('abrir', reverb(m, hall, .6), .85, fade=1.2)
    m = np.zeros((2, int(5 * SR))); add(m, air(.8, True, 300, 7000), 0, .4); add(m, boom(73.4), .72, 1.0)
    for i, n in enumerate('D5 F#5 A5 C#6 D6 F#6'.split()): add(m, pan(key(hz(n), 2.8, .9), (-.6, .6)[i % 2] * (1 - i / 7)), .3 + i * .085, .3)
    for n in 'D3 A3 D4 F#4 A4 C#5'.split(): add(m, pad(hz(n), 4.2, 2.4) , .2, .2)
    save('concluir', reverb(m, hall, .6), .85, fade=1.2)

if __name__ == '__main__':
    effects(); music()
