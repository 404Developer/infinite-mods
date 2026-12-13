# Roadmap

Each version is a small, playable step. It's tested in game before the next one starts, and the
order changes as play-testing shows what matters. Ticked items are done.

## In development for 0.5

- [x] **Crushing wheels:** a pair of wheels that crush what's dropped between them: ore into crushed
  ore for more metal, and stone into gravel and sand.
- [x] **Drill:** breaks the block in front of it, faster the faster it turns.

## In development for 0.6

- [x] **Grinder** separates two metals from ore and packs the pieces into concentrates.
- [x] **Assembler** builds electrical parts from up to four ingredients.
- [x] **Clutch** disconnects a line of shafts without stopping its motor.
- [x] **Gearshift** reverses rotation at the same speed.
- [x] **Sequenced Gearshift** runs up to five steps of programmed movement and pauses.
- [x] **Rotation Speed Controller** sets the output RPM between a shaft and a large cogwheel.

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
- [x] Machine recipes that any mod or pack can add to
- [x] Work tops, where machines work on things from above; items shown lying on a block
- [ ] Fluid standard: tanks and pipes that any mod's fluids work with
- [ ] Heat standard for burners, boilers and furnaces
- [ ] Shared signal inputs and outputs so machines from different mods can control each other
- [ ] In-game guide scenes that show how each block works, built from real blocks
- [x] A wrench that sets what the sides of a block do
- [x] Screens for blocks, each drawn as the front of its block, with slots for items
- [x] Machines that players build from parts
- [ ] More wrench actions (turn, pick up) and a goggles view of speed and stress
- [ ] Server config for balance values

## Kinetic

Mechanical power.

**Sources**
- [x] Creative motor, with a screen to set its speed
- [x] Hand crank
- [ ] Valve handle
- [x] Water wheel
- [ ] Large water wheel
- [x] Windmill: a bearing that turns a sail build
- [ ] Steam engine on a heated boiler

**Energy**
- [x] Dynamo: rotation to energy, for any mod's batteries and machines

**Transmission**
- [x] Shaft, cogwheel
- [x] Large cogwheel (2:1 with a cogwheel), gearbox
- [ ] Encased shafts and cogs
- [x] Clutch and gearshift
- [x] Sequenced gearshift and speed controller
- [x] Belts between shafts
- [ ] Chain drives
- [x] Speed gauge
- [x] Stress gauge

**Processing**
- [x] Millstone
- [x] Crushing wheels
- [x] Press
- [x] Mixer and basin, burner
- [x] Fan processing: washing, smoking, blasting
- [x] Drill
- [ ] Saw, harvester, plough
- [ ] Deployer (uses items like a player) and a mechanical crafting grid

**Logistics and fluids**
- [x] Chutes, depots
- [ ] Slanted chutes, and ones that sort
- [x] Belts
- [ ] Funnels, tunnels, ejectors, robot arms, vaults
- [ ] Pipes, pumps, tanks, spouts, drains, hose pulley
- [ ] Addressed packages carried around a base, with a stock ledger

**Moving builds**
- [ ] Pistons, pulleys, bearings, gantries, carts, glue, chassis
- [ ] Drills, harvesters and storage that work while they move
- [ ] Trains: track, stations, signals, schedules, trains built from blocks

**Equipment and building**
- [ ] Wrench, goggles, schematics and a printer that builds them, symmetry tool
- [ ] Item cannon, diving gear, reach extender, toolboxes, clipboard
- [ ] Alloys and parts, casings, windows and decorative blocks

## Circuitry

Electric industry.

**Generators**
- [x] Fuel generator
- [x] Large generator
- [ ] Liquid fuel for the large generator; lava and bio generators
- [ ] Large solar array
- [ ] Steam turbine
- [ ] Reactor: a multiblock with fuel rods, heat and cooling

**Storage and transport**
- [x] Battery
- [x] Cables
- [ ] Faster cables, in tiers
- [ ] Item and fluid pipes
- [ ] Long-range transport by drone

**Machines**
- [x] Powered furnace
- [x] Pulverizer
- [x] Grinder and assembler
- [ ] Foundry, centrifuge, atomic forge
- [ ] An ore-processing chain that multiplies yield
- [ ] Add-ons placed beside a machine: speed, efficiency, capacity, yield
- [ ] Frame machines that work across a framed area: tree cutter, placer, breaker, fertiliser
- [ ] Deep drill on resource nodes, a mining laser, a particle accelerator, a pump that drains
  lakes, mob spawner control

**Equipment**
- [ ] Powered armour with a jetpack, powered tools, player augments

## Signals

A separate automation mod combining familiar block circuits with surface wiring and compact
logic. Aim for one-to-one behaviour wherever it is predictable. Use our own names, artwork and
sounds. A signal controls a machine without supplying the energy or rotation it needs to work.

**Predictability comes first**

The same circuit, initial state and timed inputs must give the same outputs on every simulation
step. This takes priority over reproducing quirks that depend on location or update order.

- [ ] Use a fixed simulation clock. Schedule pulses and delays in whole steps and carry fractional
  time forward, including when the server runs slowly.
- [ ] Read simultaneous inputs together. Resolve wire strengths, evaluate components from the
  same state, then apply their outputs together. A machine sees each edge exactly once.
- [ ] Specify what happens when inputs conflict, two movers compete or a clock feeds itself.
  Give feedback a defined delay and flag unstable loops without hanging the world.
- [ ] Save pending events, latch state and clock phase. Pause incomplete circuits at unloaded
  chunk edges and resume without phantom pulses or lost actions.
- [ ] Replay the same inputs and compare every output step after moving, rotating, mirroring,
  rebuilding in another order, crossing chunk borders, changing server speed and reloading.

**Basic circuits**

- [ ] Levers, buttons and wire with strength from 0 to 15, one level lost per block, branches,
  slopes and connections through solid blocks
- [ ] Strong and weak power, directional updates, pulse timing and consistent update order
- [ ] Inverting torches, repeaters with adjustable delay and locking, comparators with compare
  and subtract modes, including container fullness
- [ ] Pressure plates, tripwires, daylight sensors, observers, targets and other sensors
- [ ] Lamps, bells, doors, trapdoors, gates, rails, dispensers, droppers and hoppers
- [ ] Pistons, sticky pistons, blocks that move together, push limits and short pulses
- [ ] Test circuits for gates, clocks, memory, sorters, moving builds and short pulses

**Wiring and compact logic**

- [ ] Surface wires that run across floors, walls and ceilings and around corners
- [ ] Insulated wires in 16 colours, with independent channels in a bundled cable
- [ ] Wire spools, posts, relays, junctions, cable crossings and a signal strength display
- [ ] A soldering bench and logic plates that turn on every face
- [ ] Diodes, NOT, AND, NAND, OR, NOR, XOR and XNOR gates, two-input variants, pulse gates,
  latches and multiplexers
- [ ] Gates that work on all 16 channels independently, with tests for isolation and timing

**Machine connections**

- [ ] Kinetic controls for clutches, gearshifts and programmed motion
- [ ] Circuitry machine controls and readings for inventories, energy and machine state
- [ ] Signal-controlled item tubes, filters, loaders and distributors using the shared item ports
