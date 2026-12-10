# The Infinite standard

This page explains how to make a mod's blocks work with the Infinite mods and with each other's:
rotation, energy, and the tools players use to inspect them. Everything here comes from
`Infinite:API`. Depend on it in your manifest:

```json
"Dependencies": { "Infinite:API": ">=0.1.0" }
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
| `Shape` | `Shaft`, `Cog` or `Face` | How the block connects (below). Default `Shaft`. |
| `Speed` | RPM | Makes the block a source that drives its network at this speed. Positive turns it counterclockwise seen from its front. |
| `Capacity` | SU per RPM | Stress a source can carry for each RPM it turns at. |
| `Impact` | SU per RPM | Stress the block puts on its network for each RPM it turns at. |
| `Teeth` | count | Teeth on the block's gear, if it has one. Neighbouring gears are turned half a tooth apart so they look meshed. |

The values always come from the block's type, not from the placed block. When an update changes
them, blocks that are already placed change too.

### Axis and front

A block's axis is its model's +Y axis, turned the way the block was placed. Its front is the end
of the axis that +Y points out of. Shafts usually use `"VariantRotation": "Pipe"` (three axes).
Blocks with a front use `"UpDownNESW"` (six facings).

- **Shaft** connects at both ends of its axis.
- **Cog** is a shaft with teeth. It also meshes with cogs beside it that share its axis, and
  meshed cogs turn opposite ways.
- **Face** connects only at its front: a motor's output, or a machine's input.

Two neighbours connect when both connect through the face they share.

### How a network behaves

- Every source wants to drive the network at its `Speed`, and the fastest one sets it. If two
  sources would turn it in opposite directions, the network is **jammed** and stops. A loop of
  gears that can't all turn the way they're linked also jams it.
- Each part's stress is its `Impact` times its RPM. If the network's total stress is more than its
  total capacity (each source's `Capacity` times its RPM), it is **overstressed** and stops.
- A network can have at most 4,096 parts.
- Networks are solved again only when a part is placed, removed, loaded or unloaded, never on every
  tick, so big still networks cost nothing.

Read a network from code on the world's thread:

```java
KineticNetworks networks = KineticNetworks.of(world);
float rpm = networks.speed(x, y, z);              // signed; 0 when stopped
KineticNetworks.Node node = networks.node(x, y, z); // null if the block is in no network
// node.network().status(): RUNNING, IDLE, JAMMED, OVERSTRESSED or TOO_LARGE
// node.network().stress(), .capacity(), .size()
```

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
`Reverse` state when the block turns backwards. All parts follow one clock, so connected parts stay
lined up: whenever a network changes, every block in it is sent its angle at the same moment, and
again a moment later, so a part added to a turning network meets the others. `Rotor_Spin` is one
counterclockwise turn of `Rotor` about +Y every 60 frames.

The standard cogwheel has 10 teeth, and its first tooth points along +X in the model. A gear of
your own meshes with it when its teeth are as many, or it says how many it has in `Teeth`.

### Gauges

A block can show its speed on a gauge, read the same way on every block:

1. In the model, put the needle under a node named `Needle`, at the dial's centre, unturned. Build
   the needle under it pointing at the bottom of the scale: 225 degrees counterclockwise from +X,
   seen from the front of the dial (+Z in the node's frame). The scale sweeps 270 degrees clockwise
   from there. A second dial, on the back of the block, has its needle under `Needle_Back`, in a
   node turned to face the other way, so it too reads clockwise.
2. In the block type, add a state for each reading, using the shared animations, which turn `Rotor`
   as `Rotor_Spin` does and hold `Needle` and `Needle_Back` at the reading:
   ```json
   "Gauge_0": { "CustomModelAnimation": "Blocks/Infinite/Gauge/Spin_0.blockyanim" },
   "Reverse_Gauge_0": { "CustomModelAnimation": "Blocks/Infinite/Gauge/Spin_Reverse_0.blockyanim" },
   ```
   and so on up to `Gauge_12` and `Reverse_Gauge_12`, in place of the `Reverse` state.

The API switches the block to the state for its reading whenever its speed changes. Readings go up
evenly to 2 at 8 RPM, then by 2 for each doubling: 16 RPM reads 4, 64 RPM reads 8, and 256 RPM,
the top of the scale, reads 12. `KineticAnimation.gaugeLevel(speed)` gives the reading for a speed.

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

Generators push what they make, while batteries and machines accept it. Cables, coming in a later
version, will carry it between them.

## Tools for players and modders

- **Infinite Probe.** Right-clicking a block lists what the mods know about it. Add your own lines
  with `Inspector.register((world, x, y, z, lines) -> ...)`, for example a machine's progress or
  a tank's contents.
- **Commands.** `/infinite inspect <x> <y> <z>` prints the same lines. `/infinite place <block>
  <x> <y> <z> [facing]` places a block facing a direction, which is handy for testing builds.
- **Creative tab.** Put items in the Infinite tab with `"Categories": ["Infinite.Power"]`, or
  `Transmission`, `Machines`, `Logistics`, `Materials` or `Tools`.
- **Helpers for machines.**
  - `WorldTicks.register(world -> ...)` runs code once per world tick.
  - `BlockTracker` keeps the positions of every loaded block with a component.
  - `BlockConfigSync` refreshes a placed block's settings from its type when the block loads.
  - The server registers systems by class, so subclass both helpers for each use, for example
    `new BlockTracker(type) {}`.

## Things to know

- **Dormant blocks.** The game keeps block entities dormant in parts of the world that no player
  is near. Systems see such blocks unload when the player leaves and load again when the player
  returns. Keep a machine's state in its component and carry on from it when the block loads.
- **Settings and state.** Read settings (speeds, capacities, rates) from the block's type, and keep
  only state (stored energy, progress) in the placed block. Then balance changes reach blocks
  that are already built.
