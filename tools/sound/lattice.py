"""Spatial machine cues and a block-owned loop for the Charger."""

import json

import numpy as np

import build as b


def drive(rng):
    # Quiet gear mesh behind the winding. Adjacent motor pulses overlap by 100 ms.
    t = b.seconds(int(.80 * b.RATE))
    angle = 2 * np.pi * np.cumsum(112 + 2.4 * b.wobble(len(t), rng, 5)) / b.RATE
    coil = np.sin(angle) + .34 * np.sin(2 * angle) + .13 * np.sin(6 * angle)
    gears = b.band(b.pink(len(t), rng), 280, 1340)
    teeth = (1 + .21 * np.sin(2 * np.pi * 21 * t)) * b.at_rms(gears, -9)
    return b.faded(b.at_rms(coil + teeth, -18), .085, .10)


def lower(rng):
    return b.once(.39, [(0, b.thud(rng, 340), .60),
                        (.010, b.slide(rng, .325, (395, 143)), .41),
                        (.064, b.steam(rng, .24), .26)])


def strike(rng):
    # A short hard contact, the body of the press, then the spring return.
    return b.once(.49, [(0, b.thud(rng, 386), .62), (.008, b.thud(rng, 106), 1),
                        (.035, b.steam(rng, .26), .61),
                        (.086, b.slide(rng, .235, (167, 380)), .18),
                        (.315, b.thud(rng, 234), .27)])


def build_inscriber():
    root = b.ROOT / "mods/lattice/src/main/resources"
    for i, (name, source, db) in enumerate((("Run", drive, -10), ("Press", lower, -7), ("Strike", strike, -3))):
        files = []
        for variant in range(2):
            path = f"Sounds/Infinite/Lattice/Inscriber_{name}_{variant + 1}.ogg"
            b.write_ogg(root / "Common" / path, source(np.random.default_rng(8450 + i * 2 + variant)))
            files.append(path)
        b.write_event(f"SFX_Lattice_Inscriber_{name}", files, "SFX_Attn_Quiet", db,
                      pitch=.16, max_instance=5, wobble_db=.5,
                      folder=root / "Server/Audio/SoundEvents/Infinite/Lattice")


def chamber(rng):
    # Dry bearing chatter under the low air intake and a few irregular sparks.
    t=b.seconds(int(.73*b.RATE))
    flutter=b.wobble(len(t),rng,9)
    fire=b.band(b.pink(len(t),rng),145,1240)
    drive=2*np.pi*np.cumsum(84+2*flutter)/b.RATE
    plate=np.sin(drive)+.37*np.sin(2*drive)+.16*np.cos(5*drive)
    air=b.at_rms(fire,-20)*(1+.17*np.sin(2*np.pi*12*t)+.14*flutter)
    sparks=np.zeros_like(t)
    for _ in range(4):
        start=rng.uniform(.04,.64)
        sparks+=rng.standard_normal(len(t))*(t>=start)*np.exp(-np.maximum(t-start,0)*rng.uniform(110,280))
    sample=air+b.at_rms(plate,-21)+b.at_rms(b.band(sparks,940,3200),-33)
    return b.faded(b.at_rms(sample,-17),.09,.12)


def build_chamber():
    root=b.ROOT/"mods/lattice/src/main/resources"
    files=[]
    for i in range(3):
        path=f"Sounds/Infinite/Lattice/Chamber_Burn_{i+1}.ogg"
        b.write_ogg(root/"Common"/path,chamber(np.random.default_rng(17590+i)))
        files.append(path)
    b.write_event("SFX_Lattice_Chamber_Burn",files,"SFX_Attn_Quiet",-8,
                  pitch=.12,max_instance=5,wobble_db=.4,
                  folder=root/"Server/Audio/SoundEvents/Infinite/Lattice")


def coil(rng):
    # Six seconds with an integral number of cycles in every oscillator.
    # A periodic noise bed keeps its slope through the loop boundary too.
    n=6*b.RATE
    phase=2*np.pi*np.arange(n)/n
    drive=876*phase+.48*np.sin(12*phase)+.16*np.sin(5*phase)
    field=np.sin(drive)+.46*np.sin(2*drive)+.16*np.sin(5*drive)
    hz=np.fft.rfftfreq(n,1/b.RATE)
    spectrum=np.fft.rfft(rng.normal(size=n))
    corona=np.fft.irfft(spectrum*np.exp(-((hz-1470)/780)**2)*(hz/1470),n)
    sample=b.at_rms(field,-18)*(.93+.07*np.cos(12*phase))
    sample+=b.at_rms(corona,-30)*(.9+.1*np.cos(7*phase))
    # Start at a quiet zero crossing. Fade only once when the block starts.
    return np.roll(sample,-np.argmin(sample**2+np.roll(sample,1)**2))


def release(rng):
    # A relay opens and the socket spring kicks back.
    return b.once(.37,[(0,b.thud(rng,462),.7),(.01,b.slide(rng,.12,(514,201)),.38),
                       (.078,b.thud(rng,201),.96),(.095,b.steam(rng,.18),.24)])


def build_charger():
    root=b.ROOT/"mods/lattice/src/main/resources"
    for i,(name,source,gain) in enumerate((("Coil",coil,-7),("Release",release,-6))):
        files=[]
        for j in range(2):
            path=f"Sounds/Infinite/Lattice/Charger_{name}_{j+1}.ogg"
            b.write_ogg(root/"Common"/path,source(np.random.default_rng(19170+i*2+j)))
            files.append(path)
        folder=root/"Server/Audio/SoundEvents/Infinite/Lattice"
        if name=="Coil":
            event={"Layers":[{"Files":files,"Looping":True,"FadeIn":.03,"Volume":0}],
                   "Volume":gain,"MaxInstance":8,"Parent":"SFX_Attn_Quiet"}
            folder.mkdir(exist_ok=True,parents=True)
            (folder/"SFX_Lattice_Charger_Coil.json").write_text(
                json.dumps(event,indent=2)+"\n",encoding="utf-8",newline="\n")
        else:
            b.write_event("SFX_Lattice_Charger_"+name,files,"SFX_Attn_Quiet",gain,
                          pitch=.11,max_instance=5,wobble_db=.4,folder=folder)


if __name__ == "__main__":
    build_charger()
    build_inscriber()
    build_chamber()
