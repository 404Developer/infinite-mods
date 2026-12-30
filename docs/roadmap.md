# Roadmap

Checked items are implemented. Playtesting helps decide what comes next.

## Stowage in development

- [x] **First trip home** with a Field Chest, a single-variant Drawer, a Store Controller and
  a Return Tag. Preview the surplus, missing supplies and remainders before confirming.
- [x] **Six pack tiers** with loaded upgrades, protected slots, a packing list and swappable
  Pickup, Deposit, Restock and Refill fittings. Wear, place, pipe into and lift a pack.
- [x] **Workshop storage** with paired chests, barrels, Travel Trunks, four divided barrel
  and item drawer layouts, face settings, search, sorting, tier kits and packing tape.
- [x] **Workshop tools** to convert an eligible small furniture chest with any tier kit,
  share personal settings on a Store Card and finish a store, pair or controller group.
  Finishing includes dye mixing, washing, framing and seven barrel regions.
- [x] **Fluid storage** with six sizes of stackable cistern and one, two or four independent
  fluid drawers. Select cells per side, pause live ports or exchange a held container.
  [Active lines](../mods/stowage/COLUMNS.md#active-transfer-checks) cover mixed liquids, unloading and restart.
- [x] **Local inventory access** through Infinite item ports, with one-stack previews for
  compatible external inventories and a read-only view of the physical stores.
- [x] **Kinetic Stock Links** count each drawer once when the network sees it directly
  and through a Store Controller. An order exceeding the physical stock leaves both stores intact.
- [x] **Bulk workshop** with reversible compacting, the Armoury, storage upgrades,
  utility sockets, slot reservations, remembered samples and sort exclusions.
- [x] **Configurable fittings** for pack nesting, sample filters, magnets and protection.
- [x] **Storage networks** with connected and explicitly linked stores, access points,
  groups, directional relays, Echo drawers and paired channels.
- [x] **Packing for travel** with personal templates, a bedroll and creature carriers.
- [x] **Stock handling** with stack limits, reviewed disposal, automatic compaction,
  consecutive compression slots, hoppers and fluid pumps.
- [x] **Personal services** with conditional food and potions, portable repairs, smithing,
  Rootstock experience exchange and private one or twelve-reel playback.
- [x] Connect [liquid experience and add-on supplies](standard.md#optional-liquid-experience) with whole-point payments and revocable personal access.
- [x] Run the workshop and restart trials with matching Hytale 0.8.3 server and assets.
- [x] Check every native Workbench bill in Adventure, including short payment and a loaded input.
- [x] Load a 256-drawer wall at the maximum paid range, reject a competing edit and reopen it.
- [x] Review a changed [drawer region](../mods/stowage/NETWORKS.md#test-a-route-across-a-chunk-boundary) again before linking. Keep unloaded sections asleep and settle 64 pending requests once.
- [x] Guard interrupted [shared inventory saves](../mods/stowage/NETWORKS.md#interrupted-shared-saves)
  and test the same balance through 64 handles with eight concurrent writers.
- [x] Exercise all 2,575 drawer capacity layouts and full partner destinations across reload.
- [x] Cover [worn, placed and dropped equipment](../mods/stowage/PERSONAL.md) in server trials,
  including interrupted creature moves, a reconnect and checks of 512 eligible scouts.
- [x] In the [Windows workshop](stowage/development.md#creative-hub-regression), move one stack unit in Creative, install Pickup, equip the loaded pack and reopen it with **I** in Adventure.
- [x] Keep [pixel-doubled menus](stowage/development.md#shared-menu-textures) at logical size and validate the generated held Rover skins.
- [ ] Check the packed menus in both previews, rotated labels, reconnects and dropped packs with real clients.
- [x] Repeat the [Lattice server trials](stowage/compatibility.md#digital-storage-trials) for crafting, access changes and mixed traffic at 1, 64 and 256 stores.
- [x] Interrupt a [two-world Echo transfer](../mods/stowage/NETWORKS.md#reproduce-an-interrupted-save) on a disposable server and test recovery from a stopped backup.
- [ ] Check mixed traffic on a populated Lattice server with real clients and claims.
- [x] **Infinite supply** for an authorised player with a server-issued fitting and a paid seed.
  Leave the survival recipe disabled until the pack economy is approved.
- [x] Add [retained recipes, stonecutting and timed processing](../mods/stowage/PROCESSING.md) with manual and repeat controls.
- [x] Connect [partner machines, cases and crops](../mods/stowage/PARTNERS.md) through the shared API.
- [x] Support [third-party fitting definitions](../mods/stowage/INTEROP.md), safe provider removal and a repeatable upgrade test from pack 0.0.10.
- [x] Block nested [native and declared inventories](../mods/stowage/INTEROP.md#recognise-a-native-inventory) and withdraw previously accepted cargo after a provider change.
- [ ] Complete the remaining [gameplay checks](stowage/coverage.md) and cross-mod trials.

## Released in 0.7.0

- [x] **Levers and buttons** on a wall power the wiring on the floor to their left and right.
- [x] **Signal Torches** stand on floors and hang on walls, and can no longer flicker under a block.
- [x] **Weighted plates, Tripwire Hooks, Trapped Storage Readers and Vibration Sensors** power the
  block underneath.
- [x] **Signal Wire** powers only the block it is on and what its ends point into. A wire on its
  own switches between a cross and a dot. Wire climbs upside-down half blocks.
- [x] **Observers** see every change of signal strength, and liquid appearing, leaving or changing level.
- [x] **Daylight Sensors** follow partial shade, rain, snow and storms.
- [x] **Vibration Sensors** tell one vibration from another and can be tuned to a single kind.
- [x] **Wooden Signal Button** and **Wooden Signal Pressure Plate** answer to arrows. The plate
  also feels dropped items, boats and carts.
- [x] **Toggle Lamp** switches on or off with each pulse and stays that way without power.
- [x] **Powered Rail**, **Detector Rail** and **Activator Rail** join Hytale's own Rail. Empty
  carts roll on by themselves.
- [x] **Command Relay** and **Prefab Relay** let server operators run commands and save or load
  builds with a signal. Both are off until the server turns them on.
- [x] **Note Blocks** have 19 voices, chosen by the block underneath.
- [x] **Tripwires** reach across 40 blocks and trip when something breaks the line. Shears cut
  it quietly.
- [x] **Signal Comparators** count only wire, the Signal Source and parts aimed into their sides.
- [x] **Weighted plates** count a dropped stack once, or every item in it.
- [x] **Target Pad** pulses last exactly 5, 20 or 60 signal steps.
- [x] Hytale's own **doors, trapdoors and fence gates** open while powered, and its explosives light.
- [x] **Hoppers** draw from above whichever way they face, unless they point up. They feed any
  side of another hopper and empty droppers, dispensers and locked hoppers above them.
- [x] **Pistons** harvest crops and break light fittings in their path, and push players, creatures
  and loose items along. They also push into water and lava.
- [x] **Pistons** break doors in their path and carry trapdoors and fence gates.
- [x] **Sticky Pistons** switch their block between out and back with each short pulse.
- [x] **Flying machines:** pistons move idle pistons, Observers, Note Blocks and Target Pads.
- [x] **Utility Dispensers** shoot, throw, pour, light, fertilise, launch carts and boats, and
  put armour on players.
- [x] **Signals** can be reloaded on a running server. See
  [updating from 0.6.0](../README.md#updating-from-060) for circuits to check.

## Released in 0.6.0

- [x] **Circuitry** expands fission reactors, industrial processing, automated mining,
  drone freight and equipment upgrades. See [updating from 0.5.0](../README.md#updating-from-050)
  for the eight revised assembly layouts and quarry migration.
- [x] **Kinetic** expands train scheduling, freight routing, moving workshops and blueprint
  printing. Large drawings and work in progress survive a restart.
- [x] **Signals** supports automatic dispenser actions and preserves settings on supported
  components in Kinetic drawings.
- [x] **Infinite API** updates shared machine assembly, item transfer and network handling.

## Released in 0.5.0

- [x] **Kinetic** adds working railways, moving machinery, lifts and freight handling.
- [x] **Circuitry** adds upgradeable machines, oil processing, mining and power distribution.
- [x] **Signals** joins the pack with switches, wiring, sensors, timers and item routing.
- [x] **Crushing wheels:** a pair of wheels that crush what's dropped between them: ore into crushed
  ore for more metal, and stone into gravel and sand.
- [x] **Drill:** breaks the block in front of it, faster the faster it turns.
- [x] **Grinder** combines pieces of the main metal and collects the second metal separately.
- [x] **Assembler** builds electrical parts from up to four ingredients.
- [x] **Clutch** disconnects a line of shafts without stopping its motor.
- [x] **Gearshift** reverses rotation at the same speed.
- [x] **Sequenced Gearshift** runs up to five steps of programmed movement and pauses.
- [x] **Rotation Speed Controller** sets the output RPM between a shaft and a large cogwheel.
- [x] **Signal Lever** and **Signal Wire** control mechanical drives and pause powered machines.
- [x] **Foundry** and **Centrifuge** refine metal concentrates, cast bars and make alloys.
- [x] **Mechanical Saw** fells trees and cuts trunks into stripped timber and planks.
- [x] **Harvester** picks ripe crops and replants along a stationary row.
- [x] **Signal Button** sends one timed pulse. **Signal Lamp** lights up from any side.
- [x] **Signal Torch**, **Signal Repeater**, **Signal Comparator** and **Signal Pressure Plate**
  add inversion, timed switching, chest readings and floor controls.
- [x] **Fluid Pump**, **Fluid Tank**, **Fluid Pipe** and **Fluid Attachment** supply water
  for washing metal concentrates in the Centrifuge.
- [x] Six two-input **logic gates** combine two signals on a compact plate.
- [x] **Smart Chute** filters batches and **Creative Supply Crate** feeds test builds.
- [x] **Signal Source** and **Signal Display** supply and show exact signal levels.
- [x] **Threshold Switch** and **Machine Reader** send storage and machine readings to wiring.
- [x] **Analog Lever**, **Pulse Repeater**, **Pulse Extender**, **Timer**, **Powered Latch**
  and **Toggle Latch** control signal strength, timing and memory.
- [x] **Creative Power Source**, **Solar Panel**, **High Capacity Battery**, **Advanced Cable**
  and **Ultimate Cable** generate, store and distribute energy.
- [x] **Large Battery**, **Battery Cells** and removable **Capacitors** store up to 36,000,000 E.
- [x] **Large Water Wheel**, **Valve Handle** and three **encased drives** provide and route rotation.
- [x] **Daylight Sensor** and **Observer** read the sky and changes to neighbouring blocks.
- [x] **Chain Drive**, **Adjustable Chain Drive** and **Flywheel** carry rotation between shafts.
- [x] **Speed Modules**, **Efficiency Modules** and **Capacitors** mount on six processors.
- [x] Eight more logic plates and a red pulse that follows the signal down live wire.
- [x] **Mechanical Pump**, **Mechanical Fluid Pipes**, **Fluid Valve** and two stacking tank types.
- [x] **Bio Generator** and **Lava Generator** towers, finite lava pumping and tank level colours.
- [x] **Signal Latch**, **Signal Toggle Gate**, **Signal Data Latch** and **Signal Data Register**.
- [x] **Filtered Fluid Pipe**, **Hose Pulley**, **Spout** and **Item Drain** move water and lava.
- [x] **Canisters** carry liquid between depots, belts, drains and the Lava Generator.
- [x] Both generator towers accept two upgrades. The powered pump lowers its intake to a pool.
- [x] **Signal Crossing**, **Signal Junction**, **Signal Timer** and **Signal Pulse Extender**.
- [x] **Deployer**, **Mechanical Crafter** and **Item Vault** automate assembly and storage.
- [x] **Glass Fluid Pipe**, **Encased Fluid Pipe** and **Industrial Fluid Filter** route six new fluids.
- [x] **Refinery**, two optional **Refinery Chambers** and **Industrial Chiller** process oil and other liquids.
- [x] The **Centrifuge** produces liquids, the **Large Generator** burns liquid fuels and
  the **Assembler** uses plastic, silicon and carbon sheets.
- [x] **Insulated Wire**, **Bundled Wire**, **Channel Tap**, **Ribbon Display** and **Bundled Logic Gate**
  carry and read independent signals. The **Soldering Bench** makes cables and logic components in batches.
- [x] **Industrial Light**, **Warning Beacon** and **Status Beacon** respond to signals.
- [x] **Steam Engine**, **Boiler Gauge** and **Steam Whistle** use water in heated tank columns.
- [x] The **Mechanical Saw** gains 242 cuts. The **Basin** gains 47 liquid mixing recipes and 36 press recipes.
- [x] **Wireless Link**, **Remote Control**, **Smart Observer** and **Display Link** send signals and readings.
- [x] **Display Board**, **Number Tube**, **Indicator Lamp** and **Clock** show factory conditions.
- [x] **Steam Boiler** attachments and linked **Steam Turbines** convert generator fuel into steam and power.
- [x] **Block Placer**, **Fertilizer**, **Block Breaker** and **Tree Cutter** tend small plots and collect materials.
- [x] Seventeen new materials and 70 machine recipes connect farming with fuel, plastics, alloys and electronics.
- [x] **Item Tubes**, **Filter Tube**, **Loading Tube**, **Distributor**, **Hopper** and **Dropper** route items.
- [x] **Note Block**, **Signal Bell**, **Sliding Gate**, **Sliding Trapdoor** and **Industrial Door** respond to signals.
- [x] The **Building** category adds ten workshop shapes in six finishes.

## Infinite API

- [x] Rotation networks: shafts, cogs, fronts, jams, stress, solving only on change
- [x] Shared spin animation with phase sync
- [x] Energy storage, lookup and pushing, cables that carry it, and sides that players can set
- [x] Probe, inspector lines, `/infinite` commands, the Infinite creative tab
- [x] Sources with a speed of their own, large cogs and gearboxes, a 256 RPM limit, stress gauges
- [x] Placement help: one-ended blocks face what they connect to, gears go where they mesh, wide
  blocks keep their room; parts stop where they stopped; gauge needles swing
- [x] Reading fluids and the way they flow
- [x] Sounds for turning blocks, by speed, quiet as soon as they stop; an error sound when a block
  can't go somewhere
- [x] Item transfer standard: ports on machines, and on the game's chests and furnaces
- [x] Optional signal inputs for reading strength and responding to changes
- [x] Machine recipes that any mod or pack can add to
- [x] Work tops, where machines work on things from above; items shown lying on a block
- [x] Fluid ports, single-fluid storage and transfers for any mod's fluid ids
- [x] A shared 1,000 mB canister for water and lava
- [ ] Heat standard for burners, boilers and furnaces
- [x] Shared signal inputs and outputs so machines from different mods can control each other
- [x] Whole-load checks, rotation and movement of solid building blocks on the world thread
- [x] Shared storage identity for filtered ports and safe removal of machine ports
- [x] Directional inputs with separate readings for the rear and each side
- [ ] In-game guide scenes that show how each block works, built from real blocks
- [x] A wrench that sets what the sides of a block do
- [x] Screens for blocks, each drawn as the front of its block, with slots for items
- [x] Machines that players build from parts
- [x] Read drive speed and load through Engineer Goggles
- [ ] Extend wrench actions for turning and collecting machines
- [ ] Server config for balance values

## Kinetic

Mechanical power.

**Sources**
- [x] Creative motor, with a screen to set its speed
- [x] Hand crank
- [x] Valve handle with adjustable angle, direction and one-turn reversal
- [x] Water wheel
- [x] Large water wheel with a 5 by 5 sweep at 4 RPM and 512 SU
- [x] Windmill: a bearing that turns a sail build
- [x] Steam engine on a heated boiler, pressure gauge and tunable whistle

**Energy**
- [x] Dynamo: rotation to energy, for any mod's batteries and machines

**Transmission**
- [x] Shaft, cogwheel
- [x] Large cogwheel (2:1 with a cogwheel), gearbox
- [x] Encased shaft and two sizes of encased cogwheel with independent axle caps
- [x] Clutch and gearshift
- [x] Sequenced gearshift and speed controller
- [x] Belts between shafts
- [x] Chain drives with parallel shafts and a signal-controlled ratio
- [x] Flywheel with a through shaft and a spinning rim
- [x] Speed gauge
- [x] Stress gauge
- [x] Threshold switch with separate high and low limits and optional inverted output
- [x] Adjustable analog lever, delayed pulses, extended pulses and periodic timing
- [x] Set and reset memory and a latch that toggles on each pulse
- [x] Wireless signals on 16 channels and a handheld pulse transmitter
- [x] Filtered block and inventory sensing, numeric displays, indicator lamps and timed alarms
- [x] Six commands per remote and linked text displays that span multiple rows

**Processing**
- [x] Millstone
- [x] Crushing wheels
- [x] Press
- [x] Mixer and basin, burner
- [x] Washing, smoking, blasting and haunting with sealed screens or a brazier
- [x] Radial fan nozzles for moving and collecting loose items
- [x] Crop milling, unheated pie mixing, baking and mineral recovery
- [x] Drill
- [x] Mechanical Saw for felling trees and cutting timber
- [x] Saw filters, alternate cuts and stone cutting
- [x] Mixing and compacting in a Basin with two liquid inputs, two outputs and a product filter
- [x] Stationary Harvester with a shared drive for a row of crops
- [x] Mobile Plough for field work and Mobile Roller for paving
- [x] Deployer applies parts on depots and belts, including three assembly sequences with the press
- [x] Mechanical Crafter with directional routing, blank covers and 161 layouts
- [x] Deployer uses tools, places blocks, tends crops and fuels burners

**Logistics and fluids**
- [x] Chutes, depots
- [x] Smart Chute with a sample filter, batch size and signal control
- [x] Creative Supply Crate for limitless test inputs
- [x] Slanted chutes with a wrench-adjusted outlet and a closed end if the receiving chute is missing
- [x] Belts
- [x] Funnel and Filtered Funnel with signal control
- [x] Belt Tunnel and Sorting Tunnel with side filters and linked belts
- [x] Item Vault with 20 slots per block and storage through any connected section
- [x] Weighted Ejector, Mechanical Arm, Routing Wand and Item Hatch
- [x] Item and attribute filters for the handling machines
- [x] Mechanical pipes and gear-driven pumps, shaft-operated valves, stacking and creative tanks
- [x] Filtered pipes with separate wrench controls for the filter and each joint
- [x] Spouts and drains for filling and emptying canisters on a production line
- [x] A shaft-driven hose pulley for drawing and placing fluid at the nozzle
- [x] Encased pipe junctions, glass sections with animated fluid flow and a filter for six industrial liquids
- [x] Portable item and fluid interfaces for work carriages
- [x] Hose Pulley fills enclosed basins and drains connected sources from the top down
- [ ] Open pipe ends and larger outdoor filling jobs
- [x] Packager, Repackager, address tags, Delivery Ports, Postboxes and two sizes of package
- [x] Stock Link with live ledger and a Stock Requester for orders by sample
- [x] Shopping lists, multi-item orders, Factory Gauges with stock targets and Sale Tables
- [x] Overhead chain conveyors, junctions, stations and addressed parcel delivery

**Moving builds**
- [x] Mechanical and sticky pistons, extension poles, rope pulley and gantry carriage
- [x] Mechanical and clockwork bearings, adhesive blocks, chassis, stickers and contacts
- [x] Item Turntable with reversible spin and orbit
- [x] Elevator platforms, selectable floors, call contacts, gates and indicators
- [x] Assembly Glue for connected blocks, walkable custom elevator cabins and swinging doors
- [x] Work Carriage with mobile drills, saws, harvesters, deployers, storage and tanks
- [x] Coupled freight wagons, station stops, switch rails, powered rails and occupancy detectors
- [x] Custom block bodies on freight wagons with removable mounts
- [x] Cart Assembler, glued wagon bodies, paired bogies and passenger seats
- [x] Train Controls, named stops, repeating timetables, route planning and signals that protect occupied sections

**Equipment and building**
- [x] Blueprint survey, printer and mirrored construction with material costs
- [x] Engineer Goggles, Diving Helmet, Extension Grip, toolboxes, clipboard and polishing
- [x] Extension Grip for remote placement, controls and item transfers
- [x] Terrain brushes, paid construction, saved crafting plans and the Field Guide
- [ ] Item cannon and underwater suit
- [x] Six workshop finishes with corner rails, braces, grates, strip lights, service shutters and floor hatches
- [x] Brass, pressed fittings, crop supplies, prepared foods and workshop furnishings
- [ ] Further alloys, parts and furnishings

## Circuitry

Electric industry.

**Generators**
- [x] Fuel generator
- [x] Large generator
- [x] Two-block generators running on lava and crops
- [x] Two side sockets per tower for speed, efficiency and capacity
- [x] Processed biomass fuels and automatic unloading of lava canisters with empty returns
- [x] Five liquid fuels and two upgrade positions for the Large Generator
- [x] Creative Power Source for testing
- [x] Folding Solar Panel with a 3 by 3 footprint and two layers. Assemble a controller,
  four frames, two pistons and nine cells. The wings follow daylight and shade.
  The screen shows movement, generation, stored energy and output.
- [x] Steam Boiler attachments divert fuel heat from the Large, Bio and Lava Generators
- [x] Four-block Steam Turbine with shared fluid tanks along connected axles and water return
- [x] Crystal Reactor with adjustable rods, coolant, signal controls and fault repair
- [x] Variable-size Fission Reactor with automatic assembly, viewing windows and a safety trip
- [x] Cell processing and recovery of spent fuel

**Storage and transport**
- [x] Single-block Battery and High Capacity Battery with 100,000 E and 1,000,000 E of storage
- [x] Large Battery with 20,000,000 E of storage and 25,000 E per tick of output before upgrades.
  Fit a frame in front of the controller and a Battery Cell over each block.
- [x] Eight Capacitor positions add up to 16,000,000 E of storage and 16,000 E per tick in both directions.
- [x] Equipment charging and passive Phase Crystal input on High Capacity and Large Batteries
- [x] Basic, Advanced and Ultimate cables with transfer limits in item descriptions and on the Probe
- [x] Item pipes that connect chests, machines and other inventories
- [x] Item filters with twelve samples and optional data and durability matching
- [x] Item splitters with even, overflow and round robin distribution
- [x] Energy-powered pipe boosters for item and fluid transfers
- [x] Fluid pipes with extraction, tanks and pumps above renewable water and finite lava sources
- [x] Lower a pump intake across an air gap to reach a pool
- [x] Machine Reader with automatic selection and individual measurement modes
- [x] Framed ducts for items, fluids and energy with individual face controls
- [ ] Windowed pipes that show moving items
- [x] Transmission poles and terminals with individually removable links
- [x] Drone Stations with 15 cargo slots in each direction, cross-world deliveries and optional fluid transport

**Machines**
- [x] Powered furnace
- [x] Pulverizer
- [x] Grinder and assembler
- [x] Foundry and dry centrifuge processing
- [x] Grind ore, separate concentrate and cast two matching crystals into three bars
- [x] Steel, electrum and carbon fibre for more efficient assembly
- [x] Fluid attachment and tanks for washing concentrates
- [x] Separate shale, crops and filled canisters into liquid and solid products
- [x] Refine crude oil in a two-layer tower and add up to two extra chambers for separate fractions
- [x] Industrial Chiller with one upgrade position and faster cooling in cold areas
- [x] Six new canisters for crude oil, heavy oil, naphtha, diesel, biofuel and steam
- [x] Plastic, silicon and carbon sheets for cables, power components, modules and pipe accessories
- [x] Signal-controlled work lights, double-flashing warning beacons and three-colour status indicators
- [x] Biomass, briquettes, plant resin, four alloys, electronics and improved machine parts
- [x] Industrial doors roll up in groups up to six blocks wide and four high. Power any base to lift the shutter.
- [x] Six factory finishes with automated production, duct fittings and rolling shutters
- [x] Atomic Forge with dry laser power or water for induction, advanced alloys, wafers and processors
- [x] Bulk storage, portable tanks and Carry Cases
- [x] Control, Fluid, Harvest, Recovery and Tandem Modules
- [x] Searchable crop selection and saved filters on Harvest Modules
- [x] Four base processor slots with up to six extra slots from higher-grade cores
- [x] Surface mounts with smaller hitboxes, face selection and removal with the support
- [x] Interchangeable machine core tiers with a quality rating for the assembled machine
- [x] Processing, Yield, Spliced and Inventory Modules
- [x] Machine Extenders, Power Bank Extenders and the Module Splicer for making a Heart of the Machine
- [x] Tree cutting, planting, terrain placement, fertilizing and harvesting in front of powered machines
- [x] Area Markers and Range Modules for field machines
- [x] Prospector, natural ore seams, craftable nodes, Deep Drill and Mining Laser
- [x] Natural uranium and Oil Sand deposits, connected oil extraction and the Oil Resonator
- [x] Field Accelerator, detectors, exotic materials and Quantum Research
- [x] Habitat Projector with controlled hatching
- [x] Pump intake for draining reachable lava and drawing renewable water
- [ ] Draining renewable lakes

**Equipment**
- [x] Charge Station for equipment, batteries and fluid containers
- [x] Power Bank, Utility Pack, Electric Drill and Forestry Tool
- [x] Airframe armour with powered flight, hover and a helmet lamp
- [x] Research and augmentation with six removable chips and 31 permanent implants

## Signals

A separate automation mod combining familiar block circuits with surface wiring and compact
logic. Aim for one-to-one behaviour wherever it is predictable. Use our own names, artwork and
sounds. A signal controls a machine without supplying the energy or rotation it needs to work.

**Predictability comes first**

The same circuit, initial state and timed inputs must give the same outputs on every simulation
step. This takes priority over reproducing quirks that depend on location or update order.

- [x] Sample switches together at 20 steps per simulation second. Resolve the strongest input
  at each wire and publish all machine inputs together before running the machines.
- [x] Test competing sources, simultaneous handoffs, loops and a saved lever held at a Wait.
  Compare every tick of a line built in reverse order and a second line turned through 90 degrees.
- [x] Time button pulses and lamp delays in whole steps. Test the clock across changes in server speed.
- [x] Save button and lamp timers. Test a held button across a server restart.
- [x] Evaluate logic components from the same state, then apply their outputs together.
- [x] Resolve simultaneous piston moves in stable position order, with a retry when a blockage clears.
- [x] Mute both latch outputs while both inputs are high. Restore the saved choice when
  both inputs release together. Delay feedback by at least one step and report rapid changes.
- [x] Save pending logic changes, latch state and clock phase. Pause incomplete circuits at
  unloaded chunk edges.
- [x] Repeat circuit traces across chunk borders, changes in server speed and reloads.

**Basic circuits**

- [x] Levers and branching wire with strength from 0 to 15. The first wire receives 15.
- [x] Traveling pulses show the direction of power on branches, slopes and two-source lines.
- [x] Constant source on all six faces and numeric strength display
- [x] Buttons with a one-second pulse and lamps with a four-step turn-off delay
- [x] Wire climbs one block at a time. Adding or removing a solid cover changes the connection.
- [x] Strong power through the block holding a switch and weak power from a wire into a block
- [x] Directional updates, consistent update order and removal of unsupported components
- [x] Inverting torches, repeaters with adjustable delay and locking, comparators with compare
  and subtract modes, including chest fullness and the input, fuel and output trays of furnaces
- [x] Pressure plates for players and creatures
- [x] Daylight sensors with darkness mode and observers with a directional pulse
- [x] Weighted plates, tripwire hooks, vibration sensors and storage readers with selectable filters
- [x] Target Pads score hits from the centre to the edge
- [x] Weather and partial light sensing
- [x] Bell, 25 pitches and 19 voices for note blocks, sliding gates and trapdoors
- [x] Signal-locked hoppers and one dropper action per rising edge
- [x] Automatic doors, paired doors, gates and programmable dispensers
- [x] Powered, detector and activator rails for Hytale's own Rail Cart
- [x] Pistons and sticky pistons with a 12-block limit, two bonding materials and short pulses
- [x] Test circuits for gates, clocks, memory, sorters, moving builds and short pulses

**Wiring and compact logic**

- [x] Signal Wire across floors, walls and ceilings and around outside corners
- [x] Multiple mounting faces in one space, inside corners and detachment when support is removed
- [x] Insulated wires in 16 colours, with independent channels in a bundled cable
- [x] Select a channel for ordinary wiring or read four channels at once on a display
- [x] Independent wire crossings and junctions with individually switchable ends
- [x] Wire spools, posts and relays with adjustable delay and optional signal boost
- [x] Soldering Bench with bulk recipes for cabling, logic and controls
- [x] Logic plates that mount and turn on every face
- [x] Two-input AND, NAND, OR, NOR, XOR and XNOR gates
- [x] Diode, NOT, pulse gate, multiplexer and three-input AND, NAND, OR and NOR
- [x] Compact latches, pulse toggles and memory plates with a choice of continuous or timed sampling
- [x] Timers and pulse extenders with four settings from half a second to four seconds
- [x] Six gate modes that work on all 16 channels independently, with tests for isolation and timing

**Machine connections**

- [x] Kinetic controls for clutches, gearshifts and programmed motion
- [x] Pause and resume the powered furnace, pulverizer, grinder, assembler, foundry and centrifuge
- [x] Circuitry readings for inventories, fluids, energy and machine activity
- [x] Signal-controlled item tubes, filters, loaders and distributors using the shared item ports
- [x] Sixteen colours of item tube plus a neutral connector
- [ ] Item tube connections across gaps
