# Roadmap

Each version is a small, playable step. It's tested in game before the next one starts, and the
order changes as play-testing shows what matters. Ticked items are done.

## Next: 0.2

- **API:** an item transfer standard, so chutes, belts, pipes and machines from any mod can pass
  items to each other, and machine recipes that packs can add to (built, in testing).
- **Kinetic:** hand crank, water wheel, large cogwheel, gearbox, stress gauge and a speed screen
  for the creative motor (done); the first machine, a millstone, and chutes to feed it (built, in
  testing).
- **Circuitry:** cables, a solid-fuel generator, a powered furnace and a pulverizer.

## Infinite API

- [x] Rotation networks: shafts, cogs, fronts, jams, stress, solving only on change
- [x] Shared spin animation with phase sync
- [x] Energy storage, lookup and pushing
- [x] Probe, inspector lines, `/infinite` commands, the Infinite creative tab
- [x] Sources with a speed of their own, large cogs and gearboxes, a 256 RPM limit, stress gauges
- [x] Placement help: one-ended blocks face what they connect to, gears go where they mesh, wide
  blocks keep their room; parts stop where they stopped; gauge needles swing
- [x] Reading fluids and the way they flow
- [x] Sounds for turning blocks, by speed, quiet as soon as they stop; an error sound when a block
  can't go somewhere
- [x] Item transfer standard: ports on machines, and on the game's chests and furnaces
- [x] Machine recipes that any mod or pack can add to
- [ ] Fluid standard: tanks and pipes that any mod's fluids work with
- [ ] Heat standard for burners, boilers and furnaces
- [ ] In-game guide scenes that show how each block works, built from real blocks
- [ ] Wrench actions (turn, pick up) and a goggles view of speed and stress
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
- [ ] Press, mixer and basin, burner
- [ ] Fan processing: washing, smoking, blasting
- [ ] Saw, drill, harvester, plough
- [ ] Deployer (uses items like a player) and a mechanical crafting grid

**Logistics and fluids**
- [x] Chutes
- [ ] Slanted chutes, and ones that sort
- [ ] Belts, depots, funnels, tunnels, ejectors, robot arms, vaults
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
- [ ] Solid-fuel, liquid-fuel, lava and bio generators
- [ ] Large solar array
- [ ] Steam turbine
- [ ] Reactor: a multiblock with fuel rods, heat and cooling

**Storage and transport**
- [x] Battery
- [ ] Cables in tiers, up to a lossless top tier
- [ ] Item and fluid pipes
- [ ] Long-range transport by drone

**Machines**
- [ ] Pulverizer and grinder, powered furnace, assembler, foundry, centrifuge, atomic forge
- [ ] An ore-processing chain that multiplies yield
- [ ] Add-ons placed beside a machine: speed, efficiency, capacity, yield
- [ ] Frame machines that work across a framed area: tree cutter, placer, breaker, fertiliser
- [ ] Deep drill on resource nodes, a mining laser, a particle accelerator, a pump that drains
  lakes, mob spawner control

**Equipment**
- [ ] Powered armour with a jetpack, powered tools, player augments
