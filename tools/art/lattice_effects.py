"""Small active-state vents. The client follows the animated model socket,
stops the effect with the state, and culls it outside the local workshop."""
from PIL import Image
from infinite_art.model import save_png, write_json

# All attachment points are nodes on the active variant, in model space.
SOCKETS = {
    "Level_Emitter": {"Active": ("Red_Dust", "Level2")},
    "Prism_Fixture": {None: ("Spark", "Spire0_2")},
    "Radiant_Glass": {None: ("Glint", "Reflection1")},
    "Inscriber": {"Pressing": ("Strike", "Stamp")},
    "Charger": {"Charging": ("Mote", "Glint")},
    "Assembler": {"Printing": ("Mote", "Lens1")},
    "IO_Port": {"Fill": ("Mote", "ReaderEye"), "Unload": ("Mote", "ReaderEye")},
    "Vibration_Chamber": {"Producing": ("Cinder", "Spark1")},
    "Resonance_Generator": {"Producing": ("Mote", "Facet2")},
    "Growth_Accelerator": {"Growth": ("Sprout", "Wake1")},
    "Quantum_Link": {"Linked": ("Phase", "Inner0")},
    "Crank": {"Turning": ("Strike", "Bearing")},
    "Wireless_Access_Point": {"Broadcast": ("Mote", "Beacon1")},
}


def attach(name, data):
    if name == "Charged_Staff":
        def at_tip(effect,scale):
            socket="Corona" if effect=="Aura" else "Anode"
            return [dict(SystemId="Lattice_Staff_"+effect, TargetNodeName=socket,
                         TargetEntityPart="PrimaryItem", Scale=scale)]
        data.update(PlayerAnimationsId="Staff", ItemSoundSetId="ISS_Weapons_Wood",
                    Particles=at_tip("Aura",1), FirstPersonParticles=at_tip("Aura",1))
        for action,clip in (("Primary","SwingRight"),("Secondary","CastSummonCharged")):
            use=data["Interactions"][action]["Interactions"][0]
            use["Effects"]=dict(ItemAnimationId=clip, ClearAnimationOnFinish=False,
                                Particles=at_tip("Cast",1),FirstPersonParticles=at_tip("Cast",.78),
                                WorldSoundEventId="SFX_Staff_Flame_Consume_Charge_1",
                                LocalSoundEventId="SFX_Staff_Flame_Consume_Charge_1_Local")
    if name == "Index_Entry":
        # A cable fitting uses the display prop instead of the placed model.
        data["State"]["Level_Emitter_Active"]["Particles"] = [
            {"SystemId": "Lattice_Red_Dust", "TargetNodeName": "Point", "Scale": .75}
        ]
    for state, (effect, node) in SOCKETS.get(name, {}).items():
        block = data["BlockType"]
        variant = block if state is None else block["State"]["Definitions"][state]
        variant["Particles"] = [{"SystemId": "Lattice_" + effect, "TargetNodeName": node, "Scale": 1}]


# The client particle atlas accepts textures in multiples of 32 pixels.
FRAME = 32


def sprite(colour):
    # A luminous beveled shard with a specular core and soft rim.
    tile = Image.new("RGBA", (FRAME, FRAME))
    centre = (FRAME - 1) / 2
    for y in range(FRAME):
        for x in range(FRAME):
            d = (abs(centre - x) * 1.5 + abs(centre - y)) * 16 / FRAME
            if d <= 2:
                pixel = (240, 255, 255, 255)
            elif d <= 4:
                pixel = (*colour, 245)
            else:
                pixel = (*colour, max(0, round(110 * (1 - d / 8))))
            tile.putpixel((x, y), pixel)
    return tile


def staff_effects(root):
    """The live electrodes have two persistent emitters. Each discharge
    uses finite bursts, including the particles left behind after impact."""
    from PIL import ImageDraw
    folder = root / "Server/Particles/Infinite/Lattice"
    texture = "Particles/Textures/Infinite/Lattice_"
    # Four successive frames of a forked arc. Keep all branches within a
    # tile so neighbouring frames cannot bleed across the atlas border.
    sheet = Image.new("RGBA", (4 * FRAME, FRAME))
    for i, heights in enumerate(((18, 13, 19, 11, 17, 14), (15, 19, 13, 18, 14, 19),
                                 (16, 11, 15, 14, 21, 16), (19, 13, 18, 9, 14, 13))):
        tile = Image.new("RGBA", (FRAME, FRAME))
        pen = ImageDraw.Draw(tile)
        bolt = [(3, 16), *zip((7, 10, 14, 17, 20, 25), heights), (28, 16)]
        fork = [bolt[3], (11, heights[2] - 4), (14, heights[2] - 5), (11, 4)]
        for line in (fork, bolt):
            for width, ink in ((5, (116, 60, 255, 55)), (3, (42, 186, 255, 165)), (1, (237, 255, 255, 255))):
                pen.line(line, fill=ink, width=width)
        sheet.paste(tile, (i * FRAME, 0))
    save_png(sheet, root / "Common" / (texture + "Staff_Arc.png"))
    # The luminous bridge spans the electrode tips. Its ends stay fixed as
    # the centre changes path. An opaque outline keeps it legible in sun.
    bridge = Image.new("RGBA", (8 * FRAME, FRAME))
    for i, heights in enumerate(((16,14,17,10,14,12), (15,13,14,8,15,13),
                                 (14,16,11,9,14,16), (14,17,10,13,12,17),
                                 (12,14,8,15,10,16), (13,12,10,17,13,16),
                                 (15,11,14,16,12,14), (17,12,16,12,15,13))):
        tile = Image.new("RGBA", (FRAME, FRAME))
        pen = ImageDraw.Draw(tile)
        line = [(5,22), *zip((7,11,12,18,20,24),heights), (26,22)]
        finger = [line[3],(15,9),(13,7),(16 + i%3,4)] if i<4 else [line[5],(22,9),(19,8),(21,5)]
        for width, ink in ((7,(57,100,255,45)),(5,(68,37,215,200)),
                           (3,(54,227,255,255)),(1,(255,255,255,255))):
            pen.line(finger,fill=ink,width=max(1,width-2))
            pen.line(line,fill=ink,width=width)
        bridge.paste(tile,(i*FRAME,0))
    save_png(bridge,root / "Common" / (texture + "Staff_Bridge.png"))
    ring = Image.new("RGBA", (FRAME, FRAME))
    pen = ImageDraw.Draw(ring)
    for i in range(6):
        pen.arc((1, 1, 30, 30), 60*i, 60*i+48, (137, 91, 255, 170), width=2)
        pen.arc((4, 4, 27, 27), 60*i+14, 60*i+68, (116, 246, 255, 250), width=1)
    save_png(ring, root / "Common" / (texture + "Staff_Ring.png"))

    def span(low, high=None):
        return dict(Min=low, Max=low if high is None else high)

    def spawner(name, image, life, rate, size, finish, burst=0, drift=None, roll=180):
        arc=image=="Staff_Arc"
        start=dict(Scale=dict(X=span(*size)), Opacity=1, Rotation=dict(Z=span(-roll,roll)))
        frames={"0":dict(Opacity=.85), "55":dict(Opacity=1),
                "100":dict(Opacity=0, Scale=dict(X=span(finish)))}
        if name=="Current":
            start["FrameIndex"]=span(0)
            frames={str(t):dict(FrameIndex=span(i)) for i,t in enumerate((0,12,24,36,48,60,72,84))}
            frames["0"]["Opacity"]=.68
            frames["12"]["Opacity"]=1
            frames["84"]["Opacity"]=1
            frames["100"]=dict(FrameIndex=span(7),Opacity=0)
        if arc:
            start["FrameIndex"]=span(0)
            for frame, t in enumerate(("0","26","52","78")):
                frames.setdefault(t,{})["FrameIndex"]=span(frame)
        particle=dict(Texture=texture+image+".png", FrameSize=dict(Width=FRAME,Height=FRAME),
                      ScaleRatioConstraint="OneToOne", InitialAnimationFrame=start,
                      Animation=dict(sorted(frames.items(),key=lambda x:int(x[0]))))
        spec=dict(RenderMode="BlendLinear", ParticleRotationInfluence="Billboard", LightInfluence=0,
                  ParticleRotateWithSpawner=False, LinearFiltering=False, Particle=particle,
                  ParticleLifeSpan=span(*life), SpawnRate=span(rate), SpawnBurst=bool(burst),
                  MaxConcurrentParticles=burst or 6)
        if burst:
            spec.update(TotalParticles=span(burst),LifeSpan=life[1]+.1)
        if drift:
            spec.update(InitialVelocity=dict(Speed=span(*drift),Yaw=span(-180,180),Pitch=span(-75,75)))
        if name=="Current":
            spec.update(MaxConcurrentParticles=2,TrailSpawnerPositionMultiplier=1,TrailSpawnerRotationMultiplier=1)
        if name=="Orbit":
            spec.update(EmitOffset=dict(X=span(-.28,.28),Y=span(-.11,.12),Z=span(-.18,.18)),
                        Attractors=[dict(RadialAxis=dict(Y=1),RadialAcceleration=-4,RadialTangentImpulse=.8)])
        write_json(folder/"Spawners"/("Lattice_Staff_"+name+".particlespawner"),spec)

    # A brief cross-fade covers the gap between discharges without accumulating a trail.
    spawner("Current","Staff_Bridge",(.30,.30),4,(.60,.60),.60,roll=4)
    spawner("Orbit","Mote",(.32,.46),12,(.17,.24),.04)
    spawner("Flash","Staff_Arc",(.18,.33),4,(.69,1.02),1.32,4)
    spawner("Flare","Mote",(.24,.46),11,(.16,.26),.04,11,(.85,2.3))
    spawner("Pulse","Staff_Ring",(.30,.30),1,(.17,.17),1.7,1)
    spawner("Link","Staff_Arc",(.13,.21),1,(.43,.58),.28,1)
    spawner("Shards","Phase",(.20,.42),13,(.18,.29),.03,13,(1.6,3.8))
    for name,parts in {"Aura":["Orbit","Current"],"Cast":["Flash","Flare"],"Bolt":["Link"],
                       "Impact":["Pulse","Flash","Flare","Shards"]}.items():
        system=dict(Spawners=[dict(SpawnerId="Lattice_Staff_"+p) for p in parts],
                    BoundingRadius=2, CullDistance=32)
        if name!="Aura":
            system["LifeSpan"]=.7
        write_json(folder/("Lattice_Staff_"+name+".particlesystem"),system)


def cannon_effects(root):
    """The server supplies the path. Each marker is one short, bright shard."""
    folder = root / "Server/Particles/Infinite/Lattice"

    def span(value):
        return {"Min": value, "Max": value}

    for name, texture in (("Trace","Mote"), ("Paint","Phase")):
        key = "Lattice_Cannon_" + name
        write_json(folder / (key + ".particlesystem"), {
            "Spawners": [{"SpawnerId": key}], "BoundingRadius": 1, "CullDistance": 96, "LifeSpan": .32,
        })
        write_json(folder / "Spawners" / (key + ".particlespawner"), {
            "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard", "LightInfluence": 0,
            "ParticleRotateWithSpawner": False, "LinearFiltering": False,
            "LifeSpan": .28, "ParticleLifeSpan": span(.19), "SpawnBurst": True, "SpawnRate": span(1),
            "MaxConcurrentParticles": 1, "TotalParticles": span(1),
            "Particle": {
                "Texture": "Particles/Textures/Infinite/Lattice_" + texture + ".png",
                "FrameSize": {"Width": FRAME, "Height": FRAME},
                "ScaleRatioConstraint": "OneToOne",
                "InitialAnimationFrame": {"Scale": {"X": span(.32)}, "Opacity": 1},
                "Animation": {
                    "0": {"Opacity": 1}, "22": {"Opacity": .96, "Scale": {"X": span(.44)}},
                    "100": {"Opacity": 0, "Scale": {"X": span(.68)}},
                },
            },
        })
    write_json(folder / "Lattice_Cannon_Impact.particlesystem", {
        "Spawners": [{"SpawnerId": "Lattice_Staff_Pulse"}, {"SpawnerId": "Lattice_Staff_Shards"}],
        "BoundingRadius": 2, "CullDistance": 96, "LifeSpan": .65,
    })


def steam_effect(root):
    """One short burst for a successful heat transformation, with eight rising puffs."""
    folder = root / "Server/Particles/Infinite/Lattice"
    key = "Lattice_Steam"
    texture = "Particles/Textures/Infinite/" + key + ".png"
    tile = Image.new("RGBA", (FRAME, FRAME))
    for y in range(FRAME):
        for x in range(FRAME):
            # A cluster of soft lobes. Leave a transparent edge on every side.
            radius = min(((x-a)**2+(y-b)**2)/r**2
                         for a, b, r in ((11, 16, 10), (18, 11, 10), (20, 19, 10), (13, 22, 8)))
            opacity = round(187 * max(0., 1.-radius)**1.6)
            tile.putpixel((x, y), (222, 237, 245, opacity))
    save_png(tile, root / "Common" / texture)
    write_json(folder / (key + ".particlesystem"), {
        "Spawners": [{"SpawnerId": key}], "BoundingRadius": 2, "CullDistance": 36, "LifeSpan": .85,
    })
    write_json(folder / "Spawners" / (key + ".particlespawner"), {
        "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard", "LightInfluence": .6,
        "ParticleRotateWithSpawner": False, "LinearFiltering": True,
        "ParticleLifeSpan": {"Min": .38, "Max": .72}, "LifeSpan": .78,
        "SpawnRate": {"Min": 8, "Max": 8}, "SpawnBurst": True,
        "MaxConcurrentParticles": 8, "TotalParticles": {"Min": 8, "Max": 8},
        "InitialVelocity": {"Speed": {"Min": .65, "Max": 1.5}, "Yaw": {"Min": -180, "Max": 180},
                            "Pitch": {"Min": 32, "Max": 87}},
        "Particle": {
            "Texture": texture, "FrameSize": {"Width": FRAME, "Height": FRAME}, "ScaleRatioConstraint": "OneToOne",
            "InitialAnimationFrame": {"Scale": {"X": {"Min": .17, "Max": .28}}, "Opacity": .8,
                                      "Rotation": {"Z": {"Min": -180, "Max": 180}}},
            "Animation": {
                "0": {"Opacity": .76}, "33": {"Opacity": .56, "Scale": {"X": {"Min": .46, "Max": .62}}},
                "100": {"Opacity": 0, "Scale": {"X": {"Min": .7, "Max": .96}}},
            },
        },
    })


def generate(root):
    steam_effect(root)
    staff_effects(root)
    cannon_effects(root)
    folder = root / "Server/Particles/Infinite/Lattice"
    for effect, tint, rate, lifetime, speed in (
        ("Red_Dust", (255, 32, 24), 3, .48, .48),
        ("Spark", (126, 206, 255), 2, .36, .80),
        ("Glint", (180, 249, 255), .55, .72, .21),
        ("Mote", (55, 230, 255), 2, .46, .60),
        ("Strike", (255, 171, 70), 9, .20, 1.4),
        ("Cinder", (255, 110, 31), 3, .65, .65),
        ("Sprout", (65, 254, 183), 6, .42, .65),
        ("Phase", (150, 99, 255), 2, .62, .44),
    ):
        key = "Lattice_" + effect
        texture = "Particles/Textures/Infinite/" + key + ".png"
        save_png(sprite(tint), root / "Common" / texture)
        write_json(folder / (key + ".particlesystem"), {
            "Spawners": [{"SpawnerId": key}],
            "CullDistance": 24, "BoundingRadius": 1.5,
        })
        write_json(folder / "Spawners" / (key + ".particlespawner"), {
            "RenderMode": "BlendLinear", "ParticleRotationInfluence": "Billboard",
            "ParticleRotateWithSpawner": False, "LinearFiltering": False,
            "LightInfluence": 0, "SpawnBurst": False, "MaxConcurrentParticles": 3,
            "SpawnRate": {"Min": rate, "Max": rate},
            "ParticleLifeSpan": {"Min": round(lifetime * .7, 3), "Max": lifetime},
            "InitialVelocity": {
                "Speed": {"Min": round(speed * .55, 3), "Max": speed},
                "Yaw": {"Min": -180, "Max": 180},
                "Pitch": {"Min": 6 if effect == "Strike" else 38, "Max": 80}
            },
            "Particle": {
                "Texture": texture, "FrameSize": {"Width": FRAME, "Height": FRAME},
                "ScaleRatioConstraint": "OneToOne",
                "InitialAnimationFrame": {"Scale": {"X": {"Min": .14, "Max": .23}}, "Opacity": 1},
                "Animation": {"0": {"Opacity": 1}, "55": {"Opacity": .86},
                              "100": {"Opacity": 0, "Scale": {"X": {"Min": .02, "Max": .05}}}}
            }
        })
