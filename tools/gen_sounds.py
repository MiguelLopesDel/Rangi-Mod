"""Synthesises the Cosmic Eye sound effects (original, procedurally generated).

Usage: python3 tools/gen_sounds.py src/main/resources/assets/rangi/sounds
Needs ffmpeg with libvorbis. Writes mono .ogg files (mono = positional in Minecraft).
"""
import os
import subprocess
import sys
import tempfile
import wave

import numpy as np

SR = 44100
rng = np.random.default_rng(42)


def t_axis(seconds):
    return np.arange(int(SR * seconds)) / SR


def sweep(f0, f1, seconds, curve=1.0):
    t = t_axis(seconds)
    f = f0 + (f1 - f0) * (t / seconds) ** curve
    return np.sin(2 * np.pi * np.cumsum(f) / SR)


def env(n, attack, decay):
    t = np.arange(n) / SR
    a = np.clip(t / max(attack, 1e-4), 0, 1)
    return a * np.exp(-np.clip(t - attack, 0, None) / decay)


def lowpass(x, cutoff):
    a = np.exp(-2 * np.pi * cutoff / SR)
    y = np.zeros_like(x)
    acc = 0.0
    for i, v in enumerate(x):
        acc = (1 - a) * v + a * acc
        y[i] = acc
    return y


def highpass(x, cutoff):
    return x - lowpass(x, cutoff)


def place(buf, sig, at):
    i = int(at * SR)
    end = min(len(buf), i + len(sig))
    buf[i:end] += sig[:end - i]


def reverb(x, seconds=1.0, mix=0.3):
    n = int(SR * seconds)
    ir = rng.normal(0, 1, n) * np.exp(-np.arange(n) / (SR * seconds / 5))
    ir = lowpass(ir, 6000)
    wet = np.convolve(x, ir)
    wet = np.pad(wet, (0, len(x) + n - len(wet)))[:len(x) + n]
    wet /= np.max(np.abs(wet)) + 1e-9
    out = np.concatenate([x, np.zeros(n)])
    return out * (1 - mix) + wet * mix * np.max(np.abs(x))


def shimmer(seconds, freqs, decay, amp):
    t = t_axis(seconds)
    out = np.zeros_like(t)
    for f in freqs:
        vib = 1 + 0.004 * np.sin(2 * np.pi * (5 + rng.random() * 3) * t)
        out += np.sin(2 * np.pi * f * vib * t + rng.random() * 6.28) * (0.5 + rng.random() * 0.5)
    return out * np.exp(-t / decay) * amp / len(freqs)


def fire():
    total = 2.2
    buf = np.zeros(int(SR * total))
    # charge: rising whine with tremolo
    ch = sweep(260, 1500, 0.22, 1.6) * np.linspace(0, 1, int(SR * 0.22)) ** 2
    ch *= 0.6 + 0.4 * np.sin(2 * np.pi * 38 * t_axis(0.22))
    place(buf, ch * 0.35, 0.0)
    hit = 0.22
    # body thump
    th = sweep(110, 32, 0.7, 0.5) * env(int(SR * 0.7), 0.004, 0.22)
    place(buf, np.tanh(th * 3.0) * 0.9, hit)
    # energy zap: FM laser sweeping down
    n = int(SR * 0.45)
    t = t_axis(0.45)
    car = 2600 * np.exp(-t * 6) + 220
    mod = np.sin(2 * np.pi * np.cumsum(car * 0.5) / SR) * 3.0
    zap = np.sin(2 * np.pi * np.cumsum(car) / SR + mod) * env(n, 0.002, 0.12)
    place(buf, zap * 0.45, hit)
    # crackling noise burst
    nz = highpass(rng.normal(0, 1, int(SR * 0.4)), 1800) * env(int(SR * 0.4), 0.001, 0.07)
    place(buf, nz * 0.35, hit)
    # crystalline cosmic tail
    place(buf, shimmer(1.8, [1567, 1975, 2349, 2637, 3136, 3951], 0.55, 0.5), hit + 0.02)
    out = reverb(buf, 1.1, 0.35)
    return out


def impact():
    total = 1.6
    buf = np.zeros(int(SR * total))
    boom = sweep(75, 28, 0.9, 0.6) * env(int(SR * 0.9), 0.003, 0.3)
    place(buf, np.tanh(boom * 2.5) * 0.9, 0.0)
    nz = lowpass(rng.normal(0, 1, int(SR * 0.6)), 900) * env(int(SR * 0.6), 0.002, 0.15)
    place(buf, nz * 1.6, 0.0)
    # sparse electric crackles
    for _ in range(40):
        at = rng.random() ** 2 * 0.8
        click = highpass(rng.normal(0, 1, 300), 3000) * np.exp(-np.arange(300) / 40)
        place(buf, click * 0.25 * (1 - at), at)
    place(buf, shimmer(1.4, [1046, 1397, 1661, 2093, 2794], 0.4, 0.35), 0.01)
    return reverb(buf, 0.9, 0.3)


def write_ogg(sig, path):
    sig = sig / (np.max(np.abs(sig)) + 1e-9) * 0.89
    fade = int(SR * 0.05)
    sig[-fade:] *= np.linspace(1, 0, fade)
    pcm = (sig * 32767).astype(np.int16)
    with tempfile.NamedTemporaryFile(suffix=".wav", delete=False) as tmp:
        wav_path = tmp.name
    with wave.open(wav_path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", wav_path, "-c:a", "libvorbis", "-q:a", "6", path], check=True)
    os.unlink(wav_path)


def main(out_dir):
    write_ogg(fire(), os.path.join(out_dir, "cosmic_eye_fire.ogg"))
    write_ogg(impact(), os.path.join(out_dir, "cosmic_eye_impact.ogg"))


if __name__ == "__main__":
    main(sys.argv[1])
