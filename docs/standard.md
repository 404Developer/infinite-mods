# The Infinite standard

Use these interfaces to connect blocks to other Infinite mods. This guide covers rotation,
energy, items, recipes, screens, multiblock machines and inspection tools.

This development branch uses `Infinite:API` 0.10.0. Include the following dependency
when compiling against its interfaces. The published pack 0.0.10 still uses 0.9.0.

```json
"Dependencies": { "Infinite:API": ">=0.10.0" }
```

To use the Java parts, compile against the API jar (`compileOnly`) and don't bundle it. The
server loads the one copy for every mod.

Until 1.0 the standard can still change. Each change will be listed in the release notes, with
how to update.

## Rotation

### Joining a network

A block joins rotation networks through its block entity in JSON, with no code:

```json
"BlockType": {
  "VariantRotation": "Pipe",
  "BlockEntity": {
    "Components": {
      "InfiniteKinetic": { "Shape": "Shaft", "Impact": 0.5 }
    }
  }
}
```

| Field | Type | Meaning |
| --- | --- | --- |
| `Shape` | `Shaft`, `Clutch`, `Gearshift`, `Sequencer`, `Controller`, `Cog`, `Large_Cog`, `Gearbox`, `Face`, `Back`, `Back_Cog`, `Face_Cog` or `None` | How the block connects (below). Default `Shaft`. |
| `Speed` | RPM | Makes the block a source that drives its network at this speed. Positive turns it counterclockwise seen from its front. |
| `Capacity` | SU per RPM | Stress a source can carry for each RPM it turns at. |
| `Impact` | SU per RPM | Stress the block puts on its network for each RPM it turns at. |
| `Teeth` | count | Teeth on the block's gear, if it has one. Neighbouring gears are turned half a tooth apart so they look meshed. |
| `Axis` | `X`, `Y` or `Z` | Which of its model's axes the block turns about (see Axis and front). Default `Y`. |
| `UprightShaft` | `true` or `false` | When the working face points up, connect as a through shaft on the model's X axis. Other orientations keep the declared shape. Default `false`. |
| `Gauge` | `None`, `Speed` or `Stress` | What the block's gauge shows, if it has one (see Gauges). Default `None`. |
| `Links` | list of `"x y z"` | Blocks this one turns together with, as a belt's blocks do, wherever they are: each as a step from this one in its model, in blocks, like `"0 0 1"` (see Axis and front). Default none. |
| `Stroke` | turns | For a block with an arm that strikes as it turns, like the press: how many turns a stroke takes, fewer than two (see Strokes). Leave it out for any other. |
| `Dip` | turns | For a block with a head that goes down into what it works on and comes up again, like the mixer: how many turns the head takes to go down, fewer than two (see Dipping heads). Leave it out for any other. New in 0.4. |
| `Carried` | `true` or `false` | Whether a bearing can carry the block round its axis, like a windmill's sails (see Carried blocks). Give it `Shape` `None`. Default `false`. New in 0.4. |
| `Overhead` | `true` or `false` | Whether the block works from above on what's two blocks below it, like the press or the mixer (see Placing blocks). Default `false`. |
| `Wide` | `true` or `false` | Whether the block's model reaches into the eight blocks round it across its axis, like a large cogwheel's. Players need those clear to place it (see Placing blocks). Default `false`. |
| `SweepsCorners` | `true` or `false` | Whether a `Wide` block's model sweeps through the four blocks at its corners too, like the water wheel's paddles, so not even a cog or shaft may stand there, and it shares none of the blocks round it with another wide block. Default `false`. |
| `Sound` | sound event | The sound the block makes while it turns (see Sounds). Leave it out for a quiet block, like a shaft. |
| `SoundEvery` | seconds | How long from one play of the block's sound to the next, as made. Default 1.4. |
| `SoundBySpeed` | `Pitch`, `Bands` or `Fixed` | How the block's sound follows its speed (see Sounds). Default `Pitch`. |
| `SoundPitch` | number | How high the block's sound plays against another's at the same speed. Default 1. |
| `SoundWhen` | `Turning` or `Working` | When the block makes its sound: all the while it turns, or only while it's at work (see Sounds). Default `Turning`. |

The values always come from the block's type, not from the placed block. When an update changes
them, blocks that are already placed change too. The one exception is a source's own speed, below.

The Mechanical Saw uses `Back` with `UprightShaft`. Place it while looking down to put the blade
on top. It lines up with a neighbouring horizontal shaft. Sideways, the shaft goes into the back
of the saw and the blade faces away from it.

### A speed of its own

A source whose speed changes while it stands (a motor a player sets, a crank while it's turned, a
water wheel as its water flows) also lists `InfiniteKineticSource`, with the speed it starts at:

```json
"InfiniteKineticSource": { "Speed": 0 }
```

Its network then turns at the placed block's own speed instead of its type's `Speed`, which code
changes on the world's thread:

```java
KineticSource.set(world, x, y, z, 32);        // false if the block has no speed of its own
Float rpm = KineticSource.get(world, x, y, z); // null if it has none
```

The speed is saved with the block and kept to 256 RPM either way. The block's type still gives its
`Capacity`.

### Axis and front

A block's axis is its model's +Y axis, turned the way the block was placed. Its front is the end
of the axis that +Y points out of. Shafts usually use `"VariantRotation": "Pipe"` (three axes).
Blocks with a front use `"DoublePipe"` (six facings, one for each way +Y can point).

New in 0.3. A machine that always stands upright, with a level shaft through it, says which axis
that's on with `Axis`, and its front is at the + end of it: +X, the model's right, or +Z, its
front. The press has `"Axis": "X"` and `"VariantRotation": "NESW"`.

- **Shaft** connects at both ends of its axis.
- **Clutch** connects like a shaft. Switching it opens the clutch, separating the two networks
  so each side has its own speed, capacity and load.
- **Gearshift** connects like a shaft. Switching it makes the two ends turn opposite ways
  at equal speed, whichever end is driven. Its reported speed is the front end's.
- **Sequencer** splits a shaft into an input and a switchable output. Its reported speed is
  the input speed while connected and zero when open.
- **Controller** passes rotation along a horizontal shaft. A large cog directly above it with
  a perpendicular horizontal axis fits in its slot. Either side can drive the other.
- **Cog** is a shaft with teeth. It also meshes with cogs beside it that share its axis, and
  meshed cogs turn opposite ways.
- **Large_Cog** is a shaft with a gear two blocks across. It meshes with cogs that share its axis
  one block away diagonally across it, which turn twice as fast the other way. It also meshes with
  large cogs at right angles to it one block away diagonally, along the edge their rims share,
  which turn at the same speed.
- **Gearbox** connects on the four sides round its axis, not at its ends. Looking at each side from
  outside, neighbouring sides turn opposite ways and opposite sides the same way, so rotation
  passing straight through comes out reversed.
- **Face** connects only at its front: a motor's output, or a machine's input.
- **Back** connects only at its back: a block mounted on what it drives, its front facing away,
  like a hand crank.
- **Back_Cog** is a cog whose axle comes out only at its back: a machine with a gear round it, like
  the millstone, turned by a shaft behind it or a cog beside it.
- **Face_Cog** is a cog whose axle comes out only at its front: a machine that hangs under what
  drives it, like the mixer, turned by a shaft above it or a cog beside it. New in 0.4.
- **None** connects at neither end. The block turns only with the blocks it's linked to: the middle
  of a belt, which runs round no shaft.

Two neighbours connect when both connect through the face they share.

New in 0.4. Blocks can also be **linked**, as a belt links the shafts it runs round. A block lists
its links in `Links`, each a step from it in its model's own directions, turned the way the block
is placed. Two blocks turn together, the same way at the same speed, when each lists a link to the
other and both turn about the same axis. The Kinetic mod's belt has a block at every step along
it, each linked to the next, so a belt of any length turns as one.

### How a network behaves

- Every source wants to drive the network at its speed, and the fastest one sets it. If two
  sources would turn it in opposite directions, the network is **jammed** and stops. A loop of
  gears that can't all turn the way they're linked also jams it.
- No block turns faster than 256 RPM either way. A network whose gears would turn one faster is
  **too fast** and stops.
- Each part's stress is its `Impact` times its RPM. If the network's total stress is more than its
  total capacity (each source's `Capacity` times the RPM it's set to), it is **overstressed** and
  stops.
- A network can have at most 4,096 parts.
- Networks are solved again only when a part is placed, removed, loaded or unloaded, never on every
  tick, so big still networks cost nothing.

### Placing blocks

When a player places a block, the API decides where it goes and which way it faces. Crouching
places it as it comes, with no help.

- A **Face** or **Back** block turns to connect to the one block beside it that connects toward
  it. If there's no such block, or more than one, it faces the player. Crouching, it faces away
  from the player and ignores what's beside it.
- A **Cog** or **Large_Cog** placed on a gear goes where it meshes with that gear, on the side the
  player points at:
  - a cog on a cog goes beside it, on the same axis;
  - a cog on a large cog, or a large cog on a cog, goes to the corner diagonally across their
    shared axis;
  - a large cog on a large cog goes at right angles to it, a step across its axis and a step
    along it toward the player.

  Placed on a gear's axle, it goes on that axle. If something is in the spot where it would mesh,
  it isn't placed.
- A block with a level `Axis` is turned a quarter round if that lines it up with a shaft that ends
  beside it.
- An `Overhead` block placed on a block with a work top, like a depot, or on a basin (a
  `Workplace`, see Work tops), goes one block higher, to leave room between them for its arm or
  head. If something's there already, it isn't placed.
- A `Wide` block needs the eight blocks round it across its axis clear: air or water, or at the
  corners a plain cog or shaft, or a `Back_Cog` or `Face_Cog` machine on the same axis, which
  meshes with it.
  While it stands, nothing else can be built into those blocks. A block that `SweepsCorners`, like
  the water wheel, three blocks across, needs its corners clear as well, and keeps them clear.
- Two `Wide` blocks can share a block round them only if neither `SweepsCorners`: large cogs'
  teeth reach only partway into those blocks, so two can share one (and at right angles, a step
  apart along each one's axis, they mesh there), but a water wheel's paddles fill them. Two water
  wheels side by side need their axles three blocks apart.

- A `Carried` block faces the way the carried block it's put beside faces, if it goes on that
  one's plane, so sails built side by side all face alike. Put on the front of a block that connects
  nothing there, like a windmill's bearing, it faces the way that block's front does. Otherwise it
  faces the player.
- Nothing can be built where carried blocks sweep through as they turn, except what leaves its
  space clear, like grass or flowers (material `Empty`).

The player is told why when a block can't go where they put it.

Read a network from code on the world's thread:

```java
KineticNetworks networks = KineticNetworks.of(world);
float rpm = networks.speed(x, y, z);              // signed; 0 when stopped
KineticNetworks.Node node = networks.node(x, y, z); // null if the block is in no network
// node.network().status(): RUNNING, IDLE, JAMMED, OVERSTRESSED, TOO_FAST or TOO_LARGE
// node.network().stress(), .capacity(), .size()
```

### Switching a clutch or gearshift

Both shapes line up with shafts on either end when placed. Crouch to keep the game's placement.
Kinetic provides a hand switch on each block. A mod can also set the switch on the world thread.

```java
boolean shifted = KineticNetworks.isShifted(Blocks.type(world, x, y, z));
boolean accepted = KineticNetworks.of(world).setShifted(x, y, z, true);
```

Pass `true` to disconnect or reverse and `false` for straight drive. Repeating a setting is safe.
The block saves the setting even when stopped. The networks on both sides update next tick.

Provide the usual forward and `Reverse` animations plus `Shifted` and `ReverseShifted`. A shifted
gearshift turns the rear shaft opposite the front. An open clutch shows only the front plate
turning in `Shifted`. Add `ShiftedBack`, `ShiftedBoth` and `ShiftedOpposed`, each with a
`Reverse` prefix for its reverse animation, for a drive on the back or independent drives on
both ends. A block plays one animation at a time, so two driven plates share the front plate's
animation rate. The two networks keep their actual speeds. The open clutch transmits zero RPM
and the Probe reads the two shafts separately.

### Setting a transmission

The two variable shapes read a `KineticControl` from the block's mod. Register the lookup once
during setup with `KineticControl.register(shape, lookup)`. Store settings on the placed block.
Call `KineticNetworks.of(world).controlChanged(x, y, z)` on the world thread whenever the
connection changes. This updates both sides even when they separate.

- A sequencer uses `new KineticControl(factor, frontInput)`. Set the factor to 1 or 2 for
  forward drive, -1 or -2 for reverse and 0 for an open shaft. Read the adjacent shaft at either
  end with `endSpeed(x, y, z, atFront)`. Both speeds are expressed about the block's front.
  The built-in program accepts a pulse through `Sequencer.pulse(world, x, y, z)`. During playback
  only a Wait accepts another pulse. A Move runs for one block per second at 25.6 RPM.
  It measures shaft travel for a mechanism attached to the output.
- A controller uses `new KineticControl(rpm, false)`. The setting is an absolute output speed
  about the positive world axis, including its sign. Zero opens the link to the cog. The shaft
  and cog share capacity and load whenever linked. A target supplies no power. Change a placed
  controller with `SpeedController.set(world, x, y, z, rpm)`.

### Showing rotation: the Rotor convention

Turning blocks share one animation, so that every mod's parts spin in step:

1. In the model, put the parts that turn under a node named `Rotor` at the centre of the block,
   (0, 16, 0) in model units. The rest of the model stays still.
2. In the block type, use the shared animation, stopped by default:
   ```json
   "CustomModelAnimation": "Blocks/Infinite/Rotor_Spin.blockyanim",
   "CustomModelAnimationSpeed": 0,
   "Looping": true,
   "State": { "Definitions": { "Reverse": {
     "CustomModelAnimation": "Blocks/Infinite/Rotor_Spin_Reverse.blockyanim"
   } } }
   ```

The API does the rest. It sets each block's animation speed from its RPM and switches to the
`Reverse` state when the block turns backwards. Every network keeps a count of the turns it has
made, and each of its blocks turns in proportion to it, so connected parts stay lined up. When a
network changes, the new one carries on from where the old one stood: a part that stops stays
where it stopped, and starts again from there. Whenever a network changes, every block in it is
sent its angle at the same moment, and again a moment later, so a part added to a turning network
meets the others. `Rotor_Spin` is one counterclockwise turn of `Rotor` about +Y every 60 frames.

Gears rest half a tooth round on every other block across their axis, by the parity of the block's
two coordinates across it, so that neighbours interlock as they turn. The standard cogwheel has 8
teeth, its first along +X in the model. The large cogwheel has 16, its first half a tooth round
from +X. A gear of your own meshes with them when it is built the same way, or says how many teeth
it has in `Teeth`. A small gear needs a multiple of 4 teeth to mesh with a large one, which needs
twice as many.

### Gauges

A block can show its speed, or its network's load, on a gauge read the same way on every block:

1. In the model, put the needle under a node named `Needle`, at the dial's centre, unturned. Build
   the needle under it pointing at the bottom of the scale: 225 degrees counterclockwise from +X,
   seen from the front of the dial (+Z in the node's frame). The scale sweeps 270 degrees clockwise
   from there. A second dial, on the back of the block, has its needle under `Needle_Back`, in a
   node turned to face the other way, so it too reads clockwise.
2. In the block type, use the shared gauge animation and its reverse, and say what the gauge
   shows:
   ```json
   "CustomModelAnimation": "Blocks/Infinite/Gauge/Spin.blockyanim",
   "CustomModelAnimationSpeed": 0,
   "Looping": true,
   "State": { "Definitions": { "Reverse": {
     "CustomModelAnimation": "Blocks/Infinite/Gauge/Spin_Reverse.blockyanim"
   } } },
   "BlockEntity": { "Components": { "InfiniteKinetic": { "Shape": "Shaft", "Gauge": "Speed" } } }
   ```

A gauge reads from 0 to 48 over its 270-degree sweep. The shared animation has a stretch of four
turns of `Rotor` for each reading, with the needles held at that reading through it. The API plays
the stretch for the reading the needle shows, and moves the needle a step each tick toward the
gauge's reading (two at a time while it's far off), so it swings across the whole dial in about a
second. Dials are painted with 12 ticks, one for every four readings.

A speed gauge's readings go up evenly to 8 at 8 RPM, then by 8 for each doubling: 16 RPM reads 16,
64 RPM reads 32, and 256 RPM, the top of the scale, reads 48. `KineticAnimation.gaugeLevel(speed)`
gives the reading for a speed.

With `"Gauge": "Stress"` the block shows its network's load instead: a step for each 48th of its
capacity in use, rounded up so any load shows, 48 when it's overstressed, and 0 when nothing
drives it. `KineticAnimation.stressLevel(network)` gives the reading.

### Strokes

New in 0.3. A block can have an arm that strikes now and then as it turns, like the press's ram. A
block plays only one animation, so that has every stroke in it that the arm can make:

1. In the model, put the parts that turn under `Rotor`, and the arm under a node of its own.
2. Give the block an animation that turns `Rotor` once every 60 frames all the way through. For its
   first 20 turns the arm is at rest. Then come 60 stretches of 121 frames, each a frame further
   round `Rotor`'s turn than the last: in each, the arm makes its stroke from the first frame on,
   and it's at rest again before the end. `anim.striking` in `tools/art` makes one. Its `Reverse`
   state has the same strokes, with `Rotor` turning the other way.
3. Set the block's `Stroke` to how many turns the arm's stroke takes: its frames, divided by 60.

Then have it strike, on the world's thread:

```java
KineticNetworks networks = KineticNetworks.of(world);
boolean began = networks.strike(x, y, z); // false if it's still, or at a stroke already
float stroke = networks.stroke(x, y, z);  // how far through it, from 0 to 1; -1 at rest
```

A stroke begins wherever the shaft has got to, and goes as fast as it turns.

### Dipping heads

New in 0.4. A block can have a head that goes down into what it works on, stays there while it
works, and comes up again, like the mixer's whisk. A block plays only one animation, so that has
every move in it that the head can make:

1. In the model, put the parts that turn under `Rotor`, and the head under a node of its own; a
   part of it that spins, like a whisk, under a node of its own inside that.
2. Give the block an animation that turns `Rotor` once every 60 frames all the way through. For its
   first 8 turns the head is up, and for the next 8 it's down. Then come 60 stretches of 121
   frames, each a frame further round `Rotor`'s turn than the last, in which the head goes down
   from the first frame on; then 60 more in which it comes up. `anim.dipping` in `tools/art` makes
   one. Its `Reverse` state has the same moves, with `Rotor` turning the other way.
3. Set the block's `Dip` to how many turns the head takes to go down: its frames, divided by 60.

Then move it, on the world's thread:

```java
KineticNetworks networks = KineticNetworks.of(world);
boolean began = networks.lower(x, y, z);         // false if it's still, or its head isn't up
networks.raise(x, y, z);                         // up again, from wherever it's got to
KineticNetworks.Dip where = networks.dip(x, y, z); // UP, LOWERING, DOWN or RAISING; null if it has no head
float depth = networks.depth(x, y, z);           // from 0, up, to 1, down; -1 if it has no head
```

A head moves as fast as the shaft turns, and waits wherever it is while the shaft is still.

### Carried blocks

New in 0.4. A bearing can carry blocks round its axis, as a windmill's carries its sails. The
blocks stay where they were built, and their models go round the axis, through blocks that may be
taken by anything else.

1. Set the block's `Carried` to `true`, and its `Shape` to `None`.
2. In its model, put everything under `Rotor`, and everything that goes round under a node of its
   own inside that, like `Sail`.
3. Give it a state for each place round an axis it can be carried at: `Orbit_3_M2` for 3 blocks
   along its model's X and 2 back along its Z, an `M` for minus, as far as 10 each way. Each
   state's animation moves `Rotor` onto the axis, turns it once every 60 frames, and moves the node
   inside it back out again. `anim.orbit` in `tools/art` makes one. A carried block has no
   `Reverse` state: the bearing turns its blocks round to face the way that carries them forward.
4. On the axis it's in `Orbit_0_0`, if it has that state, or else its default state. The sails give
   it a model of its own there, a hub with an axle out to the bearing, turned by the same
   animation that turns the default state.
5. The game draws a block's model only while what the model reaches is on the screen, so a block
   carried far from where it stands could vanish at the edge of the screen. Give each `Orbit_*`
   state a model of its own with four hidden boxes (`"visible": false`) as far out across the
   plane as it can be drawn: the sails' are 25 blocks out each way.

Then carry them, on the world's thread:

```java
KineticNetworks networks = KineticNetworks.of(world);
double pickup = networks.angleNow(x, y, z);       // the bearing's angle now, about the world's axis
long[] carried = networks.carry(x, y, z, blocks, ahead, pickup); // the blocks it took up
networks.release(x, y, z);                        // puts them all down, as they were built
KineticNetworks.Carry carry = networks.carrying(x, y, z); // null if it carries nothing
int still = networks.carriedCount(x, y, z);       // how many it carries are still there
```

`blocks` are packed positions (`BlockPos.pack`), on the plane across the bearing's axis, and
`ahead` says whether they face the way its front does. Carried blocks join the bearing's network
and turn with it, from the angle they were built at, so that the first turn starts where they
stand. Put down, they stand as they were built again. Keep `pickup` with the bearing, and carry the
same blocks with it again once they're all loaded after the world starts: a network doesn't
remember what it carried.

As they turn, carried blocks sweep through the blocks round them on their plane, as far out as
each one's farthest corner reaches and as near the axis as it comes. Ask what's there before
carrying them, and now and then while they turn:

```java
long[] spots = networks.sweep(x, y, z, blocks);   // where they would sweep, not counting themselves
long[] hit = networks.inTheWay(spots);            // of those, the spots something that isn't clear fills
long[] now = carry.sweep();                       // where blocks being carried sweep
boolean swept = networks.isSwept(x, y, z);        // whether any do through x, y, z
```

A windmill won't start while anything's in the way, and shows the player where, outlined in red
with the `Infinite_Outline_In_The_Way` particles; one that's turning stops if something gets there.

A block can play its state's animation once, as the game plays it, and its network leaves it be
for so many seconds: the windmill shows its hub running its axle out to the bearing as it starts.
Give that state `"Looping": false` and an animation with `"holdLastKeyframe": true`.

```java
Blocks.setState(world, x, y, z, "Connect");
networks.playOnce(x, y, z, 1.5);                  // from its first frame, for 1.5 seconds
networks.stopPlaying(x, y, z);                    // shows it as its network turns it again, now
```

Carrying or putting the block down stops what it plays, too.

For large sets of server-selected appearances, `infinite_art.states.visual_states` keeps the
full selection on the base block. Each generated state names itself and points back to the
base. This keeps the client catalogue from repeating every option for every appearance.
Use `Blocks.variant(type, state)` to check a target, then `Blocks.setState` or
`Blocks.setFinish` to change the block. Keep the full local table when the client or a
native interaction must select a sibling directly.

### Sounds

A block with a `Sound` plays it over and over while it turns, a new one every `SoundEvery`
seconds, so make each play last a little longer and fade in and out: one runs into the next. A
block that stops is quiet from what would have been its next play, so the shorter the sound, the
sooner it ends: the Kinetic mod's machines play a sound 0.48 seconds long, fading over 0.14, every
0.34 seconds. How it follows the block's speed is up to `SoundBySpeed`:

- `Pitch`: one sound, as made at 64 RPM, half an octave lower at 16 RPM or less and half an octave
  higher at 256, a quarter of an octave for each doubling between.
- `Bands`: four sounds, named as `Sound` with `_1` to `_4` after it, made for 16, 32, 64 and
  128 RPM (pitched as `Pitch` would pitch one sound there). Each plays from its speed, as made, up
  to the next one's, rising as `Pitch` does, and the first below 16 RPM, the last above 128.
- `Fixed`: one sound, the same at any speed, as the hand crank's ratchet.

A block with `"SoundWhen": "Working"` is quiet while it only turns, and sounds only at its work, as
the millstone does: its mod calls `KineticSounds.of(world).working(x, y, z)` every tick it works.

A sound played higher is shorter, so it plays again that much sooner: no gaps. Turning faster, a
block's sound is a little louder too. Each player hears each sound once, however many blocks near
them make it: from the nearest, a little louder the more there are, out to 16 blocks and up to the
five nearest sounds. A big machine sounds like one machine, not a hundred.
`KineticSounds.of(world).heard(x, y, z)` says what a listener at a point would hear.

The Kinetic mod's sounds are made by `tools/sound/build.py`, from scratch: a whirr and soft knocks
for cogwheels, deeper for large cogwheels and muffled in a case for the gearbox, a smooth hum for
the creative motor, a hum with a soft whine and a crackle of sparks for the dynamo, each in four by
speed; stone rumbling on stone for the millstone, in four by speed, while it grinds; water and a
creaking axle for the water wheel, pitched by speed; a ratchet that clicks four times a turn for
the hand crank; and a heavy thump as the press comes down. A player who places a block where it
can't go hears the game's error sound with the message.

## Moving blocks

Pistons and moving assemblies use `BlockMotion` on the world thread. Call `movable` to
inspect an individual source. Call `translate` to move a group one block in a direction.
The move also checks the destination, supporting faces, occupants and loaded sections.
An obstructed move leaves the load in place. A block that needs a floor must have one
in the final arrangement.

Call `push` instead of `translate` when your code moves players, creatures and loose items out
of the way itself. It ignores occupants. Signals parts fitted to the load don't stop it, and
come off once their support has gone. To test a destination for `push`, use `vacant`, which is
true for empty space whoever stands in it. `clear` also requires that nobody is there.
Liquids never travel with a load. `open` is true for a cell that is empty or holds only a
liquid. Before you call `push`, use `Fluids.drain` on any liquid in the cells that the load leaves
or fills.

`Fluids.drain(world, x, y, z)` empties a block at once, even while the game saves its section. It
returns false only where the section isn't loaded. `Fluids.fluid` and `Fluids.level` report the
block as empty from that moment, and the section itself lets the liquid go right after the save.
To see whether a block holds a liquid, ask `Fluids` rather than reading the `FluidSection`.
`Fluids.set` still returns false during a save if the block holds a spreading liquid or would get
one. The only exception is putting back what `drain` took, at the same level.

`push` can also move working parts that keep their settings, such as an idle Signals piston.
Opt a block in during plugin setup with `BlockMotion.registerPushed(blockId, capture)`. The
`capture` returns the settings to restore, or null while the block can't travel. `translate`
and Kinetic's moving machinery still refuse these blocks. To inspect a source for `push`, call
`pushable` instead of `movable`. It ignores a liquid in the same cell. Signals opts in the ordinary trapdoors and fence gates it
registers. Its pistons break any ordinary door that is taller than one block.

Plain single-block building materials can travel with their orientation and shape intact.
The API protects unbreakable blocks, fitted parts, inventories and blocks with saved data.
A mod can opt in a block with temporary components during plugin setup by calling
`BlockMotion.registerRebuildable(blockId)` with its base ID. This applies to all its
states. Use it only when the type, rotation and surrounding blocks fully determine what
the block should do at its destination. The signal lamp uses this to sample power again.
The move discards component data, so keep storage, fuel and player settings out of this list.

## Control signals

`com.hytaleinfinite.api.signal.SignalInputs` connects a block entity to
optional wiring. Register the base block ID once in plugin setup. All its visual states share
the input. With the API alone the level stays at zero.

```java
SignalInputs.register("Example_Loader", (world, x, y, z, previous, level) -> {
    if (previous == 0 && level > 0) {
        // Start one cycle.
    }
});
```

For continuous control, call `SignalInputs.register("Example_Loader")` instead and read
`SignalInputs.level(world, x, y, z)` from the machine's world tick. A nonzero level can pause
work while preserving the current job. The wiring supplies no energy or rotation.

Wrap the receiver of a block that fills several spaces, such as a door, in
`SignalInputs.Filling`.

```java
SignalInputs.register("Example_Door", new SignalInputs.Filling((world, x, y, z, previous, level) -> {
    // Open or close.
}));
```

Signals then reads power at every space the block fills in its default state, so opening it
doesn't change what powers it. Signals also finds registered blocks near wiring that have no
block entity. The API alone reads only block entities, and only at their own position.

When Signals starts, it registers the game's ordinary doors, trapdoors, fence gates and solid
explosives. It skips any block that already has an input, so register yours during setup to
keep control of it.

For a horizontal control with an output on local +Z, register its input with
`SignalInputs.registerDirectional("Example_Timer", false)`. Use `true` for a control
that also accepts left and right inputs. Read a particular neighbour with
`SignalInputs.level(world, x, y, z, face)`, where `face` points from the control to that
neighbour in world coordinates. The front is reserved for output. Unconnected or unused
ports read zero. Ordinary `level` returns the strongest accepted input. Source callbacks
read the previous settled step, including when one input replaces another at equal strength.

Register a block entity as a source with `SignalOutputs.register`. The wiring driver samples
each source once per signal step in packed position order. Return the output face in world
coordinates, including when the level is zero. A null face broadcasts to all six neighbours.
The driver clamps levels to 0 through 15. Shared outputs drive adjacent wires and receivers
directly. A sensor attached to a machine can send its output away from that machine.

```java
SignalOutputs.register("Example_Side_Meter", (world, x, y, z) -> {
    var reading = SignalReadings.read(world, x - 1, y, z, SignalReadings.Kind.AUTO);
    return new SignalOutputs.Output(reading == null ? 0 : reading.level(), Direction.EAST);
});
```

`SignalReadings.read` resolves the base of an assembled machine. A missing or unsupported
measurement returns null. A supported store can be empty. Auto checks items, fluid, energy
and activity in that order, stopping at the first supported kind. The API reads chests and
standard fluid and energy stores. A machine can register a `SignalReadings.Provider` by its
base ID to supply measurements of its own. Its callback receives a specific kind. Return
null to let the standard reader try that kind. A reading reports the amount and capacity.
Use `fraction()` for exact thresholds, `percent()` for a rounded label and `level()` for wiring.

Signals samples the final switch settings of a step together, 20 times per simulation second.
It carries the exact fraction of a step between server ticks even when the tick rate changes.
In the loaded circuit, a lever or button supplies 15 to adjacent wires and receivers. It also
strongly powers its mounting block if that block conducts. All six neighbours of that block
can then receive 15. This effect stops after one block. Opaque solid cubes and Signal Lamps
conduct. Transparent blocks, stair models, half blocks and Toggle Lamps do not. A switch also feeds flat
wiring on an adjoining plane, such as floor wire beside a lever on a wall. Opposite planes
stay separate.

Wires can climb one block per connection. A solid conductor above the lower wire breaks
the connection. A conducting step carries the signal in both directions. A transparent
solid cube, stair model or upside-down half block supports uphill transmission only. Each
further wire subtracts one, down to zero, including on a step. At a branch or loop the
strongest path wins.

Signal Wire weakly powers its support and whatever its ends point into, either a conductor or a
receiver. A receiver beside the middle of a line reads nothing from it. Other wiring, blocks
registered with `SignalOutputs` and receivers registered with `registerDirectional` turn a
wire. Other receivers and powered blocks beside it leave its direction alone. With one
connection a wire runs straight on. With none it points all four ways, or nowhere once a
player makes it a dot. Insulated Wire still powers the receivers beside it.
Other wires cannot draw power from a weakly powered block. Changes to steps, covers and
conducting blocks take effect on the next sample. A machine reads the maximum across its six
neighbours. Its Probe reading shows this value. A change on a second input that leaves the
maximum unchanged produces no new edge.

All inputs are available on the world thread before callbacks run, in packed block position order.

At a step boundary the signal clock commits due outputs together, samples plate contact and
settles wire levels. Controls read these levels to schedule a later output. A feedback path
through a control always takes time. Placement order cannot give a control an extra step.
Timers, the held output of a locked repeater and the selected settings live on the block.
The Probe flags sustained rapid switching. A repeated feedback pattern can be intentional.
When a previously observed connection crosses into an unloaded section, the affected
signal line waits for the missing section. A wire near an unconnected border keeps running.

Place a directional logic plate on a floor, wall or ceiling. Its local top faces away from
the support, and the arrow follows the player's view projected onto that surface. The
wrench rotates the plate a quarter turn around its normal and preserves settings. Signal
Wire can occupy several supported faces of a cell. Right-click the strip or the next surface
with Signal Wire to add a face. Crouch and wrench to remove one. Opposite faces stay separate
unless another path joins them.

The torch reads its mounting block and supplies its other faces after two steps. It mounts
on a floor or wall, never on the underside of a block.

Repeaters read the rear and supply 15 in front after two, four, six or eight steps. An
incoming pulse shorter than the delay is extended to that delay. A powered repeater or
comparator aimed into either side holds the current output. Unlocking samples the current
rear input again. The moving lights show the pending change. Only the front bar reports the
actual output. Logic plates and observers can't lock a repeater.

Comparators read side levels from wire, the Signal Source and any part that aims its output into
the side: repeaters, comparators, diodes, logic plates, both outputs of a latch and observers.
A shared output counts only if it names that face. One that broadcasts with a null face doesn't,
and nor does a switch, torch, plate or sensor touching the side. Comparators use the larger
side input and pass the rear level when it meets or exceeds that value, or subtract it and
clamp at zero. Both modes take two steps. The first wire receives the actual output level.
A comparator reads a store directly behind it or through
one conducting cube. It uses the automatic measurement. Empty gives zero. Other readings
give one plus fourteen times the fraction filled, rounded down. For inventories, average
the filled fraction across slots using each stack's own limit. A processing bench counts
the slots in its input, fuel and output trays together. Unopened loot stays sealed.

The six two-input logic gates read the left and right sides together. The arrow points
to the output. A positive level counts as on. After one step a true result gives 15
and a false result gives 0. Swapping the active input in a single step keeps XOR high.
The side lights show the sampled inputs. The arrow shows the committed output.

Memory plates use that same sampling step and store their state in the block. The
two-sided latch lights the front for a right input and the back for a left input.
Both inputs together suppress both outputs and preserve the stored choice. If both
release together the previous choice returns. A toggle changes on a rising rear edge.
The data latch copies the rear level as a bit while either side is high. The register
copies that bit only on a rising edge of the combined sides. A held input stays held
across a save and reload.

Players and creatures activate a pressure plate immediately. While active it samples contact
every twenty steps. A plate powers its neighbouring receivers directly. Only its supporting
block can conduct that signal to receivers on the far side. The weighted plates, Tripwire
Hook, Trapped Storage Reader and Vibration Sensor drive the block below them in the same
way. The Daylight Sensor and Target Pad do not.

A weighted plate counts each player, creature and dropped stack once. Its Every item setting
counts each item instead, up to 150 from one stack.

Set `"Wooden": true` in a button's `InfiniteSignalPart` to hold its pulse for 30 steps instead
of 20 and let arrows press it. An arrow resting on the button keeps it down. In a pressure
plate's `InfiniteSignalLogic`, the same field makes the plate answer to dropped items, arrows,
boats and carts as well as players and creatures.

Two Tripwire Hooks can have 40 blocks between them, while wire posts reach 32. Anything that
breaks the line sends 15 from both hooks for ten steps. A spool, wrench or shears cut it
silently.

A Daylight Sensor collects sky light of 15 under open sky. Past a roof, light loses one level a
block and more through leaves, up to 14 blocks from the nearest open sky. The sensor works this
out itself, so the same roof gives the same level wherever it is built. Transparent blocks don't
dim it and artificial light never counts. The level also follows the time of day. At noon, rain
or snow turns 15 into 12 and a storm turns it into 10. Weather changes nothing at night.

A Vibration Sensor supplies a strength that falls with distance. A comparator reading it from
behind gets the kind of vibration instead, for as long as the sensor is active: 1 movement,
2 dropped item, 7 damage, 9 closed or switched off, 10 opened or switched on, 12 block broken,
13 block placed or 15 death. The nearest vibration wins, and the higher number wins at equal
distance. The strongest signal aimed at the sensor tunes it to the vibration with that number.
Zero hears them all. Only parts that aim their output count, so wire, switches and torches
beside it don't. Every such part except a comparator sends 15.

An observer samples its target once per step. It pulses when the block, its rotation, its
fluid or fluid level, or a signal level on a watched wire has changed. A Target Pad holds
its output for exactly 5, 20 or 60 steps, depending on its setting.

A receiver gets its initial level on loading as well as later changes. A pulse receiver should
save whether it was already high, as the Sequenced Gearshift does. A high input on both sides
of a reload then counts once. Changes made by callbacks take effect on a subsequent step.

A button supplies 15 for 20 consecutive steps starting at the first sample after Use. Further
clicks while pressed do nothing. All releases take effect before sampling any inputs for the
next step. A lamp is a receiver. Any positive input lights it immediately. It goes out four
steps after the input first reaches zero, unless a positive input returns by that step. The
lamp emits light during this delay even though the Probe reads zero. Neither its light nor
its input drives other wires. Each block stores its remaining time in `InfiniteSignalTimer`
and rejoins the clock when loaded.

## Energy

Energy is counted in whole units, shown to players as **E**.

### Storage

Anything that holds energy implements `EnergyStorage`:

```java
long insert(long amount, boolean simulate);  // returns how much was taken
long extract(long amount, boolean simulate); // returns how much was given
long getAmount();
long getCapacity();
default boolean canInsert();  // false for generators
default boolean canExtract(); // false for machines that only consume
```

To make a block storage, implement it on one of the block's components and register that
component once it's registered:

```java
type = getChunkStoreRegistry().registerComponent(MyBattery.class, "MyBattery", MyBattery.CODEC);
EnergyLookup.registerComponent(type);
```

For blocks that don't keep energy in a component, or as a bridge to another energy system,
register an `EnergyProvider`:

```java
EnergyLookup.registerProvider((world, x, y, z, side) -> myStorageAt(world, x, y, z, side));
```

### Moving energy

- `EnergyLookup.find(world, x, y, z, side)` returns a block's storage as seen through one of its
  faces, or `null`. Changes made through it are saved with the block's chunk.
- `EnergyLookup.pushToNeighbours(world, x, y, z, amount)` offers energy to the six neighbours,
  split evenly between those that accept, and returns how much they took.
- For a multiblock with fixed sockets on its controller, implement `EnergyLookup.ControllerPorts`
  on the storage component. Use `EnergyLookup.pushFromController(world, x, y, z, amount, component)`
  to send through those same sockets. Cable connections also use `hasPort` on the block template,
  so determine the sockets from the block layout and rotation. A lookup with a null side can
  still read the whole machine from any assembled part.

Generators push what they make and machines accept it. Batteries do both, each side as players set
it.

Two blocks that touch and share their energy, through sides set to let it both in and out, even out
what they hold: `pushToNeighbours` gives the emptier no more than that.

### Sides

New in 0.3. A block can let players set what each of its sides does with energy: take it in
(import), give it out (export), both, or neither (off). List what they do to begin with, each
`Import`, `Export`, `Both` or `Off`:

```json
"BlockEntity": {
  "Components": {
    "InfiniteSides": {
      "Energy": {
        "Down": "Import", "Up": "Import", "North": "Export",
        "South": "Import", "West": "Import", "East": "Import"
      }
    }
  }
}
```

These are the sides of the block's model, and turn with it. One that's left out is off. A block
that has no `InfiniteSides` lets energy through every side.

It needs no code: `find` and `pushToNeighbours` keep every block to its sides. Players set one with
the Infinite Wrench, on that side of the block or on the end of a cable joined to it. Each use goes
on to the next thing the block can do there, so a generator's side is only ever export or off. One
that's set to both shares its energy by the cables there (see Cables).

To set them from a screen of your own, on the world's thread:

```java
SideMode mode = BlockSides.energy(world, x, y, z, side);    // null if players can't set its sides
BlockSides.setEnergy(world, x, y, z, side, SideMode.EXPORT);
BlockSides.nextEnergy(world, x, y, z, side);                // as the wrench does
```

### Keeping energy

New in 0.3. A block can keep its energy when it's broken. Register a `KeepEnergy` system for its
component, with the item it drops and a way to set how much it holds:

```java
getChunkStoreRegistry().registerSystem(new KeepEnergy<>(type, "My_Battery", MyBattery::setEnergy) {});
```

The item it drops then holds the energy and says so in its tooltip, and the block has it again once
that's placed. `ItemEnergy` reads and sets the energy of an item:

```java
long energy = ItemEnergy.get(stack);                     // 0 if it holds none
ItemStack charged = ItemEnergy.with(stack, 5000, 100000); // holding 5,000 of 100,000 E
```

### Cables

New in 0.3. A cable joins any block whose energy can be found through the side facing it, so your
storage and generators work with cables as they are. Energy pushed into a cable goes straight to
the other blocks its network touches: first to those that only use it (`canExtract()` is false),
then what they leave to those that store it. What none of them has room for stays in the cables, a
little in each, and goes on as soon as there's room. None is lost.

Blocks that store energy can share it: those that cables join on a side players have set to let it
both in and out (see Sides). All of a network's act as one store. Each tick the network takes what
the other blocks need out of them, and evens out what they hold, so that they fill up and run down
together. What generators make goes into them last, after the blocks that use it and any store
that's only filled there. Cables of different kinds don't share.

A block that gives energy to a network and takes it from there in some other way gives only to
those that use it. Otherwise two such batteries would pass the same energy to each other for ever.

To make a block a cable, give it the `InfiniteCable` component:

```json
"BlockEntity": {
  "Components": {
    "InfiniteCable": { "MaxTransfer": 25000, "Capacity": 200 }
  }
}
```

`MaxTransfer` is the most energy a block can put in at once, and `Capacity` the most each cable
holds, so a longer line holds more. Cables of the same kind that touch make one network. Different
kinds pass energy on to each other, each within its own limit.

A cable shows what it joins by its states. Name one for each set of sides, in the order down, up,
north, south, west, east: `Sides_None`, `Sides_D`, `Sides_NS`, `Sides_UWE` and so on. To have it
light up while there's energy in its network, add `Live_D`, `Live_NS` and the rest. A cable without
these states works too, and always looks the same.

It can have a sign on each end too, where the block it joins only takes energy in there (import),
only gives it out (export), or has been set to do both. For that, add `Flow_D`, `Flow_NS` and so on,
which are shown in place of the `Sides_` states while there's any sign, and `LiveFlow_D` and the
rest in place of the `Live_` ones. Their models have all three signs on every end, hidden, and they
share one animation. The mod holds it still at the frame that shows the right ones: what
`EnergyCable.frame` gives for the sum of `EnergyCable.sign` for each end. `tools/art/build.py` makes
Circuitry's.

The mod shows what a cable joins a tick after it's placed. To show it at once, so that players
never see it unjoined:

- Tag every block with energy, cables too: `"Tags": { "Infinite": ["Energy"] }` in its item. Our
  cables then join yours as they're placed. They join a block without the tag a tick later.
- Give a cable of your own the game's connected-block rules, with a shape for every state, its
  default one included. Circuitry's are in `Server/Item/ConnectedBlockRuleSets/Circuitry_Cable.json`,
  made by `tools/art/build.py`.

Cables notice blocks being placed, broken, loaded and unloaded, and sides being set. For a block
that gains or loses its energy some other way, call `EnergyNetworks.of(world).refresh(x, y, z)`.

## Fluids

Use `com.hytaleinfinite.api.fluid` for stored fluids. One bucket holds 1,000 mB.
The id is a case-sensitive string such as `Water`. An empty store has an empty id.
A tank accepts one kind at a time and can change kind after a complete drain.

Implement `FluidPorts` on a block component and register the component type with
`FluidLookup.registerComponent(type)` in setup. A tank open on every side can use
the same store for all faces. By default the side is a world direction.
For ports fixed to the model, return true from `localFluidFaces()`. Both
`FluidLookup.find` and `findAll` will then pass the local face to the component,
preserving a null side. Use `side.toWorld(rotation)` for labels in the world.

```java
private final FluidStore tank = new FluidStore(16_000);

@Override
public FluidPort fluidPort(@Nullable Direction side) {
    return tank;
}
```

Return `tank.input()` for a filling face, `tank.output()` for a draining face and
null for a disconnected face. A null side requests the whole block. Use
`FluidStore.CODEC` for persistence, `copy()` when cloning and `set(id, amount)`
when restoring the contents into a tank with its own capacity.

Include `"Tags": {"Infinite": ["FluidPort"]}` on the item so a newly placed fluid pipe
shows its connection immediately. The server resolves the real ports and their sides
when the network changes.

On the world thread, call `FluidLookup.find(world, x, y, z, side)` to get a port
on a loaded block. It resolves the machine's base, skips incomplete assemblies
and marks real changes for saving. Check for null. Look up both ends before
transferring. Pass the source, destination and maximum volume to
`FluidLookup.move(from, to, max)` to get the volume that moved.

Use `FluidLookup.findAll(world, x, y, z, side)` to visit all ports behind one
connection. Compare `FluidLookup.identity(port)` by reference to detect the
same reservoir behind two faces. Transfer through the original port to preserve
its permissions and save behavior.

A registered Hytale liquid works with the shared canister. For a tank-only liquid
or a custom world source name, register the id in plugin setup.

```java
FluidContainers.register("MyMod_Coolant", "Coolant");
FluidContainers.register("MyMod_Sap", "Sap", "MyMod_Sap_Spring");
```

Use the same stable id on the fluid port. Extra ids travel in the sample canister's
metadata. Use `FluidContainers.fill(empty, id)` and `FluidContainers.fluid(stack)`
to encode and recover the liquid. `WorldLiquids.hasSource(id)` checks for the
corresponding world asset. The default source name adds `_Source`. An explicit
source name allows a different convention. Each id and source must be unique.
Repeating the same registration is safe. A missing source leaves tank transfers
available and prevents pouring the liquid into the world.

Both `insert(id, amount, simulate)` and `extract(id, amount, simulate)` return the
volume accepted. A simulation must leave the port unchanged. The port must honour
that volume or any smaller amount until its state changes. This lets a pipe check
space at the destination before taking anything from the source.

Each extracting Circuitry pipe end moves up to 500 mB every three simulation steps (0.15 s).
The first destination rotates between attempts. The pipe skips full destinations
and other faces of the source. An idle network waits longer between attempts.
Circuitry tanks feed compatible ports directly below them. A 256,000 mB tank shows its first
fill mark as soon as it holds fluid and its last mark only when full.

The electric pump collects 1,000 mB per stroke for 512 E. Water stays in place. A lava
stroke removes one loaded source after checking the intake path, stored fluid type,
energy and remaining space. Both the pump and the Lava Generator use the fluid id
`Lava`. The generator accepts up to 4,000 mB and uses 100 mB per six-second burn.

Kinetic pipes transfer through the same ports. Each driven pump reaches 16 blocks in
either direction. The available volume per simulation step is half the absolute RPM,
rounded down, with a minimum of 1 mB while turning. Branches share this allowance.
Closing a valve cuts the route when the handle reaches its stop. All faces of a
mechanical tank share one port. Each block adds 8,000 mB and saves its own share.

## Personal experience

The development API offers [ExperienceProvider](../api/src/main/java/com/hytaleinfinite/api/entity/ExperienceProvider.java).
Register a provider on start-up and invoke the returned cleanup on shutdown.
Automatic selection requires exactly one provider. Keep its name and level curve
stable. A negative balance means there is no usable account.

Player-directed exchange compares the expected balance before reserving points.
Call the supplied inventory commit once, synchronously, on the player's world
thread. Restore the old balance if it returns false or throws. A failed commit
must leave the inventory unchanged. Vessel updates and repair quotations must
leave the original stack alone. See the [Rootstock provider](../mods/rootstock/src/main/java/com/hytaleinfinite/rootstock/PersonalExperience.java)
and [Stowage pump](../mods/stowage/SERVICES.md#experience--u10).

### Optional liquid experience

A progression provider may return an `ExperienceProvider.Liquid`. Its name
must match `name()`. Use a dedicated fluid with a stable rate of 1 to 1,000 mB
per point. `Liquid.id()` includes both the provider and the rate. A new rate
therefore cannot change the value of fluid already in a saved tank. Keep this
fluid out of free sources. Move only whole points. Rootstock uses 10 mB per
point and the [independent test account](../tools/interop/src/main/java/example/interop/Lessons.java)
uses seven.

A [tank](../api/src/main/java/com/hytaleinfinite/api/fluid/FluidPort.java)
that supports payments returns `balance(actor)` with a persistent physical
identity, fluid ID, amount and capacity. Replace the identity when replacing
the reservoir or changing its membership. A coordinate on its own is unsafe.
On the world thread, `exchange(actor, expected, id, after)` must recheck the
entire balance and face permissions before setting the **absolute** volume
in mB. Refuse a partial transfer or stale quote without changing the tank.
Keep the default methods if the reservoir cannot guarantee this.

### Optional food and medicine

A mod can declare a plain consumable through
[ServiceDose](../api/src/main/java/com/hytaleinfinite/api/entity/ServiceDose.java).
Choose `FOOD`, `HEALTH` or `STAMINA`, one immediate positive native effect,
and at most one empty vessel. Register in `Registrations.record` and pass the
returned callback to `Registrations.undo`. Each item needs a single provider.
Stowage excludes conflicting declarations, damage, debuffs, random or
scripted doses and effects with lasting modifiers. For automatic use the
player must allow the item explicitly by type or exact sample. See
[the test registration](../tools/interop/src/main/java/example/interop/Interop.java)
and [the service controls](../mods/stowage/SERVICES.md).

## Field reels

An optional Stowage integration can register an ordinary item with
[ReelMedia](../mods/stowage/src/main/java/com/hytaleinfinite/stowage/ReelMedia.java).
Supply a title, a list of installed sound event IDs and the interval in milliseconds.
Use short, authorised effects. The player sends one event at a time to its listener.
The interval can be 100 to 1,000 ms. Each recording can have up to 1,024 events.
A duplicate item registration fails. Keep the returned registration and close it
when your plug-in unloads. An ordinary valid item can still be ejected after you
unregister its recording. Removing the item definition itself needs a migration.
Playback belongs to the registration which started it. Closing it stops the
queue, including when you register the same item again. The listener must
start the new recording explicitly. Repeated closes only affect the original
registration.

## Items

New in 0.2. Items pass between blocks through **ports**. The game's chests and furnaces have them
already, so anything that follows the standard works with those too.

### Inventory catalogues for Glyph

An add-on that already exposes a generic inventory can use
[`Peripherals.registerInventory(lookup)`](../mods/glyph/src/main/java/com/hytaleinfinite/glyph/Peripherals.java)
to add read methods. The extra type follows `inventory` so existing Link Port
addresses remain valid. Explicit devices have priority. Glyph omits inventory
extensions if the operator disables `list` or `getItemDetail`. Retain the
registration and close it on shutdown. Avoid probing or loading an entire
route during discovery. Resolve the current, permitted sources at call time.
`Peripherals.itemVariant(stack)` supplies the same opaque variant as the
ordinary Lua inventory. A plain item has an empty variant string.

The [Stowage example](../mods/stowage/GLYPH.md) offers one page of at most
32 rows and an exact count. The extra view can never authorise a transfer.
Keep normal face, access, filter and overlap checks on the existing item port.

### Watching an aggregate inventory

The development API offers an optional `ItemPort.stockStamp()` for background
catalogue observers. Call it on the owning world thread for the current face.
A null result keeps ordinary polling. Otherwise compare the returned value to
the previous stamp for that endpoint. A different token signals that a fresh
read may be needed. The stamp covers items and fluids visible from that face.
It never represents a reservation or grants access. Re-resolve the face and
check permissions, filters and power on every real request.

Use an immutable opaque token and keep live inventories and worlds out of it.
A preview must leave the token unchanged. A committed edit to a member,
replacement or membership change must invalidate the previous view. If a
permission or route can change independently, use a dynamic stamp. Notify
active consumers at their usual interval even if the token stays equal.
The observer can then skip idle enumeration without serving cached permissions.

### Ports

A port is an `ItemPort`:

```java
int insert(ItemStack stack, boolean simulate); // returns how many of the stack went in
ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate); // null if there's none
default boolean canInsert();  // false if nothing can ever be put in
default boolean canExtract(); // false if nothing can ever be taken out
default long storageBase(long adjacentBase);
```

Pass the adjacent block's resolved base to `storageBase` when counting stock. Ordinary ports
return it unchanged. A filter can return the position of its backing inventory so a second
connection to the same chest doesn't count its contents twice.

Use `stockInputs(sample)` for an ordered set of permitted destinations. A designated
empty slot can advertise `designated(sample)`. A port may opt into `bulkStock()`
when it can accept a count independently of the native stack size. Query with
`visitStock` and transfer with `insertStock` or `extractStock`. Account for the
quantity returned by each call. Preserve these methods in lifetime and filter
wrappers. Use `FluidLookup.storageKey` for an entire bank and `identity` for
one reservoir within it.

The development build adds `ItemPort.stockSources()` for stock readers. The default returns
the port itself. A controller can return a live withdrawal view for each physical store.
Count only those views, using each view's `storageBase` to combine duplicate routes.
Keep the chosen view for the corresponding withdrawal and re-query for the next operation.
A pass-through filter must apply the original restrictions to each view it exposes.

To give a block ports, implement `ItemPorts` on one of its components:

```java
public final class MyMachine implements Component<ChunkStore>, ItemPorts {
    private final SimpleItemContainer input = new SimpleItemContainer((short) 1);
    private final SimpleItemContainer output = new SimpleItemContainer((short) 4);

    @Override
    public ItemPort port(@Nullable Direction side) { // the face it's reached through, or null
        return new ContainerPort(List.of(input), List.of(output));
    }
}
```

and register that component:

```java
type = getChunkStoreRegistry().registerComponent(MyMachine.class, "MyMachine", MyMachine.CODEC);
ItemLookup.registerComponent(type);
```

`ContainerPort` is a port onto the game's own item containers: things go into the first list, and
come out of the second. To have a container take only some things, give it a slot filter.

For blocks that don't keep their items in a component, register an `ItemProvider`:

```java
ItemLookup.registerProvider((world, x, y, z, side) -> myPortAt(world, x, y, z, side));
```

If a block always exposes an inventory on every side, add `"Tags": { "Infinite": ["ItemPort"] }`
to its item. This lets the game draw the connection as soon as a player places an item pipe.
The server checks the actual port and applies any faces closed with a wrench. Blocks with
conditional ports can leave the tag off and let the server decide when to connect them.

### Receiving freight

Use `com.hytaleinfinite.api.item.ParcelHandlers` when a block needs the whole delivery
to decide where its contents go. Register the base block ID during setup. Close the returned
registrations when the plugin stops.

```java
var intake = ParcelHandlers.registerReceiver("Example_Assembler",
    (world, pos, face, delivery, simulate) ->
        assemble(world, pos, face, delivery.contents(), delivery.product(), simulate));
var shared = ParcelHandlers.registerStorage("Example_Store",
    (world, pos) -> joinedInventoryAt(world, pos));
```

The receiver replaces ordinary insertion. The position is a packed `BlockPos` and the face
points toward the sending machine. A Packager can preview before accepting the wrapper.
A Repackager can call the receiver directly. Each call runs on the world thread.
A simulation must leave everything untouched. On a real call, validate the whole delivery
again, accept all of it and mark the affected blocks dirty, or take nothing and return false.
A refused package stays sealed for retry. `delivery.destination()` is the address.
`delivery.product()` is empty for ordinary stock.

Use `ItemPort.storageBase` for multiple faces of a single block. When several block positions
share storage, return the same live object for each position from `registerStorage`.
The stock ledger compares these references by identity. Returning null keeps the ordinary
storage base. Each block ID accepts one receiver and one storage rule.

### Counted stock and refunds

An automated port can have a destructive overflow rule. Ordinary `insert` reports
how many units that port accepted, including anything a player chose to discard.
An order, a catalogue or a refund needs the quantity actually stored. In API 0.10.0
use [StockTransfer](../api/src/main/java/com/hytaleinfinite/api/StockTransfer.java)
on the owning world thread. Apply it to the preview and to the payment. The scope
travels through synchronous adapters. It expires when the call returns or throws.

```java
int room = StockTransfer.insert(destination, offer, true);
int stored = room > 0 ? StockTransfer.insert(destination, offer.withQuantity(room), false) : 0;
int retained = offer.getQuantity() - stored;
```

The example assumes the caller still owns the offer. Retain the refused units at
the source. Recheck the exact stack, position, permissions and any price before
debiting. A preview cannot reserve capacity. For a priced withdrawal use
`StockTransfer.extract(source, max, filter, simulate)`. For an aggregate call,
use `StockTransfer.preserve(() -> port.insertStock(sample, units, simulate))`.
An implementation seeing `StockTransfer.preserving()` must exclude synthetic
supplies and report only real stock. A bridge cannot impose this rule on a
provider which ignores the contract.

### Liquid payments

Use [FluidLookup.move](../api/src/main/java/com/hytaleinfinite/api/fluid/FluidLookup.java)
for a direct transfer. Give a multi-output port the exact liquid ID with
`move(from, to, id, max)`. The displayed volume may belong to another liquid.
For a paid catalogue, wrap both reads and writes in `StockTransfer.preserve`.
Query each reservoir once and keep its face, filter and permission checks intact.

A source can implement [FluidPort.sendFluid](../api/src/main/java/com/hytaleinfinite/api/fluid/FluidPort.java).
Lock the physical source, offer up to the quoted number of mB through the single
callback and debit exactly what the receiver reports. Release the lock in
`finally`. If the receiver takes two of seven mB, the other five stay in the
source. A refused transfer costs zero even on an output-only valve.

The default implementation signals that reservations are unsupported. The legacy
path rechecks the quote and attempts to return rejected liquid through the same
port. An output-only add-on lacking the reservation hook cannot guarantee a
refund after a late refusal. The server logs any unresolved amount. An add-on
that changes stock and then throws has no reliable receipt. Avoid using either
kind of provider for guaranteed orders.

### Reading Kinetic equipment from a server plugin

Compile against the Kinetic and API jars. Import `com.hytaleinfinite.kinetic.workshop.WorkshopAccess`.
On the world thread pass an authenticated player's UUID and the coordinates of the placed
block. Check your own permissions and reach limits before accepting a target from a player.
The connection invokes the player's cancellable use hook. It never loads terrain.

```java
var device = WorkshopAccess.connect(world, x, y, z, playerId);
if (device != null) {
    var sample = device.read();
    if (sample != null && sample.drive() != null) {
        float rpm = sample.drive().rpm();
        float available = sample.drive().networkCapacity() - sample.drive().networkStress();
    }
}
```

`WorkshopAccess.Device` lists the supported devices. `input()` is the strongest settled signal.
`drive()` includes signed RPM, network state, section load and supply, total load and supply,
and network size. `readings()` maps each available `SignalReadings.Kind` to an immutable reading.
`metrics()` holds additional values by `WorkshopAccess.Metric`. Examples include valve travel
from 0 to 1, pump throughput in mB per pressure step, timers in twentieths of a second, and
the current sequencer step starting at 1 with 0 for idle. Flags use 0 and 1. A missing key
means that measurement is unavailable. The interface returns no item stacks or private labels.

Call `device.watch(change -> { ... })` to receive changes on the world thread. Keep the
subscription and close it when done. Changes within each sampling interval are combined.
The first reading has a null `previous()`. A null `current()` ends the subscription. Disconnect,
unload or replacement invalidates the connection. A new block of the same type needs a new
connection. `read()` then returns null. `watch` can return null when the device is gone or
the world has reached `MachineWatchLimit` (default 256). `MachineSampleTicks` defaults to 6.
Set `MachineWatchLimit` to 0 to disable subscriptions or `MachineAccess` to false to disable
this interface. Freight stations use their own access rules below.

### Controlling workshop devices

With `MachineControl` enabled (the default), use `level(0..15)` on a lever, `rpm`
on a Rotation Speed Controller, and `angle` on a Valve Handle. `delay(steps, inverted, queue)`
sets a timer or pulse device in twentieths of a second. Only repeaters accept queue mode.
`limits()` reads a Threshold Switch and `limits(Limits)` changes both limits together.

```java
var gear = WorkshopAccess.connect(world, x, y, z, playerId);
if (gear != null && gear.program(List.of(
        new Sequencer.Step(Sequencer.Mode.TURN, 90, 1),
        new Sequencer.Step(Sequencer.Mode.WAIT),
        new Sequencer.Step(Sequencer.Mode.TURN, 90, -1)))) {
    boolean started = gear.apply(WorkshopAccess.Action.PULSE);
}
```

Import `com.hytaleinfinite.kinetic.power.Sequencer` for these steps. The program accepts
up to five steps and clears the remaining slots. A pulse starts a powered, idle sequence
or releases a wait. A running program must stop before it can change.
Use `apply` for single actions such as flipping a latch or reversing a pump. Settings
and actions check the original player, block, use permissions and machine state each time.
An unsupported or blocked request returns false. Set `MachineControl` to false for
read-only access through this interface.

### Sending a temporary reading to a Display Link

Choose **Plugin** under More on a Display Link. From the world thread, publish a
nonnegative whole number, up to 96 characters of optional board text and a lifetime
of 1 to 60 simulation seconds. Check the return value each time.

```java
var link = WorkshopAccess.connect(world, x, y, z, playerId);
if (link != null) {
    boolean accepted = link.publish(42, "READY|BAY 2", 5);
}
```

Use an empty string for digits. A pipe starts a new row. Lettering uses the normal
board alphabet. A caption on the link takes precedence and can include `#` for the
number. A signal on the control face holds the current reading until its own expiry.
Updates received during a pause can appear on release if still valid. The reading
ends on expiry, disconnect, retuning, moving or replacing the link. To keep it live,
send a fresh sample before the timer runs out. This uses the same access and control
checks as other device writes.

### Controlling a freight station with Kinetic

This extension requires the Kinetic plugin. Compile against the matching Kinetic jar as
well as the API jar. From the world's thread, pass the server's authenticated player UUID
to `com.hytaleinfinite.kinetic.freight.FreightAccess`. Check your own permissions and reach
rules before allowing a player to select coordinates. A missing or private station can
return `null`. Connections never load a chunk.

```java
var link = FreightAccess.connect(world, x, y, z, playerId);
if (link != null) {
    var stock = link.read().stock();
    var order = link.order("Workshop", List.of(new ItemStack("Ingredient_Bar_Iron", 3)), false);
    // order.count() is the number sent. Check order.problem() for a refusal.
}
```

Only a Stock Link takes orders. Pass `true` to allow a partial shipment. A station's
`trigger()` fires its usual request or packing action. Use `send(face, inventory, slot)`
to move a sealed parcel from a real inventory through the chosen intake face.
The normal filters and capacity checks apply.

Keep the subscription returned by `watch(change -> ...)` and close it when you are done.
Each callback runs on the world thread after freight updates. The first reading has a
null `previous()`. Changes within a tick are combined and stock counts refresh roughly
twice per second. When the station disappears or access is lost, `read()` returns null
and the final change has a null `current()`. Reconnect to a replacement station.

### Moving items

- `ItemLookup.find(world, x, y, z, side)` returns a block's port as seen through one of its faces,
  or `null`. Changes made through it are saved with the block's chunk. A block that fills several
  block spaces, like a large chest, is found from any of them.
- `DroppedItems` handles items lying in the world: `collect` puts those in a box into a port, and
  `drop` and `scatter` let some fall. `fling` (new in 0.4) throws them, as the end of a belt does,
  and `within` (new in 0.4) finds those in a box, as a fan's stream of air does. `spawn` (new in
  0.5) puts a stack in the world at a point, moving as you say, as crushing wheels do with what
  they've crushed.
- `Containers` (new in 0.3) moves items from a slot of one container to a slot of another, or to a
  port, as many as fit, and never loses any.
- In the development build, `Containers.holdsItems(stack)` recognises both native containers with
  positive capacity and items that declare `"Tags": {"Infinite": ["PortableStorage"]}`.
  Use this tag on a bag with a custom save format so other mods can prevent nesting even when
  the bag is empty. It grants no access to the contents. A sealed Stowage store uses the
  same ID as an ordinary block. The helper also recognises its `StowageStore` metadata.
  A bridge to an existing item can call `Containers.registerPortable("Vendor_Satchel")`.
  For a dual-purpose item call `Containers.registerPortable("Vendor_Harness", "Cargo")`.
  Only a stack with that top-level metadata key then counts as a container. Even an
  empty value counts. Declare the rule inside `Registrations.record` and close the
  registrations at shutdown. Each bridge can withdraw its own rule independently.
  `Containers.hasAttachedInventory(stack)` recognises a native inventory declared
  on the item, a native `Container` document with a capacity or item list, or
  an active bridge declaration. A host that already has the portable tag can
  check for a second inventory this way. Use `holdsItems` for the broader
  question of whether an incoming item is a carrier.
  `Containers.isPortableSlot(container, slot)` follows the addressed slot in a
  combined inventory. Transfer helpers refuse to place a carrier inside an
  item inventory. Ordinary neighbouring slots remain usable.
  If you cache a decision, compare `Containers.portableRevision()` with the
  value you read before resolving it. The number changes on registration
  and removal, and is local to the current server process.
  Check the actual stack before accepting it into another portable store.
  Check the reverse path too. Check a mounted item and a picked-up machine before
  it becomes part of a carried inventory. Keep unknown item metadata intact if
  a provider disappears. The native unknown-item fallback can pass `isValid()`.
  A missing definition grants no authority to reinterpret its count or attachments.
  See [provider examples and migration trials](../mods/stowage/INTEROP.md).
- A `ScatterOnBreak` system drops what a block holds when it's broken. Subclass it for each
  component: `new ScatterOnBreak<>(type, MyMachine::contents) {}`.

The Kinetic mod's chutes work this way. Each takes up to 16 of a thing at once from the block
above, or of what's dropped on its top, and hands it to the block below, at four blocks a second.
Over open space it falls out. A column of chutes takes only what the block at its bottom accepts.

Its belts (new in 0.4) are ports too. A belt that's going takes things put on it from above or
from its sides, or from behind, through the end it comes from, and hands what reaches its other end
to the port beyond that. Nothing can be taken off a belt through a port: what's on it is on its
way somewhere.

### Work tops

New in 0.3. A depot holds things out on its top for machines to work on where they lie. A machine
that works from above stands two blocks over it, with a clear block between them, and finds it:

```java
Worktop top = ItemLookup.worktop(world, x, y - 2, z); // null if there's none
ItemStack there = top.held();                         // null if nothing lies on it
top.claim(starting);                                  // keeps it there, every tick you've a use for it
boolean made = top.make(1, things, false);            // one of it becomes these things
```

To make a block of your own one, implement `Worktop` on one of its components, and register that
with `ItemLookup.registerComponent`. New in 0.4: for a block that doesn't keep what's on it in a
component of its own (a belt keeps all that's on it in its first block), register a provider
instead:

```java
ItemLookup.registerWorktops((world, x, y, z) -> myWorktopAt(world, x, y, z)); // or null
```

A machine claims what it's working on every tick: a belt holds a thing still under a machine that
does, and lets it go on a few ticks after the machine stops.

New in 0.4. A block that a machine works in from above without holding things out on a top, like
the basin a mixer stirs, implements `Workplace` on one of its components instead (a `Worktop` is
one too), registered the same way: an `Overhead` machine placed on it goes a block higher as well.
`ItemLookup.isWorkplace(world, x, y, z)` says whether a block is either.

### Things lying out

New in 0.4. Things that lie out in the open on a block, as they do on a depot or a belt, can be
treated where they lie: a fan's air washes, cooks or smelts them. A block of your own shows what
lies on it by implementing `OpenItems` on one of its components, registered with
`ItemLookup.registerComponent`; or, for a block that keeps what's on it elsewhere, with a provider:

```java
ItemLookup.registerOpen((world, x, y, z) -> myOpenItemsAt(world, x, y, z)); // or null
OpenItems open = ItemLookup.open(world, x, y, z);                           // null if none lie there
int done = open.treat(treatment);  // a tick of a treatment, on each thing lying there
```

Each thing lying out is an `OpenItems.Lying`: its stack, where it is, how far it has got with being
treated, and `become(things)`, which it does when that's done (nothing at all, if it's used up).
Keep its `Treated` with the thing, and save it as `Treated.CODEC`, so that a treatment carries on
where it left off. A `Treatment` says what it treats, how many ticks a stack takes, and what it
makes of it. Starting another treatment, or the thing turning into something else, starts it again.

`ItemDisplays` shows what lies on a block, as it does on a depot. Those items are only there to be
seen: nobody can pick them up, and they aren't saved with the world. `ItemDisplays.pile` lays out
a stack as a small pile, and each item can be turned and tipped (new in 0.4), as things are that
ride up a belt's slope.

For one stationary display with its own lifetime, call `ItemDisplays.spawn(store, shown)` on the
world thread. It returns an entity reference or `null` on failure. Keep that reference and remove
the entity when the display ends. The position anchors the item model at its origin.

### Chests and furnaces

- **Chests** take and give through every side. One whose loot is still to be rolled stays closed
  until a player opens it.
- **Furnaces**, and the game's other benches that work by themselves, take things from above and at
  their sides, and give what they've made through any side. From above, something to work on goes
  in first; from the side, fuel does. A bench filled through a port sets to work without a player,
  and stops when it has nothing left to work on, to save its fuel. One a player switched on is
  left on.

## Machine recipes

New in 0.2. What a machine makes is set by ordinary Hytale recipes that name the machine as their
bench, so any mod or pack can add some with no code. Put each in a file of its own under
`Server/Item/Recipes`:

```json
{
  "Input": [{ "ItemId": "Plant_Crop_Wheat_Item", "Quantity": 5 }],
  "PrimaryOutput": { "ItemId": "Ingredient_Flour", "Quantity": 1 },
  "Output": [{ "ItemId": "Ingredient_Flour", "Quantity": 1 }],
  "BenchRequirement": [{ "Type": "Processing", "Id": "Kinetic_Millstone" }],
  "TimeSeconds": 5
}
```

| Machine | Id | Time |
| --- | --- | --- |
| Millstone | `Kinetic_Millstone` | `TimeSeconds` at 16 RPM or less, half that at 32, and so on |
| Mechanical Saw | `Kinetic_Mechanical_Saw` | One item per pass. At 20 steps per second start with `TimeSeconds × 20` units of work, cut below five units left, then allow 20 units for discharge. Each step removes at least one unit, increasing to the shaft speed in RPM divided by 24, rounded up. |
| Press | `Kinetic_Press` | A stroke, which is 1.6 turns of its shaft |
| Pulverizer | `Circuitry_Pulverizer` | `TimeSeconds` |
| Grinder | `Circuitry_Grinder` | 1.5 seconds for metal and 3 for other jobs, set by `TimeSeconds` |
| Assembler | `Circuitry_Assembler` | 1.2 or 2.4 seconds, set by `TimeSeconds` |
| Foundry | `Circuitry_Foundry` | 0.8 or 2.5 seconds, set by `TimeSeconds` |
| Centrifuge | `Circuitry_Centrifuge` | 1.25 or 2.5 seconds, set by `TimeSeconds` |
| Powered Furnace | `Furnace`: the game's own recipes | Half of `TimeSeconds`, but at least a second |
| Fan through water or a Mist Screen | `Kinetic_Washing` | 7.5 seconds for up to 16 items |
| Fan through fire, a lit campfire, burning brazier or Ember Screen | `Kinetic_Smoking` with `Campfire` fallback | The same |
| Fan through lava or a Kiln Screen | `Kinetic_Blasting` with `Furnace` fallback. Unsuitable items burn away. | The same |
| Fan through a Veil Brazier | `Kinetic_Haunting` | The same |
| Mixer | `Kinetic_Mixer` | 2.3 seconds at 64 RPM, 0.8 at 256, a little longer for each halving of its speed; a recipe's `TimeSeconds` makes that as many times longer as it's over 5 |
| Mixer, besides | `Cookingbench` and `Alchemybench`: the game's own recipes that take two or more kinds of thing | As its own that don't say |
| Crushing wheels | `Kinetic_Crushing`, or else `Kinetic_Millstone` | One thing alone, a twentieth of `TimeSeconds` at any speed; a stack, about `TimeSeconds` × 12.5 ÷ RPM for each doubling of its size, so 5 seconds for four of 12.5 seconds' work at 64 RPM |

Air processing checks that a full input batch is present before starting. An output's
`Metadata.Chance` applies separately to each completed batch. The nozzle switches the
fan to radial item movement and takes the place of a processing screen.

New in 0.4. A mixer's recipes can take several things at once, from the basin under it, and can
need heat: give the bench requirement the category `Heated` or `Superheated`, and the basin has to
be heated by a burner under it that's burning, or burning fiercely.

```json
{
  "Input": [{ "ItemId": "Ingredient_Bar_Copper", "Quantity": 1 }, { "ItemId": "Ingredient_Bar_Iron", "Quantity": 1 }],
  "PrimaryOutput": { "ItemId": "Ingredient_Bar_Bronze", "Quantity": 2 },
  "Output": [{ "ItemId": "Ingredient_Bar_Bronze", "Quantity": 2 }],
  "BenchRequirement": [{ "Type": "Processing", "Id": "Kinetic_Mixer", "Categories": ["Heated"] }]
}
```

Of the game's recipes it borrows, alchemy needs heat, and so does cooking that burns fuel: the fuel
itself isn't taken. Recipes that take the most things are tried first. A machine of your own can
mix too: `MachineRecipes.crafted(bench)` lists a bench's recipes, `MachineRecipes.ingredients` what
one takes besides fuel, `MachineRecipes.take` which of the things on hand make those up, and
`MachineRecipes.heat` how hot it needs them.

A machine of your own finds what it makes of a stack, in a recipe with that as its one ingredient:

```java
CraftingRecipe recipe = MachineRecipes.find("My_Machine", stack); // null if it makes nothing of it
```

`MachineRecipes.of("My_Machine")` lists all its recipes.

New in 0.5. An output can come only so often: give it a `Chance` from 0 to 1 in its metadata. The
crushing wheels roll for each thing they crush, so this recipe makes one crushed iron ore and, three
times in four, another:

```json
{
  "Input": [{ "ItemId": "Ore_Iron", "Quantity": 1 }],
  "PrimaryOutput": { "ItemId": "Kinetic_Crushed_Iron", "Quantity": 1 },
  "Output": [
    { "ItemId": "Kinetic_Crushed_Iron", "Quantity": 1 },
    { "ItemId": "Kinetic_Crushed_Iron", "Quantity": 1, "Metadata": { "Chance": 0.75 } }
  ],
  "BenchRequirement": [{ "Type": "Processing", "Id": "Kinetic_Crushing" }],
  "TimeSeconds": 12.5
}
```

New in 0.6. The Mechanical Press, Deployer and Basin respect `Metadata.Chance` on recipe
outputs. A chance of 0 skips the product. A chance of 1 always gives it. Machines reserve
room for every possible product together before rolling. A completed job consumes its
ingredients even when all its rolls miss. Bulk pressing rolls once per output per job.
A missed liquid leaves the other liquid on its assigned Basin outlet. The Field Guide
shows each possible product and its odds.

For a machine of your own, `MachineRecipes.possible(recipe)` returns the largest possible
item yield. Use `Containers.fits(buffer, products)` for an unfiltered output inventory.
Call `MachineRecipes.made(recipe, random)` once at completion. The returned stacks keep
their item data with the `Chance` key removed. `MachineRecipes.chance(output)` reads
the probability without rolling.

### Assembling

New in 0.6. An assembler takes ingredients in any order. One stack can supply several of the
same ingredient. It leaves any extra items in place and waits if its output is full. Each row
below is one job.

| Ingredients | Result | Seconds |
| --- | --- | --- |
| 3 copper bars and 1 iron bar | 2 heating coils | 1.2 |
| 2 iron bars, 1 copper bar and 1 cobalt bar | 2 pistons | 1.2 |
| 3 iron bars and 1 copper bar | 2 machine frames | 2.4 |
| 2 iron bars and 2 stone bricks | 1 chimney | 1.2 |
| 2 copper bars and 2 fibre | 12 cables | 1.2 |
| 1 machine frame, 1 copper bar, 1 cyan crystal and 1 heating coil | 1 battery | 2.4 |
| 1 steel ingot and 1 copper bar | 2 machine frames | 2.4 |
| 1 electrum ingot and 2 copper bars | 3 heating coils | 1.2 |
| 1 carbon fibre and 2 copper bars | 16 cables | 1.2 |

To add a recipe, use the same `Input` and `Output` lists as above and set the processing bench
to `Circuitry_Assembler`. The assembler has four input slots and one output. The grinder has
one input and three outputs. When grinding ore it combines nine small pieces from the second
output into one concentrate in the first. Pieces of the secondary metal collect in the third
output. Feed them back into the grinder in groups of nine for whole concentrates. The pulverizer
turns each concentrate into a dust of that metal.

### Separation and casting

The centrifuge has one input and two outputs. It holds 10,000 E, takes up to 512 E per transfer
and uses 64 E per working tick. The foundry has two inputs and one output. It holds 50,000 E,
takes up to 1,024 E per transfer and uses 128 E per working tick. Both use the normal item and
energy ports on every assembled part. A live signal at the base pauses the current batch.

| Machine | Input | Output | Seconds |
| --- | --- | --- | --- |
| Centrifuge | 1 concentrate | 1 matching crystal and 3 small dusts of the secondary metal | 2.5 |
| Centrifuge with Fluid Attachment | 1 concentrate and 1,000 mB water | 2 matching crystals | 3.75 |
| Centrifuge | 1 carbon dust from pulverized charcoal | 1 carbon fibre | 1.25 |
| Foundry | 2 identical metal crystals | 3 matching bars | 2.5 |
| Foundry | 1 iron bar and 1 carbon dust | 1 steel ingot | 0.8 |
| Foundry | 1 gold bar and 1 red crystal | 1 electrum ingot | 2.5 |

The Fluid Attachment holds up to 16,000 mB of water. Place it beside the base of a
built Centrifuge. Auto selects a wash if a full bucket is available at the start of a
concentrate batch. Wash only waits for water. The chosen recipe stays with work in
progress. Water is spent once, when the outputs fit and the batch finishes.

Each dry concentrate recipe uses the same secondary metal as the grinder. For example, three copper ores
yield four copper concentrates and nine small gold pieces in the grinder. Spin the four copper
concentrates for four copper crystals and twelve small gold dusts. The foundry casts those four
crystals into six copper bars. Its two input slots accept ingredients in either order, and a pair
of crystals can share a slot.

### Powered machine settings

Set `Packs` to the bench ID for automatic packing. After each job the machine tries one
packing recipe on the second output. It consumes the pieces only if the full result fits in
the first output. The third output is reserved for byproducts.

For machines using Circuitry's `CircuitryMachine` component, `InputSlots` can be 1 to 4 and
`OutputSlots` can be 1 to 3. Each defaults to 1. The screen names the slots `Input`, `Input2`,
`Input3`, `Input4` and `Output`, `Output2`, `Output3`, up to the counts it needs. Set `LongCycle`
in seconds to switch to the `WorkingLong` block state for recipes that take at least that long.
Leave it out for a machine with a single `Working` state. The minimum recipe duration is one
second by default. Set `MinimumTime` in seconds to change it for one machine after applying
its speed multiplier. The foundry uses 0.8 so a steel ingot takes 24 ticks at 30 ticks per second.

## Screens

New in 0.3. `BlockScreen` is a page that a block opens for a player. It keeps what the player sees up
to date, and closes if the block goes:

```java
public final class MyScreen extends BlockScreen {
    private MyScreen(PlayerRef player, World world, Vector3i block) {
        super(player, world, block, "Pages/MyMod/My_Machine.ui");
    }

    @Override
    protected boolean isThere() { ... } // whether the block still stands at x, y, z

    @Override
    protected Collection<String> buttons() {
        return List.of("Faster", "Slower");
    }

    @Override
    protected void click(String button) { ... }

    @Override
    protected void show(View view) { // once a second, and after every click
        view.text("#Speed", "16 RPM");
        view.visible("#Running", true);
    }

    @Override
    protected void showLive(View view) { // every tick: what changes all the time
        view.text("#Energy", "1,234 E");
    }
}
```

Set everything there is to see each time: only what has changed is sent. A player whose connection
is too slow for something new every tick is sent it less often.

Its layout is an ordinary `.ui` file under `Common/UI/Custom`, in which:

- each of the buttons is a `Button` with its name, and one more, `#Close`, closes the screen;
- anything `show` makes visible starts with `Visible: false`.

Register it as a page with the game's own `OpenCustomUIInteraction.registerBlockEntityCustomPage`,
and have the block's `Use` interaction open that.

### Slots

A block that holds items can have slots for them on its screen. Say which slots of its containers
they are, and what goes in each:

```java
    @Override
    protected List<Slot> slots() {
        return List.of(
            new Slot("Input", machine.input(), (short) 0, machine::takes),
            Slot.output("Output", machine.output(), 0)); // players only take things out of this one
    }
```

The layout then has an `ItemGrid` of one slot with each of those names, and two more, which show what
the player carries: `#Storage`, of 36 slots, and `#Hotbar`, of 9. `BlockScreen` does the rest. A click
on something the player carries puts it in the first slot that takes it, or in place of what's
there; a click on one of the block's slots takes out what's in it. A right click moves just one.

For a screen that records examples, override `sampleClick(Slot slot, ItemStack carried)`.
The server supplies the stack from the player's inventory with a null slot, or the selected
block slot with a null carried stack. A carried stack may be empty. Return `true` to handle
the click yourself and keep the default transfer from running. Save any changed rules with
`BlockEntities.markChanged`. Circuitry's Item Filter stores one example per slot, never
exposes the samples as inventory and discards them when the block breaks.

```
ItemGrid #Input {
  Anchor: (Left: 80, Top: 148, Width: 60, Height: 60);
  SlotsPerRow: 1;
  AreItemsDraggable: false;
  Style: (SlotSize: 60, SlotIconSize: 52, SlotSpacing: 0, SlotBackground: "My_Machine/Slot.png");
}
```

The mods' own screens each look like the front of their block. The pictures come from
`tools/art`, with the buttons, lights and words set on top of them.

Circuitry's recipe machines and Fuel Generator reserve the strip above the name for motion.
Only one picture is visible there at a time, from `#Top1` to `#Top16` while working or
`#TopIdle` at rest. The assembler and foundry follow the batch so even a short job gets a
complete stroke. Drives and heat effects loop every 32 world ticks across consecutive jobs.
An interruption parks the mechanism and leaves the progress display between the slots intact.
The Large Generator uses separate piston and fire pictures.

## Machines built from parts

New in 0.3. A machine can be one that players build. They place it, then put each of its parts,
which are blocks of their own, where it goes: a glowing outline shows them where. With the last
part in, the machine unfolds, and its own model takes the place of theirs. Break a part and
the other parts reappear immediately. The controller keeps its contents.

The inventory icon and the model in hand show the finished machine. The first block placed
in the world shows its controller. Give the item a still `Model` and `Texture` under `Items/`,
centre the full machine over the hand and set the item's `Scale` so it fits in one block.
Use the same geometry and texture as its `Built` or `On` state. The art generator's
`held_item` helper does this with `miniature=True`.

The machine's block uses the `InfiniteAssembly` component and the `Infinite_Assembly` interaction.
For example, this controller stands at the front of a machine that is three blocks wide.

```json
"Model": "Items/MyMod/Engine_Held.blockymodel",
"Texture": "Items/MyMod/Engine_Held.png",
"Scale": 0.333333,
"BlockType": {
  "CustomModel": "Blocks/MyMod/Engine_Base.blockymodel",
  "VariantRotation": "NESW",
  "BlockEntity": {
    "Components": {
      "InfiniteAssembly": {
        "Key": { "F": "My_Frame", "P": "My_Piston" },
        "Layers": [["FFF", "F*F"], ["PPP", "   "]],
        "UnfoldTime": 1.5,
        "Sound": "My_Unfolding_Sound",
        "Particles": "My_Puff_Of_Steam",
        "Screen": "My_Engine"
      }
    }
  },
  "Interactions": { "Use": { "Interactions": [{ "Type": "Infinite_Assembly" }] } },
  "State": {
    "Definitions": {
      "Unfold": {
        "CustomModel": "Blocks/MyMod/Engine.blockymodel",
        "CustomModelAnimation": "Blocks/MyMod/Engine_Unfold.blockyanim"
      },
      "Built": {
        "CustomModel": "Blocks/MyMod/Engine.blockymodel",
        "CustomModelTexture": [{ "Texture": "Blocks/MyMod/Engine.png", "Weight": 1 }]
      }
    }
  }
}
```

| Field | Meaning |
| --- | --- |
| `Key` | The block that each letter in its `Layers` stands for. |
| `Layers` | Where its parts go, in layers from the bottom up. Each is rows from back to front, and each row goes from left to right, as someone sees it who stands before the model's front, its +Z side. `*` is the machine itself, and a space is nothing. A part can be up to 4 blocks from it. |
| `UnfoldTime` | How long it takes to unfold, in seconds. Leave it out, or the state `Unfold`, and it's built at once. |
| `FitTime` | Optional. The machine shows its `Fit` state for the first few seconds of `UnfoldTime`, then switches to `Unfold` for the rest. Set this to a positive duration shorter than `UnfoldTime`. |
| `Sound` | The sound event that's heard as it starts to unfold. |
| `Particles` | The particle system that's seen where each of its parts was, as it starts to unfold. |
| `Screen` | The screen it opens once it's built: the name that `BlockScreen.register("My_Engine", MyScreen::open)` gave one. |

On the first world tick after a part goes missing, the machine disconnects its ports,
shows its base and restores each surviving part's original shape. This also applies
during construction. Older saves in the `Fold` state return to the base when incomplete.
Replacing a missing part starts the normal assembly sequence again.

A part is any block with the `InfinitePart` component. Many machines can use the same parts, and
Circuitry provides `Circuitry_Machine_Frame`, `Circuitry_Heating_Coil`, `Circuitry_Piston`,
`Circuitry_Chimney` and `Circuitry_Solar_Cell`.

```json
"BlockType": {
  "Material": "Solid",
  "Opacity": "Transparent",
  "BlockEntity": { "Components": { "InfinitePart": { "Outline": "My_Frame_Outline" } } },
  "State": {
    "Definitions": {
      "Built": {
        "CustomModel": "Blocks/MyMod/Nothing.blockymodel",
        "Interactions": { "Use": { "Interactions": [{ "Type": "Infinite_Assembly" }] } }
      }
    }
  }
}
```

By default a fitted part uses the invisible, solid `Built` state. `Outline` is the particle
system that marks its place.

To fit collision to a machine's shape, register a selector with
`AssemblyPart.registerBuiltState(controllerId, selector)` during setup. The selector takes
the spot in the plan, the controller rotation and the part rotation. Return a state name
beginning with `Built`. A part missing that variant falls back to `Built`. Supply the
variants on each compatible grade and keep the part's component in every state.
Match the hitbox and interaction hitbox on each fitted part and on each completed
controller state. For a moving part, cover its range of motion and keep the spaces
outside its travel open.

Use `Blocks.boxes` for the physical shape at each part and `Blocks.base` to find the
controller. For an open space above a deck, use `Empty` material, a small valid selection
shape outside the walking path and no Use interaction. Players can walk through it.
`Blocks.isClear` still returns false so a placement cannot overwrite a fitted part.
`BlockBreaking.hardness` treats that space as unbreakable. Placement rays pass
through it to the next physical surface.

Two things about particles that the server doesn't check but players' games do: a particle's
picture must be a multiple of 32 pixels each way, or it isn't shown; and the opacity and size that
each frame of its `Animation` gives are multiplied by those of its `InitialAnimationFrame`, so if
that one's `Opacity` is 0, it's never seen. `gradlew checkParticles` checks both in these mods.

While a machine's built, it and its parts count as one block. Energy, items, sides, the Probe and
the Wrench all reach it through any of them, and `Blocks.base` finds it from any. Until it's built,
nothing puts energy or items in it or takes any out. Code that works a machine each tick waits for
that, and sets it back to the right state when it stops:

```java
String idle = Assemblies.idleState(world, x, y, z);
if (idle == null) {
    return; // It isn't built, or is still unfolding.
}
Blocks.setState(world, x, y, z, works ? "Working" : idle);
```

To offer several grades of a part, call `AssemblyPart.registerTiers(nameKey, blocks)` once
with the block IDs in increasing order of quality. A plan asking for the first ID accepts any
grade in the list. Plans specifying a higher grade require that exact ID. Call
`Assemblies.quality(world, pos)` at the controller or any of its parts for the average installed
grade. It returns zero until the machine has unfolded or if it has no graded parts.

## Tools for players and modders

- **Infinite Probe.** Right-clicking a block lists what the mods know about it. Add your own lines
  with `Inspector.register((world, x, y, z, lines) -> ...)`, for example a machine's progress or
  a tank's contents.
- **Infinite Wrench.** Right-clicking a side of a block, or the end of a cable, sets what that side
  does (see Sides).
- **Commands.** `/infinite inspect <x> <y> <z>` prints the same lines. `/infinite place <block>
  <x> <y> <z> [facing]` places a block facing a direction, which is handy for testing builds.
- With **Kinetic**, `/kinetic goals` shows the caller's next unfinished goal.
  The `kinetic.inspect` permission allows two read-only commands. Use
  `/kinetic network <x> <y> <z>` for a loaded drive's speed, stress, largest
  source and load, and the location of an overspeed fault. Use
  `/kinetic settings <search>` for a case-insensitive lookup of server settings.
  Maps and lists show their entry counts.
- Use `/kinetic captions on` for workshop sounds, `/kinetic captions alerts` for
  bells, whistles, train events, lift gates and delivery notices, or
  `/kinetic captions off` to hide captions. The choice is saved per character.
  `CaptionRows` sets the number of visible lines from 1 to 4 and `CaptionSeconds`
  controls the display time from 1 to 10 seconds. Both default to 3.
- **Creative tab.** Put items in the Infinite tab with `"Categories": ["Infinite.Power"]`, or
  `Transmission`, `Machines`, `Logistics`, `Materials` or `Tools`.
- **Helpers for machines.**
  - `WorldTicks.register(world -> ...)` runs code once per world tick.
  - `BlockTracker` keeps the positions of every loaded block with a component.
  - `BlockConfigSync` refreshes a placed block's settings from its type when the block loads.
  - `BlockFrames` holds a block still at one frame of its animation, for every player. A block with
    more looks than it could have states can have them in an animation instead.
  - `Fluids` reads the fluid in a block and its level, and works out which way it flows: down
    where it falls, otherwise from higher levels to lower. Sources and still pools don't flow.
  - `Blocks.base` finds where a block that fills several block spaces keeps its data.
  - `BlockHit` works out which side of a block a player points at, and where on it; `BlockHit.eye`
    is where the player's eyes are.
  - `KineticPlacement.clicked` finds the block a player clicked to place one beside it, for
    blocks that do something else when another is placed on them, as a belt takes a shaft into
    itself. `KineticPlacement.isInWheel` says whether a block stands in a wide block's wheel.
  - `Pushing.push` (new in 0.4) moves a player or a creature along, a little each tick, as a belt
    carries them or a fan's air blows them. It works out how hard to push each player from how
    fast they then go.
  - `Blocks.boxes` (new in 0.4) gives the boxes a block fills of its space, turned as it's placed,
    as a fan uses to tell how far into a block its air gets.
  - `WrenchInteraction.register((world, buffer, player, block) -> ...)` (new in 0.4) gives the
    wrench something to do with a block of your own. Return true if it did something.
  - `BlockBreaking` (new in 0.5) is for machines that break blocks. `hardness` says how hard a
    block is to a machine: stone is 1.5, and every other block is as many times that as an iron
    tool takes blows to it; 0 for a block that gives way at once, -1 for one nothing can break.
    `crack` shows a block cracked part of the way, as a player's tool does, and `hitSound` plays a
    quiet blow at it. `shatter` breaks it as the game does for a player's tool: its sound and dust,
    and what it drops, a chest's contents too.
  - `Creatures` (new in 0.5): `touching` finds the players and creatures in a box, and `hurt` hurts
    one with a damage cause of your own (a JSON file in `Server/Entity/Damage`, which can give it a
    death message), unless it's a player in creative mode. `put` moves one to a point, a player
    too, whose own game would otherwise keep them where it had them.
  - The server registers systems by class, so subclass both helpers for each use, for example
    `new BlockTracker(type) {}`.

## Reloading a mod on a running server

The server's `plugin reload` command starts a new copy of a mod. Entries that the old copy left
in the API's tables would then clash with the new ones. Collect them in a
`com.hytaleinfinite.api.Registrations` and take them back on shutdown.

```java
private final Registrations registrations = new Registrations();

@Override
protected void setup() {
    registrations.record(this::register);
}

@Override
protected void shutdown() {
    if (!HytaleServer.get().isShuttingDown()) registrations.close();
}
```

Use `record` again around anything you register in `start`. If the work throws, everything
recorded so far is taken back.

This covers entries made through `SignalInputs`, `SignalOutputs`, `SignalReadings`,
`SignalFittings`, `WireFaces`, `Inspector`, `WrenchInteraction`, `MachineControls`, `WorldTicks`,
`ItemLookup`, `BlockMotion`, `BlockPresets` and `PipeConnections`. Other tables, including energy,
fluids, rotation and screens, keep their entries. A mod that uses those still needs a server
restart. `ParcelHandlers` returns registrations of its own to close.

## Things to know

- **Dormant blocks.** The game keeps block entities dormant in parts of the world that no player
  is near. Systems see such blocks unload when the player leaves and load again when the player
  returns. Keep a machine's state in its component and carry on from it when the block loads.
- **Block animations.** The game counts the changes to each chunk section's block animations and
  sends the count with each change, so players' games can drop late ones. When the last animated
  block in a section goes, the game forgets the count and starts again from 1, and players who saw
  the old count ignore what comes after: a machine rebuilt where one stood stays still for them.
  The API keeps kinetic blocks right. Code that animates other blocks through the game's
  `BlockAnimationModule` should call `BlockAnimations.afterChange(world, x, y, z)` after each
  change, and set the block's phase again when it returns true.
- **Settings and state.** Read settings (speeds, capacities, rates) from the block's type, and keep
  only state (stored energy, progress, a speed players or the world change) in the placed block.
  Then balance changes reach blocks that are already built.
