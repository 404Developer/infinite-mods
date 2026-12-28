"""Make isolated Chime instrument samples and effects. Each key has its own mono
48 kHz event. The game applies the requested pitch to a single reference sample.
Run python tools/sound/glyph.py with the pack's normal sound toolchain.
"""
import json
import numpy as np
from build import ROOT, RATE, seconds, faded, band, peak, write_event, write_ogg

RES = ROOT / "mods/glyph/src/main/resources"
# Register, ring time in seconds and partials of each plucked or struck body.
BODIES = {
    "harp": (1, .265, (1, 2, 3.001, 4.008, 5.018, 6.025)),
    "guitar": (.5, .33, (1, 2, 3, 4, 6, 7, 9)),
    "bass": (.25, .24, (1, 2, 3, 4, 5)),
    "bell": (4, .41, (1, 1.003, 2.43, 3.85, 5.27)),
    "chime": (4, .55, (1, 2.69, 4.11, 5.33)),
    "xylophone": (4, .09, (1, 3.98, 6.25)),
    "iron_xylophone": (1, .26, (1, 2.76, 5.4, 8.92)),
    "cow_bell": (2, .13, (1, 1.44, 2.07, 2.86, 4.71)),
    "banjo": (1, .132, (1, 2.01, 3.025, 4.026, 5.05, 7)),
    "pling": (1, .28, (1, 2, 4, 6)),
    "bit": (1, .18, tuple(range(1, 20, 2))),
    "flute": (2, .34, (1, 2, 3, 4)),
    "didgeridoo": (.25, .23, (1, 2, 4, 5, 7, 8, 10, 12)),
}


def synthesize():
    rng = np.random.default_rng(722806)
    for key, (register, ring, ratios) in BODIES.items():
        t = seconds(round(RATE * min(5 * ring, 2)))
        phase = 2 * np.pi * 369.99442 * register * t
        if key == "flute":
            phase += .11 * np.sin(2 * np.pi * 5.4 * t)
        if key == "didgeridoo":
            phase += .43 * np.sin(2 * np.pi * 7.0 * t)
        part = sum(np.sin(phase * r) * np.exp(-t * (1 + .39 * i) / ring) / (1 + i)
                   for i, r in enumerate(ratios))
        if key == "bit":
            part = np.tanh(3 * part)
        noise = band(rng.standard_normal(len(t)), 1500, 6500)
        if key == "flute":
            part += .12 * noise * np.exp(-t * 6)
        else:
            part += .21 * noise * np.exp(-t * 130)
        yield key, faded(part, .032 if key == "flute" else .002, .065)

    t = seconds(round(RATE * .41))
    noise = rng.standard_normal(len(t))
    kick = np.sin(2*np.pi*(64*t - .99*np.exp(-t*115)))
    yield "basedrum", kick*np.exp(-t*13)
    yield "snare", (.78*band(noise, 990, 8900) + .31*np.sin(2*np.pi*191*t))*np.exp(-t*19)
    yield "hat", band(noise, 5700, 11800)*np.exp(-t*38)
    yield "custom_head", (kick + band(noise, 550, 1100))*np.exp(-t*42)

    t = seconds(RATE)
    noise = rng.standard_normal(RATE)
    breath = band(noise, 2230, 8500)
    yield "creeper", breath * np.sin(np.pi*t)**1.6
    for key, hz, formant in (("dragon", 62, 390), ("zombie", 93, 568), ("piglin", 181, 860)):
        buzz = np.tanh(4*np.sin(2*np.pi*hz*(t-.12*t*t)+.6*np.sin(42*t)))
        growl = band(buzz+.34*noise, formant*.65, formant*1.6)
        yield key, (.6*buzz+growl)*np.sin(np.pi*t)**2*np.exp(-t*1.8)
    for key, hz in (("skeleton", 1071), ("wither_skeleton", 595)):
        rattle = np.zeros_like(t)
        for start in (0, .057, .125, .158):
            u = np.maximum(0, t-start)
            rattle += np.sin(u*2*np.pi*hz*rng.uniform(.82, 1.2))*np.exp(-u*83)
        yield key, rattle + .28 * breath * np.exp(-t*12)


if __name__ == "__main__":
    names = set()
    for key, signal in synthesize():
        output = peak(faded(signal, .001, .025), -6)
        assert np.isfinite(output).all() and np.max(abs(output)) > .45
        assert key not in names
        names.add(key)
        file = f"Sounds/Infinite/Glyph/Note_{key.title()}.ogg"
        write_ogg(RES / "Common" / file, output)
        write_event("SFX_Glyph_Note_" + key.title(), [file], "SFX_Attn_Quiet", -4,
                    pitch=0, max_instance=16, wobble_db=0, folder=RES / "Server/Audio/SoundEvents/Infinite/Glyph")
        event = RES / "Server/Audio/SoundEvents/Infinite/Glyph" / f"SFX_Glyph_Note_{key.title()}.json"
        metadata = json.loads(event.read_text(encoding="utf-8"))
        metadata["MaxDistance"] = 48
        event.write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8", newline="\n")
    assert len(names) == 23
    print(f"Generated {len(names)} original Chime voices")
