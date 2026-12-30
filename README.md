# Infinite

Open-source Hytale mods that work together, and with yours.

The Infinite mods share one small API. Rotation from one mod drives machines from another, any
battery charges from any generator, and another mod joins in by adding a few lines of JSON to its
blocks. The mods are made for the Infinite modpack, but each one works on its own in any world or
pack.

## The mods

| Mod | Id | What it is |
| --- | --- | --- |
| **Infinite API** | `Infinite:API` | The shared standard: rotation networks, energy, items, machine recipes, the Probe, the Infinite creative tab. Every other mod needs it. |
| **Kinetic** | `Infinite:Kinetic` | Mechanical power: shafts and cogwheels carrying rotation from motors, wheels and engines to the machines that use it. |
| **Circuitry** | `Infinite:Circuitry` | Electric industry with generators, batteries, cables, item and fluid transport, processing machines and large multiblock builds. |
| **Signals** | `Infinite:Signals` | Switches, wiring, gates, timers and lamps for controlling machines and seeing when a line is live. |
| **Rootstock** | `Infinite:Rootstock` | Grow resources, turn essence into materials, automate harvests and upgrade living equipment. |
| **[Glyph](mods/glyph/README.md)** | `Infinite:Glyph` | Program Lua Terminals and Rovers, link machines by radio or cable, and build Display walls. |

[Infinite 0.9.0](https://github.com/404Developer/infinite-mods/releases/tag/v0.9.0) includes
all six jars for Hytale 0.8.x. The official launcher pack is **Hytale: Infinite 0.0.10**.
For a smaller installation, use Infinite API 0.9.0 with any combination of the other mods.

For illustrated instructions, open the [Infinite Field Guide](https://github.com/404Developer/infinite-docs).
Search for an item to find its controls, ingredients, uses and assembly plan.

## In development

**Save warning for Stowage preview .4** — Breaking a fitted store after a stack-limit
change or removal of an item provider can destroy stock or flood the world with drops.
Use disposable worlds only. If definitions changed, stop the server, preserve a complete
backup and restore the matching definitions before handling storage. See the
[safety and parity review](docs/stowage/parity.md).

Development jars require Infinite API **0.10.0**. Keep the six published 0.9.0 jars together.
The two older .4 preview sets contain different builds labelled 0.9.0. Never mix them.

[Stowage](mods/stowage/README.md) adds paired chests, barrels, Travel Trunks, divided drawers,
cisterns and six tiers of packs. Wear your pack on the road, put it down for a pipe to fill
and use a Return Tag at home to preview what goes into storage and what stays with you.
Convert a small furniture chest in place, save personal settings on a Store Card and
use the Finishing Bench to colour or frame a whole drawer wall. Compact metal, fit a magnet,
reserve individual slots or open an inner pack without unpacking the outer one.
Set up a bedroll, listen to rain on canvas or use a [portable anvil](mods/stowage/SERVICES.md)
to repair a tool before the next trip. A progression mod can offer an
[experience tank](docs/standard.md#optional-liquid-experience) and a food mod can register
[plain food and medicine](docs/standard.md#optional-food-and-medicine).
The [Linking Tool](mods/stowage/NETWORKS.md) can mark up to 256 drawers.
If your server stops mid-transfer, follow the [shared storage recovery steps](mods/stowage/NETWORKS.md#interrupted-shared-saves).
See the [development build and trials](docs/stowage/development.md) for controls and limits.
Stowage is unreleased and the published pack still contains the six jars above.
For the [Stowage playtest](mods/stowage/README.md), run `./gradlew stowagePlaytest`.
In **Hytale: Infinite**, open **Library → Browse modpacks → From a .infpack file…** and choose the file under
`build/stowage-test`. Play the new instance in a fresh Hytale 0.8.3 world.
The combined [feature/stowage-lattice preview](https://github.com/404Developer/infinite-mods/tree/feature/stowage-lattice) installs as a separate instance.
For server testing, use the [matching ZIP and workshop checklist](mods/stowage/PLAYTEST.txt).
Try the [family workshop](mods/stowage/PARTNERS.md) or the [independent provider and migration trials](mods/stowage/INTEROP.md).

## Program a Glyph Terminal

1. At **Workbench → Tinkering**, combine two Copper Bars and a Cyan Crystal for two Logic Cores.
2. Use one Logic Core, three Iron Bars and one Cyan Crystal to craft a Terminal.
3. Place the Terminal, press **F** and type `lua print("Hello!")`. Press **Enter** to run it.
4. Type `edit startup.lua` to save a program that runs on boot. The operator can set
   **Auto-start** in **Tools**. The computer runs while its area is loaded.

The [Glyph guide](mods/glyph/README.md) covers programs, file transfers, Rover tools,
Displays, radios and Signals. Before sharing a server, review the guide's web and Runic
settings. Public web addresses are allowed by default. Set `-Dinfinite.glyph.httpEnabled=false`
to turn off web access. Local radio and cable networks still work.

## Start a Rootstock farm

The launcher pack includes **117 crops**. You can grow Stone for a building project,
raise Diamond crops or collect souls to grow creature drops. Seven more crops require
Lattice. The [Rootstock guide](https://github.com/404Developer/infinite-docs/blob/main/Rootstock.md)
covers all 124, and the [calculator](https://github.com/404Developer/infinite-docs#rootstock)
marks recipes that need another mod. The pack includes Glyph. Lattice remains optional.

1. At **Workbench → Tinkering**, combine 1 Wheat Seed Bag, 4 Plant Fiber and 1 Stick for
   the **Rootstock Field Guide**. Hold it and click to read the lessons or search for a recipe.
2. Mine Inferium Ore in new terrain. Combine 8 Inferium Essence with a wheat seed at the
   same Workbench to make **Inferium Seeds**. Plant them on tilled soil near water.
3. Build a **Grafting Bench** with 20 Stone, 18 Gold Ingots and 9 Wool Scraps under
   **Tinkering**. Press **F** to open it. The bench runs without power. Use **Seeds** for
   planting, **Produce** to turn a harvest into materials and **Gear** to upgrade equipment.
4. Alternate rows of different crops and keep the surrounding beds wet for faster growth.
   Right-click ripe crops with a Scythe to harvest them and let them regrow.

For automation, use a Kinetic hand or Signals Utility Dispenser with a filled Watering
Can. Power a Harvester with a Circuitry cable or put Coal in **Fuel**. Collect its output
from below.

## Updating from 0.8.0

Close Hytale or stop the server and back up your worlds. Update the launcher pack to
**0.0.10**. For a manual update, [replace the Infinite jars together](#play) and add
**Infinite-Glyph**. Enable Glyph in existing worlds where you want to use it.

## Updating from 0.7.0

Close the game and back up your worlds. Update the launcher pack to **0.0.10**, or
[replace your installed Infinite jars together](#play) and add **Infinite-Rootstock**.
In an existing world, explore newly generated terrain for the new ores. Look for both
Inferium and Prosperity at Y 64–88, and for Soulstone in Basalt or Volcanic Rock at Y 0–128.

## Updating from 0.6.0

Close the game and back up your worlds. Update the official pack, or replace all installed
Infinite jars together using the [manual installation steps](#play). Some Signals parts follow new
rules. Check any circuits that use them after updating.

- **Signal Wire now powers only what it points at, so some older builds will stop working.** A
  line powers the block it is on and whatever its ends point into. A lamp, piston, door or
  machine beside the middle of a line used to switch on and now stays off. To fix one, do any
  of these:
  - Lead a branch of wire into the machine, or end the line at it.
  - Run the line over a solid block that touches the machine.
  - Use Insulated Wire for that line. It still powers the machines beside it.
- **Weighted plates now count a dropped stack once.** A stack of 20 used to give the light plate
  15 and now gives 1. If a plate in your build weighs stacks, press **F** until it says
  **Every item**. If it also filters by an item, set that item again afterwards.
- **Signal Torches under a block** drop as items. Under a solid block they flickered without
  stopping. Stand each one on a floor or hang it on a wall.
- **Levers and buttons at the foot of a wall** now also power the wiring on the floor to
  their left and right.
- **Weighted plates, Tripwire Hooks, Trapped Storage Readers and Vibration Sensors** now
  power the solid block underneath, along with any wire touching that block.
- **Observers** now pulse for every change of strength in the wire they watch, and when
  liquid appears, leaves or changes level.
- **Daylight Sensors** now follow shade and weather. A single block overhead used to switch one
  off and now lowers it by one level. Close the sensor in on every side to keep it dark.
- **Vibration Sensors** now also hear damage, deaths and players using switches, doors and
  chests. A comparator behind one reads what it heard instead of how near it was. Move any
  repeater, logic plate or Observer aimed at a sensor, or it will hear only deaths.
- **Note Blocks** now have 19 voices, so most songs will sound different. Only Note Blocks on
  wood, crystal, plain dirt and blocks without a voice of their own keep the old sound.
- **Tripwires** now also send a pulse when a block is placed in the line or pushed into it.
- **Signal Comparators** now count diodes, logic plates, latches and Observers aimed into their
  sides, which 0.6.0 ignored. They no longer count a weighted plate, Target Pad, Tripwire Hook,
  Trapped Storage Reader, Vibration Sensor, Analog Lever or Wireless Link right beside them. Run
  a piece of wire from one of these into the side instead.
- **Hoppers pointing sideways** now also empty a container or machine above them. A hopper
  below a sideways hopper drains it. Move any hopper that should only draw from behind.
- **Pistons** now break crops, plants, torches and most Signals wiring in their path. A
  button, lever, torch or plant on a block that moves drops as an item, where it used to hold
  the block in place. Players, creatures, loose items, water and lava no longer stop a piston.
- **Doors** in the way of a piston now break and drop. Trapdoors and fence gates move with the
  load. All of them used to stop a piston, so put another block where a build relies on that.
- **Idle pistons, Observers, Note Blocks and Target Pads** now move when a piston pushes or
  pulls them, where they used to block it. An Observer pulses when it has been moved. Bells
  break and drop.
- **Utility Dispensers** set to **Use supplied item** now shoot arrows, throw bombs, pour
  buckets and light fires, where they used to drop those items. Wrench a dispenser to **Drop**
  before you update if you want it to keep dropping them.
- **Sticky pistons** now pull their block back on every second short pulse. In 0.6.0, short
  pulses never pulled it back.
- **Hytale's own doors, trapdoors and fence gates** now open and close with a signal. A
  powered Goblin Boom Barrel explodes, so move barrels away from wiring before you update.

## Updating from 0.5.0

Stop any Mining Lasers, note your quarry depths, close the game and back up your worlds.
Update the official pack, or replace all installed Infinite jars together using the
[manual installation steps](#play).

Eight Circuitry builds have new layouts. Leave the controllers in place and check their
outlines with **F** before restoring power. Check the Foundry, Steam Turbine, Block Breaker,
Large Battery, Solar Panel, Mining Laser, Drone Station and Quantum Research station.

For each Mining Laser, move its rear frame or core to the front. Move the entire quarry
border so the first Area Marker is two blocks ahead of the controller at lens height.
The owner should choose **Unlock** (resets depth to 3), then **Lock border**, restore
**Depth** and check the whole area before choosing **Start mining**. Active jobs started
in this version can resume after a restart.

## Using the machines

- **Rail service** (Kinetic). Hold a Compact Bogie, aim at a free Freight Rail and press
  **Crouch + F** to park it. Standard and Wide Freight Rails take matching Short or Long
  Bogies. Fit Train Controls to the parked car. Aim and press **F** on green to start,
  gold to brake or red to reverse. Try a short drive before scheduling a route.
- **Moving tools** (Kinetic). Bond a drill and a Mobile Chest to one drive. Leave room for
  the entire load to travel. Empty the chest if the drill runs out of space.
- **Advanced industry** (Circuitry). Follow the assembly outlines for the Crystal Reactor
  and Field Accelerator. The Probe identifies missing parts. Start with a short loop before
  using the accelerator's products at the Quantum Research station.
- **Fission Reactor** (Circuitry). Build a sealed box measuring 3 to 66 blocks along
  each axis. Repeat the first interior layer up to the roof. Fit Reactor Windows to
  watch the rods through the casing. The reactor unfolds automatically when the build
  is complete. Connect power cables to outlets. Keep **Safe trip** on while testing
  cooling and fuel delivery.
- **Steam Turbine** (Circuitry). Face the front, put a frame to the left of the controller
  and add two frames across the top. Line up to 41 controllers front to back, all facing
  the same way. Pipe steam in, collect the water and draw power at any rotor.
- **Wire supports** (Signals). Keep a solid backing behind mounted wires. Removing a
  support releases the affected pieces. Long circuits resume when both sides are loaded.
- **Assembly Glue** (Kinetic). Right-click opposite corners of a build to join blocks that
  touch face to face. Include only the parts you want to move. Click the first corner again to
  cancel, or crouch and right-click the finished build to release it.
- **Elevator** (Kinetic). Set the Elevator Controls below a powered Elevator Pulley. Make a
  floor up to 3 × 3 with Elevator Platforms or glue solid blocks around the controls.
  Leave two blocks of headroom and centre an Elevator Anchor over the controls for a roof.
  Place contacts just outside the car at foot height, in line with its centre. Crouch and
  press **F** to choose a floor. Stand up, press **F** and walk around while the car moves.
- **Chain Conveyor** and **Freight Rail** (Kinetic). Link level wheels with a Chain Spool, power
  a wheel from above and fit stations directly below the wheels. Wrench a station to receive.
  For rail freight, place storage beside each stop and set one to load and one to unload.
  Put a Cargo Wagon on the loading stop. A signal holds the wagon at a stop.
  To give the wagon a custom body, park on straight track and glue 2 to 2,048 plain blocks
  together above it. Right-click its rail with Assembly Glue to fit the body. Crouch and right-click
  the parked wagon's rail to put those blocks back in the world.
- **Factory Gauge** and **Sale Table** (Kinetic). Mount a gauge on the chest you want to keep
  stocked. Set the target, stock network and delivery address. Unpack deliveries back into
  the same chest. For a shop, place stock behind the table and choose the goods and payment
  from your hotbar. Open the counter when the price is ready.
- **Work Carriage** (Kinetic). Put the wheels against a Gantry Shaft. Attach mobile tools
  and storage to the red pads. To extend the load, glue a row of blocks to the Mobile Chest
  while the carriage is stopped. Drive the shaft to move and apply a signal to brake.
  Fit portable interfaces at the end of a run to move items and fluids.
- **Blueprint Printer** and **Symmetry Mirror** (Kinetic). Mark two opposite corners with
  a Blueprint. Load the plan and its materials, check the preview, then print a single
  build or a reflected pair. Equip Engineer Goggles to read speed and load on nearby drives.
- **Atomic Forge** (Circuitry). Surround the controller with eight Machine Frames or cores
  in one flat ring. Choose a recipe with **F**. Supply the full batch energy with a Mining
  Laser to forge dry, or add water for induction with cable power, lasers or both.
- **Harvest Module** (Circuitry). Fit a frame on either side of the Block Breaker. Mount
  the module on the outside of a frame, the controller's back or an extender. In Crops
  mode, press **F** on the module.
  Search for a crop and click its card to harvest only that crop. Choose **All crops** to
  harvest any ripe crop. Young plants stay in the ground.
- **Research Station** and **Augmentation Station** (Circuitry). Follow the outlines to place
  three and ten frames respectively. Power both stations. Research a chip using the three
  ingredients shown, then stay near the second station while it fits the chip. You can
  fit one of each of the six removable chips. Browse the other pages for 31 permanent
  implants. Press **U** or use `/augment menu` to control installed abilities.
- **Signal Wire** (Signals). Right-click a floor, wall or ceiling to lay it. Click the strip
  or the next surface to turn a corner or fit another face in the same space. Opposite faces
  carry separate signals until a third face joins them. Crouch and use the wrench to peel off
  one strip. Wrench a logic plate to turn its output without changing the settings.
- **Utility Dispenser** (Signals). Press **F** to load it. Wrench it to choose transfer,
  dropping, planting or filling and emptying canisters. Each pulse handles one item.
  - **Use supplied item** picks the action from the item. It shoots arrows and darts, throws
    bombs and flasks, plants seeds and fertilises soil. It pours a bucket or canister of water
    or lava, and takes the liquid back into an empty one.
  - It also puts a cart on a rail, a boat on water and armour on a player who has that place
    free. Most items with no use there drop. Canisters, fertiliser and lighters stay inside.
  - Every shot leaves at the same angle. Arrows vanish where they land, and a solid block
    right in front holds the shot back.
  - An Igniter or Ember Charge (Circuitry) lights a fire, a Goblin Boom Barrel, a brazier or
    a lamp. Fission and Nova Charges need a signal instead.
  - Water runs toward the nearest drop within four blocks, even one behind or under the
    dispenser. If it won't spread, put floor there.
- **Hopper** (Signals). It draws from a container or loose items above it, and from straight
  behind. Pointed up, it draws only from below. Every 0.4 seconds it feeds one item through
  its spout, into any side of another hopper or a dropper. It can empty a dropper, a Utility
  Dispenser or a locked hopper above it. A signal locks it. A locked hopper passes nothing
  on, but another hopper can still fill it.
- **Doors, trapdoors and fence gates** (Signals). Hytale's own open while they have a signal
  and close when it ends. You can still use them by hand, and they stay as you leave them
  until the power next changes. A large door takes a signal at any space it fills while
  closed. A door won't close on something built in its doorway.
- **Goblin Boom Barrel** (Signals). A signal lights the fuse, and the barrel explodes a fifth
  of a second later. Stand well back. Traps and exploding mushrooms ignore signals.
- **Mechanical Piston**, **Rope Pulley** and **Gantry Carriage** (Kinetic). Drive the side of a
  piston, with one Extension Pole behind it per block of travel. Reverse the drive to retract it.
  The sticky version brings a platform back. Hang a chassis below a pulley or put a carriage
  on a row of Gantry Shafts. Keep the load and destination clear of players and machinery.
- **Mechanical Bearing** and **Clockwork Bearing** (Kinetic). Drive from below, fit a Radial
  Chassis and build out from it. Press **F** on the bearing to attach the arm. Wrench it to
  change the turn mode. The clock reads world time. Use a Turntable to spin an item.
  For a swinging door, glue a panel above a powered Mechanical Bearing. Wrench the bearing
  to **Signal door** and press **F** to attach the panel. Apply a signal to swing it open
  by 90 degrees. Switch the signal off to close it.
- **Mechanical Arm**, **Weighted Ejector** and **Item Hatch** (Kinetic). Place two depots on
  either side of an arm and drive it from below. Mark a port with a Routing Wand. Press **F**
  on the arm to add a pickup or crouch and press **F** to add a destination. Use the Item or
  Attribute Filter for sorting. An ejector launches a stack to a depot three spaces ahead
  by default. A hatch deposits held items in the container behind it.
- **Packager** and **Delivery Port** (Kinetic). Face a Packager away from a supply chest and
  into a Delivery Port. Within 64 blocks, aim a Postbox into a Repackager with a chest beyond
  it. Match the Packager and Postbox with an Address Tag. Press **F** empty-handed on the
  Packager to ship. Put a Stock Link above the Packager for a live ledger. Give a Stock
  Requester an address and sample, then pulse it to place an order.
- **Processing screens** (Kinetic). Blow a fan through a Mist Screen to wash, an Ember Screen
  to cook, a Kiln Screen to smelt or a Veil Brazier to haunt. The kiln consumes unsuitable
  items. Try milling four corn, washing the meal, mixing the crust with spices and three
  apples, then smoking the unbaked pie. A Fan Nozzle gathers or disperses loose items.
- **Machine cores** (Circuitry). A graded core fits a Machine Frame position. The Probe
  and machine menu show average quality. Each whole grade above one adds a processor slot. Fit Processing
  and Yield Modules for larger batches and extra output. Use an Inventory Module to
  pipe items to one slot or a Control Module to send a signal from its fill level.
- **Module Splicer** (Circuitry). Combine compatible fittings into a Heart of the Machine.
  A Machine Extender adds up to four sockets. A Power Bank Extender also increases energy
  storage and transfer. Only its energy benefits carry over into a Heart.
- **Deep Drill** and **Mining Laser** (Circuitry). Use a Prospector to find a seam or craft
  a resource node. Place the drill at the bottom front centre of a three-block cube. Add
  26 frames, a deposit one to three blocks below and continuous power. Fit one frame
  in front of the laser. In Adventure, crossing the bright mining beam costs health.
  Stop the laser before walking through the line. Use a rectangle of Area Markers to
  enclose a plot. On a Block Breaker, Block Placer or Fertilizer, a Range Module raises
  the maximum border length from 64 to 128 blocks per side.
- **Charge Station** (Circuitry). Power the pad and press **F** to charge a tool or battery,
  or stand on it with gear. A Utility Pack worn on the chest or a Power Bank on the hotbar
  charges tools on the move. Right-click the Electric Drill or Forestry Tool to change modes.
  Hold left-click to run the motor. It draws power even in air. Release to stop.
- **Transmission Pole** and **Drone Station** (Circuitry). Fit two frames beside a pole or
  eleven around a station. Right-click the two ends of a run with the Link Tool. Connect
  poles to each other or to a terminal. For freight, left-click the receiving station with
  the Link Tool, then left-click the sender. Match the addresses, power the sender and
  fill **Send**. Empty the receiver's **Take** slots before shipping up to 15 stacks.
  A Fluid Module at each end lets the drone carry up to 128,000 mB of liquid too.
- **Piston** and **Sticky Piston** (Signals). Power the rear or side to move up to 12 blocks.
  Bonding Blocks slide past Resin Blocks. A sticky piston pulls the nearest block back when
  the signal ends.
  - A short pulse from an Observer or Signal Pulse Gate leaves the block that a sticky piston
    has just pushed. The next short pulse pulls it back, so each pulse switches the block
    between out and back. A signal of three steps or more brings it back every time.
  - Crops, plants, cactus, torches and lanterns in the path break and drop their items. So do
    wire, Signal Torches, logic plates, levers, buttons and Signal Pressure Plates. Point a
    piston at a pumpkin or cactus to harvest it.
  - Plants, torches and Signals parts fitted to a block that moves come off as items.
  - Players and creatures are pushed along, and a piston facing up lifts whoever stands on
    its load. Nobody can hold a piston up.
  - A piston pushes blocks, or its own head, into water, lava or any other liquid, and the liquid
    in that space is gone. A block that stood in water leaves none behind. The space stays dry
    until liquid beside it flows back in.
  - Idle pistons, Observers, Note Blocks and Target Pads move and keep their settings.
  - Extended pistons, hoppers, droppers, dispensers and item tubes block a piston. So do
    weighted plates, Tripwire Hooks, wire posts, traps, furniture with several parts,
    and Daylight, Vibration and Trapped Storage sensors. A piston that can't finish its stroke
    breaks nothing.
  - Doors in the path break and drop, including the Automatic Door. Trapdoors and fence gates
    move with the load, open or shut, and so do the Sliding Trapdoor, Sliding Gate and Automatic
    Gate. They shut if they land without power. An open fence gate in the way of a block swings
    to its free side.
  - A sticky piston leaves crops, torches, wiring and doors where they stand.
  - An Observer pulses when a piston has moved it, so flying machines work. Join a piston and
    an Observer with Bonding Blocks, and a sticky piston and an Observer with Resin Blocks.
    The machine moves about one block every half second and stops at a block it can't push.
- **Wire Post**, **Wire Relay** and **Tripwire Hook** (Signals). Right-click the start and
  end with a Wire Spool, up to 32 blocks apart. Repeat to disconnect. Press **F** on a relay
  to set delay. Try weighted plates for counting visitors, a Vibration Sensor for movement
  and a Trapped Storage Reader for concurrent viewers or inventory changes. These sensors
  and the hook also power the solid block underneath, so wire touching it gets the signal.
  - Join two Tripwire Hooks in a straight, level line with up to 40 blocks between them. A
    block placed in the line or pushed into it sends a half-second pulse from both hooks. The
    line works again once it is clear. Cutting it with a spool, wrench or Hytale's
    shears sends nothing. Swing the shears at the line, or press **F** on either hook while
    holding them.
- **Workshop fittings** (Kinetic and Circuitry). Use a signal to open a Service Shutter or
  Floor Hatch or light a Strip Light. Wrench it without power to set or release a manual latch.
  The Mechanical Crafter and Assembler each support 16 shapes in six finishes.
- **Mechanical Pump** and **Mechanical Fluid Pipe** (Kinetic). Place a pipe on each
  side of the pump in a straight line between two tanks. Mesh a small Cogwheel with the
  pump's brass ring and drive the cog with a motor. The pump's sockets carry liquid.
  Follow the arrows or use the Probe to check the outlet. Reverse the motor or use the
  Infinite Wrench on the pump to reverse flow. At 64 RPM it moves up to 640 mB per second.
  The pump reaches up to 16 blocks each way. Wrench a pipe joint to disconnect or reconnect it.
- **Fluid Valve** (Kinetic). Fit the valve between two pipes and drive its steel shaft.
  At +16 RPM it opens in one second. Reverse to close it. Stopping the shaft holds the
  pointer in place. Flow changes when the pointer reaches the far end. Use the wrench
  to turn the pipe openings a quarter turn around the shaft.
- **Mechanical Fluid Tank** and **Creative Fluid Tank** (Kinetic). Pump water from a red
  creative tank into two stacked blue ones. Each blue tank adds 8,000 mB. Build square
  layers up to 3 by 3 and stack them up to 32 high. The Probe shows the combined volume.
  Wrench a blue tank to cover or uncover the windows. Wrench the red one to cycle from
  endless water to endless lava, then a drain for any liquid and back to water.
- **Bio Generator** and **Lava Generator** (Circuitry). Place a Machine Frame on top of
  the controller. Open the finished tower with **F**. Put wheat into the Bio Generator
  or pipe lava into the Lava Generator for six seconds per 100 mB. Each tower makes
  2,560 E per second before upgrades. Connect a battery beside either block.
  A full reserve or a signal at the base pauses fuel use.
- **Signal Latch** (Signals). Place it on the floor with a lamp at either end. Look
  along the gold arrow. Power the right side to light the front lamp or the left to
  light the back one. Both sides together mute both lamps. Release both on the same
  step to restore the last choice.
- **Signal Toggle Gate** (Signals). A new pulse from the back switches the lamp in
  front on or off. Holding the input high counts once.
- **Signal Data Latch** and **Signal Data Register** (Signals). With a lever behind
  the plate and a lamp in front, turn on either side. The latch follows the rear lever
  until both sides turn off. The register only samples when a side first turns on.
  Release both sides before taking another sample.

- **Signal Source** and **Signal Display** (Signals). Build a straight line with a source,
  three pieces of wire and a display. The first wire has strength 15, so the display reads
  13. Remove the source to see 0. The source powers all six sides. The display shows the
  strongest signal reaching it and draws no power from machines.
- **Analog Lever** (Kinetic). Put a Signal Display beside it. Press **F** and set the
  strength from 0 to 15. The lever sends that level on all sides.
- **Pulse Repeater**, **Pulse Extender** and **Timer** (Kinetic). Put a lamp at the
  arrow and a lever at the back. Press **F** to set the time. The repeater waits before
  flashing the lamp once. The extender keeps it lit after you switch the lever off.
  The timer flashes regularly until you power the back. Turn the lever off to restart it.
- **Powered Latch** and **Toggle Latch** (Kinetic). Put a button behind each and a lamp at
  its arrow. The first latch remembers the press until either side gets a signal. A side
  input wins if both arrive together. The second switches the lamp on or off with each press.
- **Signal Timer** and **Signal Pulse Extender** (Signals). Choose 0.5, 1, 2 or 4 seconds with
  **F** and mount them on any face. For any other time from 0.1 seconds to an hour, or to invert
  the output, use Kinetic's Timer and Pulse Extender. On the same setting, each pair switches
  together.
  - Signal Latch has two opposite outputs. Kinetic's Powered Latch has one, and its latest input
    wins. Signal Toggle Gate mounts on any face. You can also flip Kinetic's latches with **F**.
- **Threshold Switch** (Kinetic). Place it against a chest and put a lamp against the
  opposite face. The lamp comes on at 75% full and stays on until the chest drains to 25%.
  Press **F** to set the two limits, invert the result or select a measurement. The bars show
  fullness even when the switch is inverted. A missing measurement turns the output off.
- **Machine Reader** (Circuitry). Mount it on a tank, battery or machine. Put a Signal Display
  against the reader's exposed end. A half-full store gives 8, a full one 15. Press **F** to
  cycle available measurements. Amber shows items, blue shows fluid, green shows energy
  and purple shows activity. Activity gives 15 while working and 0 while idle. For either
  sensor, Auto picks the first supported measurement in that order.
- **Logic gates** (Signals). Point the arrow at a lamp. Connect one lever to each side.
  **AND** needs both levers on. **OR** needs at least one. **XOR** needs exactly one.
  A gold ring reverses the rule. **NAND** lights unless both are on, **NOR** needs both
  off and **XNOR** lights when the levers match. Use the Probe to check both inputs.
- **Three-Input Gates** (Signals). Add a third lever at the back. **AND** needs all three
  on and **OR** needs any one. **NAND** and **NOR** reverse those results.
- **Signal Diode**, **Signal NOT Gate** and **Signal Pulse Gate** (Signals). Put the lever at
  the back and a lamp at the arrow. The diode restores strength 15 in one direction.
  NOT lights the lamp while the lever is off. The pulse gate flashes once for a tenth of
  a second when you turn the lever on.
- **Signal Multiplexer** (Signals). Look along the arrow. Put one lever on each side.
  A third lever at the back selects the right side when off and the left side when on.
  The amber mark shows which input controls the lamp.
- **Signal Torch** (Signals). Put a torch on top of a stone block and a lever on the side
  of that same block. The torch starts lit. Turn the lever on to switch the torch off.
  A torch stands on a floor or hangs on a wall. It can't hang under a block.
- **Signal Repeater** (Signals). Face down the line when placing it. The arrows and side
  strips light up red from back to front, then go dark in the same direction. The front
  bar lights when the output reaches full strength. Press F to cycle through delays of
  0.1, 0.2, 0.3 and 0.4 seconds. Each white mark at the back is one tenth. A powered
  repeater or comparator aimed into the side locks the output until the side turns off.
- **Signal Comparator** (Signals). Place one with the arrow pointing away from a chest.
  Put wire and a lamp in front. The lamp lights when the chest contains anything. The red
  bar shows the level from 0 to 15. The rear can also read a signal, tank, battery or
  machine using the same automatic selection as the sensors. In compare mode (=)
  the rear level passes through if it equals or exceeds both sides. Press F for subtract
  mode (−), which takes the stronger side away from the rear signal. Feed either side
  with wire, or aim a repeater, comparator, diode, logic plate, latch or Observer into it.
  A switch, torch, pressure plate, Target Pad, Tripwire Hook or Wireless Link right beside it
  doesn't count. Neither does a Detector Rail or a Daylight, Vibration or Trapped Storage
  sensor. Put wire or a repeater between them. Use the Probe to read the rear level, the
  stronger side and the output.
- **Daylight Sensor** (Signals). Set a Signal Display beside the sensor. Under open sky at
  noon it reads 15. Put a solid block over it and the reading drops to 14, as light still
  comes in from the sides. Close in every side and it falls to 0. Press **F** for darkness
  mode and it rises to 15. Allow a second after changing the cover.
  - Light loses a level for each block it travels sideways or down past a roof, and more
    through leaves. The middle of a 5 by 5 roof gets 12. Glass doesn't dim it.
  - At noon, rain or snow lowers an open sensor to 12, and a storm to 10. Clouds, fog and
    lamps don't change it. Use the Probe to see the shade and weather.
- **Vibration Sensor** (Signals). It hears movement, building, dropped items, damage, deaths and
  players using switches, doors and chests within eight blocks. The nearer the sound, the
  stronger its signal. Crouch to move quietly. Parts moved by a signal make no sound.
  - Put a comparator behind it to read what it heard: 1 movement, 2 dropped item, 7 damage,
    9 closed or switched off, 10 opened or switched on, 12 block broken, 13 block placed and
    15 death. Closing a chest makes no sound.
  - Aim a second comparator at the sensor to tune it. It then hears only the sound with that
    number. With no signal it hears everything. Repeaters, logic plates and Observers always
    send 15, so they tune it to deaths. Wire beside the sensor doesn't tune it.
  - Press **F** to choose what it listens for, which works alongside tuning. Use the Probe to
    see what it heard.
- **Observer** (Signals). Place the round lens against a block to watch it. Put a lamp
  against the square output on the opposite end. Breaking or replacing the watched block
  sends one short pulse. So does any change of strength in a watched wire, or liquid
  appearing, leaving or changing level. The Probe shows the direction of both ends.
  - Don't time a circuit with flowing liquid. Water moves about every half second and lava about
    every two, but the exact moment differs from place to place. Use a repeater or timer instead.
- **Signal Pressure Plate** (Signals). Place one beside a lamp. Step on it to light the lamp.
  The solid block under the plate also powers nearby wire. A stone block beside the
  plate leaves a lamp on its far side dark. The plate checks once a second for players
  and creatures. Loose items leave it up.
- **Wooden Signal Button** and **Wooden Signal Pressure Plate** (Signals). The button stays
  down for one and a half seconds. An arrow can press it, and one stuck in it keeps it down.
  Dropped items, arrows, boats and carts press the plate, as well as players and creatures.
- **Light** and **Heavy Weighted Pressure Plate** (Signals). The light plate adds one level for
  each player, creature or dropped stack on it. The heavy plate adds one level per ten, rounded
  up. Both stop at 15. Press **F** to choose what counts. **Every item**, the last choice, counts
  each item in a stack. Press **F** holding an item to count only that item.
- **Powered**, **Detector** and **Activator Rails** (Signals). These join Hytale's own Rail and
  work with its Rail Cart. They can slope but not curve. Kinetic's Powered Rail and Detector Rail
  are different parts, for Kinetic's own track.
  - A Powered Rail speeds a cart up while it has power, to 8 blocks a second at most, and brakes
    it while it doesn't. To launch a parked cart, put a solid block at one end of the rail and
    switch the rail on. The cart leaves away from the block.
  - An empty cart then rolls on by itself. It slows down on plain rails, follows slopes and
    bends, pushes other carts and stops on the last rail of the line. On level track, one
    Powered Rail carries a parked cart about seven blocks past it, and two about ten.
  - A Detector Rail sends 15 to every side and through the block below while a cart touches it.
    It notices a cart at once, then stays on for at least a second.
  - An Activator Rail with power puts the rider out beside the track, and the cart rolls on.
  - Powered and Activator Rails each pass power to eight more of their own kind along the line.
- **Note Block** (Signals). Press **F** to tune it over two octaves and keep the space above it
  clear. The block underneath picks one of 19 voices. Try wood for a bass, stone for a drum,
  wool for a guitar, clay for a flute, gold for a bell or copper for a trumpet.
- **Signal Button** and **Signal Lamp** (Signals). Put a button on a solid stone block.
  Place the first wire behind the stone and run the line to a lamp. Press Use. The button sends
  strength 15 for one second. It pops back up with a second click. Pressing it again while
  it is down leaves the pulse unchanged. The lamp lights up immediately from any side and
  goes dark a fifth of a second after the last signal ends. For a steady light, use a lever.
- **Toggle Lamp** (Signals). Each new pulse switches it on or off, and it stays that way without
  power. Holding the signal on counts once. A red band around the lid shows when it has power.
  It takes a signal from any side but passes none on, so use a Signal Toggle Gate to send the
  result to other parts. A comparator reads 15 from a lit lamp and 0 from a dark one. Pistons
  and moving builds carry the lamp, and it keeps its light.
- **Signal Lever** and **Signal Wire** (Signals). Look for the red wire reel in your hotbar.
  Each placement lays one flat piece of wire. Run the line from a lever until it
  points into a machine, then use the lever to switch it on and off. A brighter red pulse
  travels away from the source and splits at branches. Power both ends to see the pulses
  meet. Only the brightness changes. A lever gives the first wire strength 15 and each extra
  piece loses one. Use the Probe to read the exact strength.
  Wire runs along floors, walls and ceilings and wraps around outside corners.
  - To climb a staircase, lay one wire on top of each step. The wire runs up the side
    automatically. Leave the space above the lower wire clear. Full stone steps carry a
    signal both ways. Stair-shaped blocks and upside-down half blocks carry it uphill only.
  - A button or lever powers the solid block it sits on. Wire touching any face of that
    block receives 15. A wire pointing into a solid block can light a lamp on the other
    side. A second wire on the far side stays off.
  - A switch at the foot of a wall powers wire, repeaters, gates and junctions on the floor
    to its left, right and front. A switch on the floor also powers wire on a wall beside it.
  - A line powers the block it is on and whatever its ends point into. A lamp or machine beside
    the middle stays off. Lead a branch into it, or run the line over a solid block that
    touches it. Insulated Wire also powers the machines beside it.
  - Wire turns toward other wiring and parts that give or carry a signal, such as switches,
    sensors, repeaters, logic plates and machines with a signal output. It doesn't turn toward
    lamps or other machines. With one connection it runs straight on.
  - A wire with no connections is a cross, which powers all four sides. Press **F** without wire
    in hand to make it a dot, which powers only its block. Press **F** again for a cross.
    Connecting a dot turns it back into a line. Blueprints keep crosses and dots.
  - A live line pointing into a clutch opens it. A gearshift reverses. Switch off to restore
    straight drive.
  - Switching on starts a Sequenced Gearshift or advances a Wait. Switch off and on for the
    next pulse. Holding the lever on counts once.
  - End the line at the main block of a Powered Furnace, Pulverizer, Grinder, Assembler,
    Foundry or Centrifuge.
    Switching on pauses work. Switching off resumes the same batch. Supply energy as usual.

- **Large Water Wheel** (Kinetic). Upgrade a Water Wheel with eight planks. Leave a clear
  5 by 5 area across the axle. Run falling water down the outer paddles two blocks to one
  side of the centre. The Probe should read 4 RPM and 512 SU. Moving the stream to the
  other edge reverses the drive. Equal streams on both edges cancel.
- **Valve Handle** (Kinetic). Fit it to a free shaft. Press **F** for a 45° turn.
  Right-click with the wrench to set the direction and angle from 1° to 180°.
  Crouch and press **F** to reverse a single turn. The handle supplies up to 256 SU.
- **Chain Drive** and **Adjustable Chain Drive** (Kinetic). Put the adjustable drive on a
  motor at 16 RPM. Place a regular drive beside it with its shaft parallel to the motor.
  Both shafts turn at 16 RPM. Set an Analog Lever against the adjustable drive to 15.
  The regular drive turns at 32 RPM. Drive the regular shaft instead to get 8 RPM
  at the adjustable shaft. Keep the drives in a straight row.
- **Flywheel** (Kinetic). Leave a clear three by three area around the centre of the wheel.
  Drive either end of the axle and connect a shaft to the other. The rim follows
  the shaft and stops when the drive stops.
- **Encased Shaft**, **Encased Cogwheel** and **Encased Large Cogwheel** (Kinetic).
  The shaft connects at both ends. Gear ends start capped. Right-click an end with the
  wrench before connecting a shaft. The teeth still mesh when the ends are closed.
- **Shaft**, **Cogwheel**, **Large Cogwheel**, **Gearbox**, **Speed Gauge**, **Stress Gauge**,
  **Creative Motor**, **Hand Crank**, **Water Wheel** and **Dynamo** (Kinetic). Cogwheels side by
  side mesh and turn the other way; a large cogwheel turns the cogwheels at its corners twice as
  fast, and a gearbox takes rotation round corners. A network shows its speed on every part and
  stops when it is jammed (two sources disagree), overstressed (machines need more than its
  sources give) or too fast (a gear would pass 256 RPM). Gauges read a shaft's speed or its
  network's load. The creative motor opens a screen to set its speed; a hand crank turns while you
  hold Use on it; a water wheel, three blocks across, turns with the water flowing past it. A dynamo driven by a shaft
  turns rotation into energy and hands it to the blocks it touches. Placing a gear on a gear puts
  it where they mesh, and motors, cranks and dynamos turn to face what they connect to. Turning
  machines sound like it: gears whirr, the motor hums, the dynamo whines and sparks, water splashes
  at the wheel and the crank's ratchet clicks, all higher the faster they go, and quiet as soon as
  they stop.
- **Clutch** and **Gearshift** (Kinetic). Put either in a line of shafts and press Use to flip
  its switch. The clutch separates the two ends so the motor can keep turning while the machine
  stops. The gearshift reverses the output at the same speed. Press Use again to restore straight
  drive. Teal shows straight drive and red shows the other setting. Both work in either direction.
- **Sequenced Gearshift** (Kinetic). Connect a turning shaft to one end. Press Use, then click
  an action to cycle through Turn, Move, Delay, Wait and End. Add up to five steps. Set a turn in
  degrees, a move in blocks of travel or a delay in seconds. Choose normal or double speed in
  either direction. Run starts the program. Continue advances a Wait. Stop unlocks the controls
  for editing. The gearshift remembers your settings when you close the screen.
- **Rotation Speed Controller** (Kinetic). Leave a shaft between the motor and the controller
  to give the teeth room. Place a large cogwheel on top, across the controller's shaft. Drive
  the shaft or the cog and use the controller to set the other side from -256 to 256 RPM.
  Stop disconnects the cog. The two ends of the horizontal shaft stay connected.
- **Smart Chute** (Kinetic). Stack a chest, the chute and another chest from bottom to
  top. Press **F** on the chute and click an inventory item to choose a sample. Set a
  batch size from 1 to 64. **Exactly** waits for that many items. **Up to** also sends
  a smaller batch. A signal pauses the chute.
- **Creative Supply Crate** (Kinetic). Replace the upper chest with a crate and press
  **F** to choose the item it supplies. A chute or item pipe can keep drawing fresh
  items. Click the sample to switch it off. Everyone present must be in Creative mode.
- **Millstone** and **Chute** (Kinetic). A millstone, turned by a shaft underneath or a cogwheel at
  its side, grinds wheat into flour, stone into gravel and sand, rock salt into salt and flowers
  into petals, faster the faster it turns. A chute drops items from the block above it into the
  block below: chests, furnaces, machines or more chutes. It takes only what the block at the
  bottom has a use for, so one chest of odds and ends can feed a machine.
  Wrench a side of an ordinary chute to feed a chute one space over and one down.
  Wrench the same side again to return to a straight drop.
- **Press**, **Depot** and **Plates** (Kinetic). A press flattens metal bars into plates, on a depot
  below it or on the ground, a bar at each stroke of its ram. Put bars on the depot by hand, or have
  chutes fill it and empty it. Plates save metal on chutes, dynamos and large cogwheels.
- **Belt** (Kinetic). Use a belt on one shaft and then on another to join them, up to twenty blocks
  apart, level, straight up, or up a slope that climbs one block for every block along. The two
  shafts turn together, and a level or sloping belt carries along what's on it: put things on it
  by hand, drop them on it or have chutes fill it, and at its end it puts them into a chest or
  machine, or throws them off. It carries players and creatures too, unless they crouch. A press
  over a belt presses what goes past under it. Place a shaft on a belt to run it round another
  shaft there, which turns with it; a wrench takes the shaft back out. Break any block of a belt
  and the whole belt comes down, leaving its shafts.
- **Funnel** (Kinetic). Put a chest one block above belt height just behind a running level
  belt. Attach the funnel to the chest directly over the first belt block. The arrow points
  out of the chest and one item at a time feeds onto the belt. Attach one to a chest beside
  the belt to collect passing loads. Press F or use a wrench to reverse it. A signal pauses
  either kind of funnel. They also work above depots.
- **Filtered Funnel** (Kinetic). Press F and click an inventory item to set a sample without
  spending it. Click the sample to clear it. Set a batch size for feeding, then choose **Up to**
  or **Exactly**. An exact batch waits until it fits. A side collector lets unmatched items pass.
- **Belt Tunnel** (Kinetic). Set one on top of a level belt. Put branch belts or chests beside
  the belt at belt height. The tunnel takes one item per side from each passing stack and keeps
  at least one going straight. Single items go straight through.
- **Sorting Tunnel** (Kinetic). Use the same layout. Press F, choose a direction, then click an
  inventory item to filter that face. The incoming face controls entry. Matching outlets have
  priority over empty filters. Choose an even split, turns, the nearest exit or a random exit.
  The two wait modes hold items for equal shares or a blocked turn. Put sorting tunnels side
  by side across parallel belts to share exits or synchronise the release of their loads.
- **Fan** (Kinetic). Connect a shaft to its back and it blows air out of its front, up to twenty
  blocks at full speed, or draws air in when turned the other way. Its air blows dropped items,
  players and creatures along, and stops at the first solid block in its way. Put water, lava,
  fire, a lit campfire or a brazier in its air, or water or lava in a hole just under it (they flow
  past a slab), and what the air reaches after that is washed, cooked or smelted (lava burns away
  what won't smelt): things dropped, or lying on belts and depots. Past them, the air shows it:
  blue with water, dark with smoke, glowing with heat.
- **Mixer**, **Basin** and **Burner** (Kinetic). A mixer hangs two blocks over a basin, turned by a
  shaft on its top or a cogwheel beside it, at 30 RPM or more. When the basin holds what one of its
  recipes takes, it lowers its whisk into it and mixes: copper and iron into bronze, dirt and a
  bucket of water into mud, and the cook's and the alchemist's recipes. Put things in a basin by
  hand or by chute; it pours out what's made onto a belt or depot a block lower beside it. Some
  recipes need heat: a burner under the basin heats it while it burns fuel, fed by hand, and fire
  essence makes it burn fiercely. Bronze can also be made by hand at the Workbench, a bar at a time.
- **Windmill Bearing**, **Sail** and **Sail Frame** (Kinetic). Build sails side by side, flat in
  front of a windmill bearing, within ten blocks of its middle, and use the bearing: the sail on its
  axis runs an axle out to it, the sails lock on one after another, out from the middle, and it
  turns, 1 RPM for every 8 sails, up to 16, with 512 SU for each RPM. It needs 8 sails at least;
  bare frames count as much as sails. Its sails need room to turn: it won't start with anything in
  their way, and shows what in red; one that's turning stops if something gets there, and nothing
  can be built where they turn but plants. Use it again and it stops and puts its sails back as
  they were built. A wrench turns it the other way. Sails put beside sails, or on a bearing, face
  the way those do.
- **Drill** (Kinetic). Connect a shaft to its back and it breaks the block in front of it, cracking
  it bit by bit, faster the faster it turns and the softer the block: stone takes it a second and a
  half at 64 RPM. What the block drops falls in front of it, as it would for a pickaxe, and a chest
  spills what's in it. It starts on the next block as soon as one is there, and leaves alone what
  nothing can break. Keep clear of its bit: it hurts, the harder the faster it turns.
- **Mechanical Saw** (Kinetic). Place the saw on the end of a horizontal shaft, blade against a
  tree trunk. It cuts the wood in front of it and the unsupported parts fall. Keep clear of the
  spinning blade. For a saw table, look straight down as you place it and connect the shaft to
  either side. Press Use with a trunk in hand or drop it on top. An oak trunk comes out as
  stripped hardwood. Feed that through again for six hardwood planks. A second powered table
  or a depot can catch the output. The Probe shows which end to use. Reverse the shaft to swap
  ends. Use an empty hand to take back a load.
- **Harvester** (Kinetic). Place the open reel facing a crop at the same height as the plant.
  Drive either side with a shaft. Heads placed side by side share the drive. Each picks the ripe
  crop directly in front, leaves the produce on the ground and replants if the bed is empty.
  When the harvest yields a matching seed, one goes back into the bed. You never need to
  supply seeds. Young plants keep growing and crops that regrow keep their own growth cycle.
- **Crushing Wheels** (Kinetic). Set two with the same axis a block apart and turn them toward each
  other, by a shaft at either end of each, and they draw in what falls into the gap between them
  and crush it: ore, and blocks of ore, into crushed ore, one and often two of it, which smelts into
  a bar at a furnace; and all that a millstone grinds, stone into gravel and gravel into sand. One thing alone takes
  them a second at most, a stack longer the bigger it is and less the faster they turn. What's
  crushed falls out of the far side of the gap, onto a belt or depot if there's one there, and a
  chute can hand things in. What can't be crushed, an ingot say, is lost, and anyone who falls in
  is drawn down and crushed too. Wheels turned the same way or not at all hold what falls in, and crush it once
  they turn toward each other. Stack a pair, or lay it flat, and it crushes sideways; turn it the
  other way and it crushes upward, taking in only what comes from below.
- **Solar Panel** (Circuitry). Place the controller in the middle of a clear 3 by 3 area.
  Put a frame at each corner, a Piston on either side of the controller and nine Solar
  Cells across the top. Connect a cable or battery underneath or through the front or
  rear gap. The panel makes 1,280 E per second in sunlight before upgrades. Press **F**
  on the finished machine to check sunlight, charge and delivery.
- **Creative Power Source** (Circuitry). Connect a cable or put a machine against it.
  Power is available while everyone in the world is in Creative. Right-click an output
  with the Infinite Wrench to close or reopen it.
- **Large Battery** (Circuitry). Set the controller down and press **F** for the outline.
  Fit a Machine Frame in front and put a Battery Cell over each block. The amber output
  is at the back by default. Each input starts at 25,000 E per tick. Press **F** to set
  the six sides, limit exports or view up to 30 minutes of history.
- **Speed Module**, **Efficiency Module** and **Capacitor** (Circuitry). Start with four
  slots on the sides of a Powered Furnace, Pulverizer, Grinder, Assembler, Foundry
  or Centrifuge. Finish assembling the machine first, then click the side where you
  want the module. You can also fit one underneath a Powered Furnace. Press **F** on
  the machine to see the upgrades. Each Speed Module adds half the base processing rate. An Efficiency
  Module offsets one speed upgrade's extra energy cost per job or saves energy on its
  own. Each Capacitor adds 2,000,000 E of storage and 2,000 E of input per tick.
  A module between two machines serves the face you clicked. Breaking that part
  drops the fitting. Attach it again once you have rebuilt the machine.
- **Capacitor** (Circuitry). Fit up to four against the left and four against the right
  of the completed Large Battery. Each adds 2,000,000 E to its 20,000,000 E capacity
  and 2,000 E per tick to each input and the shared output limit. A capacitor between two batteries
  serves only one. Removing one keeps the stored charge. Charging resumes when the
  reserve drops below the new capacity.
- **High Capacity Battery** (Circuitry). Holds 1,000,000 E and accepts 10,000 E per tick
  per input before upgrades. Both this model and the Large Battery can charge equipment
  and use a Phase Crystal for passive input. A signal pauses exports and equipment charging.
- **Advanced Cable** and **Ultimate Cable** (Circuitry). Cyan stripes mark the 100,000 E
  cable and amber stripes the 4,194,304 E cable. The Probe shows the limit per transfer.
  A basic link in a straight line limits the route to 25,000 E. A slower generator
  or a single battery can limit the transfer well below any of those figures.
- **Battery** and **Cable** (Circuitry). A battery stores energy from any generator, and keeps it
  when it's broken. Its screen shows what it holds and how fast it fills, and sets each of its sides
  to import energy, export it, do both or do neither. Batteries linked through sides that do both
  share all they hold. Cables carry energy from generators to batteries and machines: lay them side
  by side and they join up. They hold a little energy too, and glow green while there's any in them.
  Arrows on a cable's end show which way energy goes there: blue into the machine, amber out of it.
- **Fluid Pump** (Circuitry). Place above water, lava or Oil Sand with a clear path down.
  Water stays renewable. Lava and oil run out. Look for Oil Sand in newly generated rock
  below Y 96. The pump follows connected deposits and leaves ordinary sand behind.
  Each bucket costs 512 E. Empty the 16-bucket tank before switching liquids.
- **Fluid Pipe** and **Fluid Tank** (Circuitry). Join the pump to a tank with pipes.
  Right-click the pipe end touching the pump with the **Infinite Wrench** to draw liquid.
  The tank holds 256 buckets of one fluid and feeds the block below it. Use the Probe to
  read the amount. Each bucket is 1,000 mB. A tank shows water in teal and lava in amber.
  An amber band on a pipe marks the extracting end.
- **Fluid Attachment** (Circuitry). Place it against the side of a Centrifuge base.
  Run another pipe from the tank to the attachment and right-click the tank end with the wrench.
  Open the Centrifuge and choose **Wash only**. One copper concentrate and one bucket of
  water yield two copper crystals. **Auto** uses the dry recipe when water runs short
  before a new batch.
- **Item Pipe** (Circuitry). Join two chests with pipes. Right-click the pipe end beside the
  source with the **Infinite Wrench**. An amber band marks the end that pulls. Each pull moves
  up to eight items every quarter second. Pipes try the nearest available inventory first.
- **Pipe controls** (Circuitry). Use the **Infinite Wrench** on both item and fluid pipes.
  Right-click a joint between pipes to disconnect it. To reconnect, right-click either
  short end facing the gap. At a chest or tank, right-click the pipe end to cycle through
  delivery, extraction and off. One-way machines skip the direction they cannot use.
- **Item Filter** (Circuitry). Place it against a chest or machine and connect the pipe to the
  filter. Press **F** and click up to twelve examples in your inventory. You keep the items.
  Click an example to remove it. Allow passes only listed items, and Block passes everything
  else. Both rules apply in either direction. Turn on Data or Wear to compare custom item data
  or durability. The scanner above the title moves when items pass.
- **Item Splitter** (Circuitry). Feed it from above and run separate pipes from its sides.
  Set those pipes to pull at the splitter. This marks their sides as amber outputs. You can also
  right-click a side with the **Infinite Wrench** to set it directly. Right-click the top with
  the wrench to cycle modes. Even split holds each output's share, Overflow reassigns a
  blocked share after one second, and Round robin gives each output a turn to take a load.
- **Pipe Booster** (Circuitry). Place it against the pipe with the amber band and connect a
  power cable. Its head extends to connect and its rotor spins during transfers. A powered
  pipe can pull up to 64 items or 50,000 mB of liquid per step. Each successful pull costs 32 E.
  With no power the pipe keeps its ordinary speed.
- **Fuel Generator** and **Powered Furnace** (Circuitry). A fuel generator burns what a furnace does
  to make energy, and stops when it's full so that no fuel is wasted. A powered furnace smelts what a
  furnace does, twice as fast, on energy instead of fuel. Click things on their screens to put them
  in and take them out, or have chutes do it. Both keep their energy when they're broken.
  Watch the top of a Circuitry machine's screen to see it at work. The drum turns as fuel
  burns, the furnace fins glow in waves and the foundry tips its crucible once per batch.
  The picture between the slots shows how far the batch has come, even during a pause.
- **Pulverizer** and **Dusts** (Circuitry). A pulverizer grinds ore to dust, with some to spare: nine
  ores make twelve bars, once the dust is smelted. It grinds all that a millstone does, too.
- **Grinder** (Circuitry). Place the grinder, then add three machine frames, two pistons and two
  heating coils. Its three grinding shoes separate two metals from the same ore. Three copper
  ores give four copper concentrates and nine small gold pieces. The grinder combines the
  small copper pieces automatically. Feed the nine gold pieces back into the grinder for one
  gold concentrate. Put concentrates through a pulverizer to get dust for the furnace. A block of ore
  still in its rock gives two loose ores in a pulverizer, plus a third of another metal in a grinder.
- **Assembler** (Circuitry). Build it with two machine frames and a piston. Its arm puts parts
  together on a sliding carriage. Drop ingredients into its four slots in any order. Three copper
  bars and an iron bar make two heating coils. It also makes frames, pistons, chimneys, cables and
  batteries. See the [recipes](docs/standard.md#assembling).
- **Centrifuge** (Circuitry). Place a piston on the base. Spin a copper concentrate into one
  copper crystal and three small gold dusts. The other nine metals each have a second metal
  of their own. The second tray catches the dust. You can also spin carbon dust into fibre.
- **Foundry** (Circuitry). Face the controller and put a Machine Frame to its right. Add a
  Heating Coil on the frame and a Piston on the controller. Cast two matching crystals into three bars.
  To make steel, pulverize charcoal and mix the carbon dust with an iron bar. A gold bar
  and a red crystal make electrum. See [separation and casting](docs/standard.md#separation-and-casting).
- **Large Generator** (Circuitry). Fit ten Machine Frames, six Pistons and a Chimney.
  Supply solid fuel or pipe in oil, naphtha, diesel, biofuel or turbofuel. It makes
  10,240 E per second before upgrades.
- **Machine Frame**, **Heating Coil**, **Piston** and **Chimney** (Circuitry). The parts that you
  build machines from. Glowing outlines show where each part goes. The machine unfolds when the
  last one goes in. Its solid surfaces follow the assembled shape, leaving gaps you can walk
  through. Remove a part and the remaining pieces reappear immediately. The controller keeps
  its items and energy.
- **Infinite Probe** (API). Right-click any Infinite block to read its speed, network, stress,
  stored energy or what it's working on.
- **Infinite Wrench** (API). Right-click a side of a battery, generator or electric machine, or the
  end of a cable joined to one, to set what that side does; or a shaft in a belt, to take it out.

The [roadmap](docs/roadmap.md) lists what comes next.

## Play

The mods come with the [Hytale: Infinite](https://github.com/404Developer/hytale-infinite) pack,
switched on in every world. To use them in plain Hytale or another pack instead:

1. Back up your world and close the game. Move any older Infinite jars out of
   `%APPDATA%\Hytale\UserData\Mods`.
2. Download `Infinite-API`, `Infinite-Kinetic`, `Infinite-Circuitry`, `Infinite-Signals`,
   `Infinite-Rootstock` and `Infinite-Glyph` from
   [the same release](https://github.com/404Developer/infinite-mods/releases/latest). Put them in
   that folder and enable them in your world's Mods settings.
3. Browse the **Infinite** tab of the creative library or start at the Workbench.
   Look under Tinkering for the first machines and under Tools for the Probe and Wrench.

You can install individual mods with the matching Infinite API. Kinetic and Circuitry can
run without Signals. Keep the chunks containing your machines and their connections loaded.

On a running server, `plugin reload Infinite:Signals` reloads Signals on its own. Circuits,
inputs, items and pending button releases carry on. Restart the server to update the mods.

## Operator blocks

Signals has two blocks for people who run a server. A **Command Relay** runs a command on each
pulse. A **Prefab Relay** saves or loads a build. Both are off until you set `"OperatorBlocks"` to
`true` in `mods/Infinite_Signals/Signals.json` and restart the server.

Before you turn them on:

- **Anyone who can send a relay a signal can run it.** Keep its switches and wiring where players
  can't reach them.
- Only operators and players with the `infinite.signals.operator` permission can place, open or
  break one. With that permission, someone can save any command they may run themselves, and
  save, replace or load builds. Give it only to people you trust with that.
- A relay keeps working after the person who set it up loses their rights. Break it if you don't
  want that.
- A world you got from someone else may already hold relays that are set up. Check it first.

Both work in the same way:

- There is no recipe. Find them in the creative list under Signals, and remove them in creative
  mode. Tools and machines can't break them, and pistons and moving builds can't carry them.
- Press **F** to set one up. **Apply** keeps the settings, and **Run** keeps them and runs once.
  The lamp on the screen is lit if the last run worked, with its answer beside it.
- A relay runs once each time its signal switches on. Staying powered doesn't run it again, and
  neither does loading the area.
- A comparator reads 1 if the last run worked and 0 if it didn't. The game doesn't report how many
  things a command affected, so there is no count. A command that fails without an error message
  can still read 1.
- A copy in a new place does nothing until an operator opens it there and presses **Apply**.
- The Probe never shows the command or the name of the build.

**Command Relay**

- It runs one command of up to 1,024 characters, with or without the `/` in front.
- You can only save a command that you may run yourself, options included. Otherwise the screen
  says so and the relay keeps the command it had.
- If the command runs others, as a server's macros do, whoever last pressed **Apply** or **Run**
  must have the right to those when the relay runs.
- `~` is the relay's own position, so `~ ~1 ~` is the block above it. The `_` and `c` forms of a
  position don't work here. A command that takes an exact place counts from the middle of the block.
- Commands that take a world use the relay's own, unless you name another with `--world`.
- A command that acts on whoever types it needs a player named in it.
- A relay can set the rules of the game and change what is in a world. Commands that do the jobs
  in the table below never run, not even from a macro.
- Of the `world` command, `world list`, `world config` and these parts of `world settings` run:
  `gamemode` (the default game mode), `pvp`, `timepaused`, `spawningnpc`, `spawnmarkers`,
  `freezeallnpcs`, `compassupdating`, `gameplayconfig` and `keeploaded`. The last one sets an
  area that stays loaded, for example to keep a far-off machine running.
- A refused command reads 0 on a comparator, and the screen says why, for example
  `Not allowed from a block: world save`. If a macro tried to run it, the screen says
  `You do not have permission to use this command.`
- To block more, list full names in the same file. You can also name just one part of a command,
  for example `"BlockedCommands": ["give", "time set"]`.

Each name in this table covers all the parts of that command:

| A relay can't | Commands it refuses |
| --- | --- |
| Change Glyph file protection or start server measurements | `glyph protect`, `glyph unprotect` and `glyph track` |
| Configure, monitor or administer Lattice or export a grid report | Commands sharing `lattice.admin` or `lattice.inspect`. The channel limit readout, personal theme, terminal shortcuts and Creative palette retain their own checks. |
| Decide who may join, speak or do what | `auth`, `ban`, `bindings`, `discovery`, `kick`, `landiscovery`, `maxplayers`, `op`, `perm`, `play`, `refer`, `setgroup`, `sudo`, `unban`, `voice` and `whitelist` |
| Run the server, or change or measure its speed | `desyncdamage`, `entity lod`, `entity snapshot`, `interaction snapshotsource`, `lighting calculation`, `lighting invalidate`, `log`, `maxviewradius`, `npc benchmark`, `packs`, `pidcheck`, `plugin`, `server`, `setticking`, `settoolhistorysize`, `sleep`, `stop`, `time dilation`, `triggervolume benchmark`, `update`, `workpool`, `worldgen` and `worldgen2` |
| Change what goes over the network | `chunk maxsendrate`, `lighting send`, `network` and `networkchunksending` |
| Save, unload or handle files | `backup`, `chunk marksave`, `chunk savequeue`, `chunk storagestats`, `chunk unload`, `commands`, `convertprefabs`, `editprefab`, `instances edit`, `instances migrate`, `lang`, `npc descriptors`, `prefab delete`, `prefab save`, `validatecpb` and `worldpath save` |
| Manage whole worlds | `instances spawn`, `world add`, `world load`, `world pause`, `world perf`, `world prune`, `world remove`, `world rocksdb`, `world save`, `world setdefault` and `world tps` |
| Change how a world runs and saves | `world settings` with `blockticking`, `chunksaving`, `chunkstoragetype`, `chunkunloading`, `disabledfluidtickers`, `playersaving`, `pregenerate`, `ticking`, `worldgentype` and `worldmaptype` |

**Prefab Relay**

- The button beside the name switches between **Saves** and **Loads**, and the angle button turns
  a loaded build by 90 degrees. Both take effect at once, without **Apply**.
- A new relay is set to **Saves**. Saving again under the same name replaces the file.
- A name can use letters, digits, `-` and `_`, with `/` for folders. Builds are Hytale's own prefab
  files in the server's prefab folder, so its prefab tools can use them too.
- **Lowest corner from here** is three whole numbers from -64 to 64. They lead from the relay to
  the corner of the build with the lowest x, y and z. A turned build keeps that corner in place.
- **Size to save** is three whole numbers from 1 to 64. Loading uses the build's own size, up to 64
  blocks each way.
- Air is saved too, so loading a build clears what is in its way. Creatures and dropped items
  aren't saved.
- It does nothing if the area includes the relay or isn't fully loaded. Pulses that arrive during a
  save or load are lost.

## Build

You need JDK 25. The build downloads the Hytale server API from Hypixel's Maven repository, so
compiling needs no game install; the tasks that run the mods need Hytale installed.

```sh
./gradlew build      # jars land in api/build/libs and mods/*/build/libs
./gradlew deploy     # copies them into the Hytale: Infinite pack's instance in the launcher
./gradlew checkMods  # loads them in the real server and fails on any plugin or asset error
./gradlew selfTest   # starts a headless server with a world, builds test machines, checks them
./gradlew selfTest -PkineticTest=glyph  # checks the Glyph workshop and restarts the server
./gradlew :stowage:checkInventory       # tests pack saves, stores, fluid handling and routing without a game install
./gradlew stowagePlaytest               # builds the launcher .infpack and companion server ZIP without deploying
./gradlew selfTest -PkineticTest=stowageLogin   # round-trips all 52 Hytale asset packets used during login
./gradlew selfTest -PkineticTest=stowage        # tests API and Stowage across a server restart
./gradlew selfTest -PkineticTest=stowageFamily  # real partner machines, crops, cases, Rover and pipes
./gradlew selfTest -PkineticTest=stowageInterop # independent provider, native furnace and chest
```

`checkMods` and `selfTest` find Hytale in its default install folder; pass `-Phytale.home=<folder>`
to use another. `selfTest` listens on 127.0.0.1 only.

Models, textures, animations and icons are generated by `python tools/art/build.py` (needs Pillow
and numpy), sounds by `python tools/sound/build.py` (needs numpy, scipy and ffmpeg), machines'
recipes by `python tools/recipes/build.py`, and the items there are many alike of by
`python tools/items/build.py`. All four make the same files every run.
Run `python tools/art/stowage.py` for Stowage's models, textures, icons, screen and item definitions.

## Make your mod work with Infinite

For this branch and both Stowage previews in development, compile against Infinite API
0.10.0 and declare `"Infinite:API": ">=0.10.0"` in your manifest's dependencies.
Use the 0.9.0 contract only for the published 0.0.10 pack. Run
`./gradlew checkApiLinkage` to verify the finished development JARs. The
[preview checks](docs/stowage/development.md#checking-the-two-unpublished-builds)
also compare both installers with their corresponding server archives.

- **Rotation:** give your block the `InfiniteKinetic` component in its JSON. A shaft, a gear, a
  generator or a machine that consumes rotation are all a few fields.
- **Energy:** implement `EnergyStorage` on one of your block components and register it with
  `EnergyLookup.registerComponent`. Every Infinite generator, cable and machine can then reach it.
- **Items:** implement `ItemPorts` on one of your block components and register it with
  `ItemLookup.registerComponent`. Every chute can then fill it and empty it.
- **Fluids** use `FluidPorts` on a block component and `FluidLookup.registerComponent`.
  A tank can give each face a separate fill or drain rule.
- **Recipes:** add a recipe file that names one of our machines. It needs no code.
- **Machine controls** can subscribe to signal changes through `SignalInputs` in Infinite API.

[docs/standard.md](docs/standard.md) is the full specification.

## Layout

```
api/               Infinite:API, the shared standard
mods/<name>/       one folder per mod; a new folder with a build file is picked up automatically
build-logic/       the Gradle plugin every mod uses (manifest, jar name, licences)
tools/art/         the art generators
tools/sound/       the sound generator
tools/recipes/     the machine recipe generator
tools/items/       the item generator
tools/selftest/    the in-world test mod (never released)
docs/              the standard and the roadmap
```

## Licence

Code: [MIT](LICENSE). Art: [CC BY 4.0](LICENSE-ASSETS.md).

Hytale is a trademark of Hypixel Studios. The Infinite mods are not made, endorsed or supported by
Hypixel Studios, and contain none of the game's own files.
