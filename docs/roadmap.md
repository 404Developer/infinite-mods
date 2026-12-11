# Roadmap

Each version is a small, playable step. It's tested in game before the next one starts, and the
order changes as play-testing shows what matters. Ticked items are done.

## Next: 0.3

- [x] **Cables:** carry energy to batteries and machines, and hold a little themselves.
- [x] **Battery screen and wrench:** set each side of a battery to take energy in or give it out. An
  arrow on the cable there shows which.
- [x] **Batteries keep their energy** when they're broken.
- [x] **Fuel generator:** burns furnace fuel to make energy.
- [x] **Powered furnace:** smelts like a furnace, twice as fast, with energy.
- [x] **Machines built from parts:** place a machine and put its parts where their outlines show,
  and it unfolds. The powered furnace is one.
- [x] **Large generator:** eighteen blocks, and eight times the energy of a fuel generator.
- [x] **Pulverizer:** grinds ore into dust, for more metal from each ore.
- [x] **Batteries that share:** a side can let energy both in and out, and linked batteries fill up
  and run down together.
- [x] **Press:** flattens bars into plates, on a depot or on the ground.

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
- [ ] Windmill: a bearing that turns a sail build
- [ ] Steam engine on a heated boiler

**Energy**
- [x] Dynamo: rotation to energy, for any mod's batteries and machines

**Transmission**
- [x] Shaft, cogwheel
- [x] Large cogwheel (2:1 with a cogwheel), gearbox
- [ ] Encased shafts and cogs
- [ ] Clutch, gearshift, sequenced gearshift, speed controller
- [ ] Belts between shafts, chain drives
- [x] Speed gauge
- [x] Stress gauge

**Processing**
- [x] Millstone
- [ ] Crushing wheels
- [x] Press
- [ ] Mixer and basin, burner
- [ ] Fan processing: washing, smoking, blasting
- [ ] Saw, drill, harvester, plough
- [ ] Deployer (uses items like a player) and a mechanical crafting grid

**Logistics and fluids**
- [x] Chutes, depots
- [ ] Slanted chutes, and ones that sort
- [ ] Belts, funnels, tunnels, ejectors, robot arms, vaults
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
- [ ] Grinder, assembler, foundry, centrifuge, atomic forge
- [ ] An ore-processing chain that multiplies yield
- [ ] Add-ons placed beside a machine: speed, efficiency, capacity, yield
- [ ] Frame machines that work across a framed area: tree cutter, placer, breaker, fertiliser
- [ ] Deep drill on resource nodes, a mining laser, a particle accelerator, a pump that drains
  lakes, mob spawner control

**Equipment**
- [ ] Powered armour with a jetpack, powered tools, player augments
