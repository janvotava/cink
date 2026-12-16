"""Synthesises the candidate "cink" sounds into build/sounds. Copy the chosen one to app/res/raw/ding.wav."""
import math, random, struct, wave

RATE = 44100
# Frequency ratio, level, decay (1/s). Pairs a few Hz apart beat like real metal.
BELL = [(1, 1, 4.5), (1.0025, .6, 4.8), (2.005, .45, 7), (2.76, .5, 9), (2.768, .3, 9.5), (5.4, .28, 16), (8.93, .12, 28)]
GLASS = [(1, 1, 5), (1.0018, .5, 5.5), (2.32, .5, 10), (4.25, .3, 18), (6.63, .16, 30)]


def strike(out, at, freq, partials, level):
    random.seed(1)
    start = int(at * RATE)
    for ratio, amp, decay in partials:
        f = freq * ratio
        if f > 16000:
            continue
        phase = random.random() * 6.28
        for i in range(len(out) - start):
            t = i / RATE
            out[start + i] += level * amp * math.exp(-decay * t) * (1 - math.exp(-t * 2500)) * math.sin(2 * math.pi * f * t + phase)
    for i in range(int(.006 * RATE)):  # the clapper
        out[start + i] += level * .35 * random.uniform(-1, 1) * math.exp(-i / RATE * 900)


def save(name, seconds, strikes):
    out = [0.0] * int(seconds * RATE)
    for s in strikes:
        strike(out, *s)
    dry = out[:]
    for delay, gain in ((.023, .22), (.037, .16), (.053, .11), (.079, .07)):  # a small room
        d = int(delay * RATE)
        for i in range(d, len(out)):
            out[i] += gain * dry[i - d]
    fade = int(.15 * RATE)
    for i in range(fade):
        out[-1 - i] *= i / fade
    peak = max(map(abs, out))
    with wave.open(f"build/sounds/{name}.wav", "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(x / peak * 29000)) for x in out))


save("1-shop-bell", 1.3, [(0, 2093, BELL, 1)])
save("2-ci-nk", 1.3, [(0, 1568, BELL, .6), (.11, 2349, BELL, 1)])
save("3-glass", 1.1, [(0, 2637, GLASS, 1)])
