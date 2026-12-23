"""Render Bloop's short notification motifs as mono PCM. Run with Python 3."""
from array import array
from math import exp, sin, tanh, tau
from pathlib import Path
import sys
import wave

RATE = 44100
RAW = Path(__file__).resolve().parents[1] / "core-system/src/main/res/raw"


def render(name, notes, length, brightness):
    samples = []
    for i in range(round(length * RATE)):
        t = i / RATE
        mix = 0
        for start, hz, gain in notes:
            u = t - start
            if u < 0:
                continue
            # Short upward scoop, warm body, and a faster fading glass overtone.
            phase = tau * hz * (u - .0016 * (1 - exp(-u * 85)))
            body = sin(phase) + .18 * sin(phase * 2) + .08 * sin(phase * 3)
            sparkle = brightness * exp(-u * 18) * sin(phase * 3.01)
            mix += gain * min(1, u / .005) * exp(-u * 7) * (body + sparkle)
        samples.append(tanh(mix * 1.55) * min(1, (length - t) / .06))
    scale = 29100 / max(map(abs, samples))
    pcm = array('h', (round(x * scale) for x in samples))
    if sys.byteorder != 'little':
        pcm.byteswap()
    with wave.open(str(RAW / (name + '.wav')), 'wb') as out:
        out.setparams((1, 2, RATE, 0, 'NONE', 'NONE'))
        out.writeframes(pcm.tobytes())


if __name__ == '__main__':
    render('sfx_notif_chime', [(0, 659, .85), (.115, 988, .78), (.235, 1318, .65), (.235, 659, .32)], .69, .27)
    render('sfx_notif_drop', [(0, 880, .85), (.145, 587, 1)], .56, .08)
    render('sfx_notif_star', [(0, 784, .95), (.09, 988, .8), (.18, 1175, .8), (.30, 1568, .55), (.30, 784, .45)], .78, .38)
