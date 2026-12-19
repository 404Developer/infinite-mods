package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Options;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.map.MapCodec;
import com.hytaleinfinite.api.kinetic.DriveRules;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.MovementRules;
import java.util.Map;

/** Loaded once per server start. Reducing an assembly limit never invalidates an existing saved load. */
public final class KineticSettings {
    public static final int MAX_TANK_CAPACITY = 64_000;
    public static final int MAX_TRAIN_LENGTH = 512;
    public static final int MAX_TRAIN_BOGIES = 200;
    public static final BuilderCodec<KineticSettings> CODEC = BuilderCodec.builder(KineticSettings.class, KineticSettings::new)
        .documentation("Server settings for Kinetic.")
        .append(new KeyedCodec<>("GogglesRange", Codec.INTEGER),
            (s, v) -> s.gogglesRange = Math.clamp(v, 1, 16), s -> s.gogglesRange)
        .documentation("Engineer Goggles range in blocks, measured from the wearer's eyes.").add()
        .append(new KeyedCodec<>("HoverWarnings", Codec.BOOLEAN),
            (s, v) -> s.hoverWarnings = v, s -> s.hoverWarnings)
        .documentation("Warn about stalled drives and blocked machines even without Engineer Goggles.").add()
        .append(new KeyedCodec<>("FixedBlocks", Codec.STRING_ARRAY),
            (s, v) -> s.fixedBlocks = v.clone(), s -> s.fixedBlocks.clone())
        .documentation("Keep matching blocks out of new moving loads. Use block IDs or tags such as #Type=Wood.").add()
        .append(new KeyedCodec<>("MovingBlocks", Codec.INTEGER),
            (s, v) -> s.movingBlocks = Math.clamp(v, 1, BlockMotion.MAX_BLOCKS), s -> s.movingBlocks)
        .documentation("Maximum blocks in a new moving load.").add()
        .append(new KeyedCodec<>("ChassisReach", Codec.INTEGER),
            (s, v) -> s.chassisReach = Math.clamp(v, 1, 64), s -> s.chassisReach)
        .documentation("Blocks picked up along the working face of a linear chassis.").add()
        .append(new KeyedCodec<>("BearingRadius", Codec.INTEGER),
            (s, v) -> s.bearingRadius = Math.clamp(v, 1, 64), s -> s.bearingRadius)
        .documentation("Maximum distance from a bearing spindle, in blocks.").add()
        .append(new KeyedCodec<>("BearingHeight", Codec.INTEGER),
            (s, v) -> s.bearingHeight = Math.clamp(v, 2, 128), s -> s.bearingHeight)
        .documentation("Maximum span along the spindle, in blocks.").add()
        .append(new KeyedCodec<>("DeliveryRange", Codec.INTEGER),
            (s, v) -> s.deliveryRange = Math.clamp(v, 1, 512), s -> s.deliveryRange)
        .documentation("Flight range from a Delivery Port to a Postbox in loaded terrain.").add()
        .append(new KeyedCodec<>("PublicStockRange", Codec.INTEGER),
            (s, v) -> s.publicStockRange = Math.clamp(v, 0, 8192), s -> s.publicStockRange)
        .documentation("Maximum range for shared stock links. Zero covers the entire loaded world.").add()
        .append(new KeyedCodec<>("GaugeExpirySeconds", Codec.INTEGER),
            (s, v) -> s.gaugeExpirySeconds = v <= 0 ? 0 : Math.clamp(v, 30, 1860), s -> s.gaugeExpirySeconds)
        .documentation("Default timeout for new Factory Gauges. Zero waits indefinitely.").add()
        .append(new KeyedCodec<>("RailSpeed", Codec.INTEGER),
            (s, v) -> s.railSpeed = Math.clamp(v, 1, 64), s -> s.railSpeed)
        .documentation("Maximum automatic train speed on clear straight track, in blocks per second.").add()
        .append(new KeyedCodec<>("BoostedRailSpeed", Codec.INTEGER),
            (s, v) -> s.boostedRailSpeed = Math.clamp(v, 1, 64), s -> s.boostedRailSpeed)
        .documentation("Maximum boosted train speed in blocks per second. Never below RailSpeed.").add()
        .append(new KeyedCodec<>("WakeGateWorlds", Codec.BOOLEAN),
            (s, v) -> s.wakeGateWorlds = v, s -> s.wakeGateWorlds)
        .documentation("Let trains reopen a previously linked, saved gate world when TrainSections is positive.").add()
        .append(new KeyedCodec<>("MaxTrainLength", Codec.INTEGER),
            (s, v) -> s.maxTrainLength = Math.clamp(v, 5, MAX_TRAIN_LENGTH), s -> s.maxTrainLength)
        .documentation("Maximum rails occupied when assembling or extending a train, including reserved gaps. Range 5 to 512.").add()
        .append(new KeyedCodec<>("MaxTrainBogies", Codec.INTEGER),
            (s, v) -> s.maxTrainBogies = Math.clamp(v, 1, MAX_TRAIN_BOGIES), s -> s.maxTrainBogies)
        .documentation("Maximum paid frames per train when assembling or coupling. Range 1 to 200. Existing trains keep their frames.").add()
        .append(new KeyedCodec<>("TrainSections", Codec.INTEGER),
            (s, v) -> s.trainSections = Math.clamp(v, 0, 512), s -> s.trainSections)
        .documentation("Active track sections kept awake per world. Zero disables train loading.").add()
        .append(new KeyedCodec<>("PumpRange", Codec.INTEGER),
            (s, v) -> s.pumpRange = Math.clamp(v, 1, 128), s -> s.pumpRange)
        .documentation("Pressure reach in blocks on each side of a powered pump.").add()
        .append(new KeyedCodec<>("PumpFollowsRotation", Codec.BOOLEAN),
            (s, v) -> s.pumpFollowsRotation = v, s -> s.pumpFollowsRotation)
        .documentation("Also reverse the flow when the drive reverses, as in older machines.").add()
        .append(new KeyedCodec<>("TankCapacity", Codec.INTEGER),
            (s, v) -> s.tankCapacity = Math.clamp(v, 1000, MAX_TANK_CAPACITY), s -> s.tankCapacity)
        .documentation("Storage in mB for one tank section. Existing excess can be withdrawn after reducing capacity.").add()
        .append(new KeyedCodec<>("TankHeight", Codec.INTEGER),
            (s, v) -> s.tankHeight = Math.clamp(v, 1, 128), s -> s.tankHeight)
        .documentation("Maximum number of joined tank layers.").add()
        .append(new KeyedCodec<>("HoseRange", Codec.INTEGER),
            (s, v) -> s.hoseRange = Math.clamp(v, 1, 128), s -> s.hoseRange)
        .documentation("Maximum hose depth and length of a connected path through a pool.").add()
        .append(new KeyedCodec<>("HoseThreshold", Codec.INTEGER),
            (s, v) -> s.hoseThreshold = Math.clamp(v, 1, 100000), s -> s.hoseThreshold)
        .documentation("Connected sources at which an eligible water or lava pool becomes endless.").add()
        .append(new KeyedCodec<>("HoseScanRate", Codec.INTEGER),
            (s, v) -> s.hoseScanRate = Math.clamp(v, 1, 4096), s -> s.hoseScanRate)
        .documentation("Pool cells explored per hose per tick.").add()
        .append(new KeyedCodec<>("EndlessWater", Codec.BOOLEAN),
            (s, v) -> s.endlessWater = v, s -> s.endlessWater)
        .documentation("Large water pools supply hoses without being drained.").add()
        .append(new KeyedCodec<>("EndlessLava", Codec.BOOLEAN),
            (s, v) -> s.endlessLava = v, s -> s.endlessLava)
        .documentation("Large lava pools supply hoses without being drained.").add()
        .append(new KeyedCodec<>("SingleSourceWater", Codec.BOOLEAN),
            (s, v) -> s.singleSourceWater = v, s -> s.singleSourceWater)
        .documentation("Compatibility setting for hoses drawing renewable water from one source outside Basin mode.").add()
        .append(new KeyedCodec<>("HoseDisposal", Codec.BOOLEAN),
            (s, v) -> s.hoseDisposal = v, s -> s.hoseDisposal)
        .documentation("Allow hoses to return liquid into a matching endless pool.").add()
        .append(new KeyedCodec<>("PlaceFluidSources", Codec.BOOLEAN),
            (s, v) -> s.placeFluidSources = v, s -> s.placeFluidSources)
        .documentation("Allow Kinetic plumbing to place liquid source blocks in the world.").add()
        .append(new KeyedCodec<>("HoseFillLimit", Codec.INTEGER),
            (s, v) -> s.hoseFillLimit = Math.clamp(v, 1, 100000), s -> s.hoseFillLimit)
        .documentation("Maximum cells in one open fill or sealed basin survey.").add()
        .append(new KeyedCodec<>("PrecisionPasses", Codec.INTEGER),
            (s, v) -> s.precisionPasses = Math.clamp(v, 1, 16), s -> s.precisionPasses)
        .documentation("Complete cogwheel, shaft and pressing passes per Precision Drive.").add()
        .append(new KeyedCodec<>("PrecisionYieldPercent", Codec.INTEGER),
            (s, v) -> s.precisionYieldPercent = Math.clamp(v, 0, 100), s -> s.precisionYieldPercent)
        .documentation("Chance in percent of a finished Precision Drive. Other outcomes recover parts.").add()
        .append(new KeyedCodec<>("OpenPipeEnds", Codec.BOOLEAN),
            (s, v) -> s.openPipeEnds = v, s -> s.openPipeEnds)
        .documentation("Allow open pipe ends and bare pump sockets to fill or drain world liquid sources.").add()
        .append(new KeyedCodec<>("SpillUnplaceableFluids", Codec.BOOLEAN),
            (s, v) -> { s.spillUnplaceableFluids = v; s.spillRuleSpecified = true; }, s -> s.spillUnplaceableFluids)
        .documentation("Open outlets discharge full buckets of known liquids with no world source or spray effect. These buckets are lost.").add()
        .append(new KeyedCodec<>("PipeReactions", Codec.BOOLEAN),
            (s, v) -> s.pipeReactions = v, s -> s.pipeReactions)
        .documentation("Allow different pressurized liquids to burst their shared pipe, sometimes leaving stone.").add()
        .append(new KeyedCodec<>("BoilerNeedsFlow", Codec.BOOLEAN),
            (s, v) -> s.boilerNeedsFlow = v, s -> s.boilerNeedsFlow)
        .documentation("Require water delivered each firing step to every boiler. Off lets the wrench select this per engine.").add()
        .append(new KeyedCodec<>("RopeLength", Codec.INTEGER),
            (s, v) -> s.ropeLength = Math.clamp(v, 1, 384), s -> s.ropeLength)
        .documentation("Maximum number of sections a rope pulley may lower, stopping at the world floor.").add()
        .append(new KeyedCodec<>("PistonPoles", Codec.INTEGER),
            (s, v) -> s.pistonPoles = Math.clamp(v, 1, 64), s -> s.pistonPoles)
        .documentation("Maximum piston extension. A previously extended arm can still retract.").add()
        .append(new KeyedCodec<>("PulleyPickup", Codec.BOOLEAN),
            (s, v) -> s.pulleyPickup = v, s -> s.pulleyPickup)
        .documentation("Let a descending free hook catch the movable block it lands on. Disable to require a marked pickup.").add()
        .append(new KeyedCodec<>("NaturalDrillingOnly", Codec.BOOLEAN),
            (s, v) -> s.naturalDrillingOnly = v, s -> s.naturalDrillingOnly)
        .documentation("Limit moving drill heads to natural rock, ore, cobble and soil instead of ordinary breakable building materials.").add()
        .append(new KeyedCodec<>("HarvestWildPlants", Codec.BOOLEAN),
            (s, v) -> s.harvestWildPlants = v, s -> s.harvestWildPlants)
        .documentation("Allow travelling harvesters to trim wild flowers, bushes, reeds, leaves and vines in addition to ripe crops.").add()
        .append(new KeyedCodec<>("MovingToolContact", Codec.BOOLEAN),
            (s, v) -> s.movingToolContact = v, s -> s.movingToolContact)
        .documentation("Moving drills, saws and rollers hit and push creatures and players. Ploughs toss them clear. Mounted riders and creative players are exempt.").add()
        .append(new KeyedCodec<>("RollerDepth", Codec.INTEGER),
            (s, v) -> s.rollerDepth = Math.clamp(v, 1, 32), s -> s.rollerDepth)
        .documentation("Maximum dry gap a roller can fill above a solid foundation, in blocks.").add()
        .append(new KeyedCodec<>("InterfaceIdleTicks", Codec.INTEGER),
            (s, v) -> s.interfaceIdleTicks = Math.clamp(v, 1, 1200), s -> s.interfaceIdleTicks)
        .documentation("Ticks to hold a dock open after its last successful transfer.").add()
        .append(new KeyedCodec<>("MaxRotationSpeed", Codec.INTEGER),
            (s, v) -> s.maxRotationSpeed = Math.clamp(v, 1, 1024), s -> s.maxRotationSpeed)
        .documentation("Maximum RPM for sources, controllers and driven parts.").add()
        .append(new KeyedCodec<>("ModerateSpeed", Codec.INTEGER),
            (s, v) -> s.moderateSpeed = Math.clamp(v, 1, 1023), s -> s.moderateSpeed)
        .documentation("First RPM in the moderate speed tier.").add()
        .append(new KeyedCodec<>("FastSpeed", Codec.INTEGER),
            (s, v) -> s.fastSpeed = Math.clamp(v, 2, 1024), KineticSettings::fastSpeed)
        .documentation("First RPM in the fast speed tier, always at least one above ModerateSpeed.").add()
        .append(new KeyedCodec<>("MediumStressImpact", Codec.INTEGER),
            (s, v) -> s.mediumStressImpact = Math.clamp(v, 1, 999_999), KineticSettings::mediumStressImpact)
        .documentation("First SU per RPM in the moderate load tier.").add()
        .append(new KeyedCodec<>("HighStressImpact", Codec.INTEGER),
            (s, v) -> s.highStressImpact = Math.clamp(v, 1, 1_000_000), KineticSettings::highStressImpact)
        .documentation("First SU per RPM in the heavy load tier.").add()
        .append(new KeyedCodec<>("MediumCapacity", Codec.INTEGER),
            (s, v) -> s.mediumCapacity = Math.clamp(v, 1, 999_999), KineticSettings::mediumCapacity)
        .documentation("First total SU in the moderate capacity tier.").add()
        .append(new KeyedCodec<>("HighCapacity", Codec.INTEGER),
            (s, v) -> s.highCapacity = Math.clamp(v, 1, 1_000_000), KineticSettings::highCapacity)
        .documentation("First total SU in the high capacity tier.").add()
        .append(new KeyedCodec<>("StressEnabled", Codec.BOOLEAN),
            (s, v) -> s.stressEnabled = v, s -> s.stressEnabled)
        .documentation("Apply mechanical stress to driven parts.").add()
        .append(new KeyedCodec<>("NetworkSizeLimit", Codec.INTEGER),
            (s, v) -> s.networkSizeLimit = Math.clamp(v, 0, 1000000), s -> s.networkSizeLimit)
        .documentation("Maximum connected parts. Zero removes the part count limit.").add()
        .append(new KeyedCodec<>("MaxBeltLength", Codec.INTEGER),
            (s, v) -> s.maxBeltLength = Math.clamp(v, 2, 256), s -> s.maxBeltLength)
        .documentation("Maximum belt length including both shaft blocks. Centre distance must also stay below this limit.").add()
        .append(new KeyedCodec<>("MinimumSails", Codec.INTEGER),
            (s, v) -> s.minimumSails = Math.clamp(v, 1, 2048), s -> s.minimumSails)
        .documentation("Sails, frames or full wool blocks required to run a windmill.").add()
        .append(new KeyedCodec<>("SailsPerRpm", Codec.INTEGER),
            (s, v) -> s.sailsPerRpm = Math.clamp(v, 1, 2048), s -> s.sailsPerRpm)
        .documentation("Sail area for each additional RPM.").add()
        .append(new KeyedCodec<>("WindmillMaxRpm", Codec.INTEGER),
            (s, v) -> s.windmillMaxRpm = Math.clamp(v, 1, 256), s -> s.windmillMaxRpm)
        .documentation("Maximum windmill speed before the global rotation limit.").add()
        .append(new KeyedCodec<>("StressImpacts", new MapCodec<>(Codec.DOUBLE, java.util.HashMap::new)),
            (s, v) -> s.impacts = v, s -> s.impacts)
        .documentation("Overrides for load per RPM, keyed by base block id.").add()
        .append(new KeyedCodec<>("SourceCapacities", new MapCodec<>(Codec.DOUBLE, java.util.HashMap::new)),
            (s, v) -> s.capacities = v, s -> s.capacities)
        .documentation("Overrides for source capacity per RPM, keyed by base block id.").add()
        .append(new KeyedCodec<>("CrankStaminaCost", Codec.DOUBLE),
            (s, v) -> s.crankStaminaCost = Double.isFinite(v) ? Math.clamp(v, 0, 10) : .32, s -> s.crankStaminaCost)
        .documentation("Stamina spent per successful hand crank input outside Creative. Set to zero for free use.").add()
        .append(new KeyedCodec<>("BreakOnDriveFault", Codec.BOOLEAN),
            (s, v) -> s.breakOnDriveFault = v, s -> s.breakOnDriveFault)
        .documentation("Drop a permitted drive part on conflicting connections, excessive speed or sustained rapid reversals.").add()
        .append(new KeyedCodec<>("CreativeCrateAlwaysActive", Codec.BOOLEAN),
            (s, v) -> s.creativeCrateAlwaysActive = v, s -> s.creativeCrateAlwaysActive)
        .documentation("Keep configured Creative Supply Crates active for automation even in empty or mixed-mode worlds. Turn off to require every player to be in Creative and at least one present. Only Creative players can place and edit them.").add()
        .append(new KeyedCodec<>("AutomaticSawRecipes", Codec.BOOLEAN),
            (s, v) -> s.automaticSawRecipes = v, s -> s.automaticSawRecipes)
        .documentation("Let saw tables use structural bench recipes requiring one stock material.").add()
        .append(new KeyedCodec<>("AutomaticPacking", Codec.BOOLEAN),
            (s, v) -> s.automaticPacking = v, s -> s.automaticPacking)
        .documentation("Include ordinary crafts of four or nine equal ingredients in basin pressing.").add()
        .append(new KeyedCodec<>("AutomaticMixing", Codec.BOOLEAN),
            (s, v) -> s.automaticMixing = v, s -> s.automaticMixing)
        .documentation("Let mixers also use basic crafting recipes with at least two inputs.").add()
        .append(new KeyedCodec<>("AutomaticBrewing", Codec.BOOLEAN),
            (s, v) -> s.automaticBrewing = v, s -> s.automaticBrewing)
        .documentation("Add bulk liquid versions of compatible potion recipes to heated mixers.").add()
        .append(new KeyedCodec<>("FanRange", Codec.INTEGER),
            (s, v) -> s.fanRange = Math.clamp(v, 3, 64), s -> s.fanRange)
        .documentation("Maximum straight air stream length at 256 RPM. Nozzles reach half as far.").add()
        .append(new KeyedCodec<>("FanProcessingTicks", Codec.INTEGER),
            (s, v) -> s.fanProcessingTicks = Math.clamp(v, 1, 3600), s -> s.fanProcessingTicks)
        .documentation("Processing time for each group of sixteen items in treated air at 30 ticks per second.").add()
        .append(new KeyedCodec<>("CrushingDamage", Codec.INTEGER),
            (s, v) -> s.crushingDamage = Math.clamp(v, 0, 1000), s -> s.crushingDamage)
        .documentation("Damage per hit between active wheels. Zero disables damage while retaining motion.").add()
        .append(new KeyedCodec<>("BulkPressing", Codec.BOOLEAN),
            (s, v) -> s.bulkPressing = v, s -> s.bulkPressing)
        .documentation("Press as many whole jobs as fit on the belt, depot or ground in one stroke.").add()
        .append(new KeyedCodec<>("BulkCutting", Codec.BOOLEAN),
            (s, v) -> s.bulkCutting = v, s -> s.bulkCutting)
        .documentation("Saw a stack of identical jobs in a single trip when the products fit.").add()
        .append(new KeyedCodec<>("CrushingBonus", Codec.INTEGER),
            (s, v) -> s.crushingBonus = Math.clamp(v, 0, 8), s -> s.crushingBonus)
        .documentation("Maximum extra items per distinct stackable material rolled for a crushing kill. Set zero to disable.").add()
        .append(new KeyedCodec<>("TreeLimit", Codec.INTEGER),
            (s, v) -> s.treeLimit = Math.clamp(v, 1, 8192), s -> s.treeLimit)
        .documentation("Maximum combined wood and canopy blocks a saw can fell in one cut.").add()
        .append(new KeyedCodec<>("AutomaticWallRecipes", Codec.BOOLEAN),
            (s, v) -> s.automaticWallRecipes = v, s -> s.automaticWallRecipes)
        .documentation("Allow bench recipes on crafting walls. Upgrades and augments require a bench next to the outlet.").add()
        .append(new KeyedCodec<>("WirelessRange", Codec.INTEGER),
            (s, v) -> s.wirelessRange = Math.clamp(v, 1, 4096), s -> s.wirelessRange)
        .documentation("Wireless Link and Remote Control range in blocks. Endpoints must be strictly inside this distance.").add()
        .append(new KeyedCodec<>("ClockBlockDamage", Codec.BOOLEAN),
            (s, v) -> { s.clockBlockDamage = v; s.clockRuleSpecified = true; }, s -> s.clockBlockDamage)
        .documentation("Fire Essence clocks can damage nearby blocks. Enabled on new installations. Older configurations without this key keep block protection.").add()
        .append(new KeyedCodec<>("CaseSensitiveRoutes", Codec.BOOLEAN),
            (s, v) -> { s.caseSensitiveRoutes = v; s.routeCaseSpecified = true; }, s -> s.caseSensitiveRoutes)
        .documentation("Distinguish upper and lower case in station, gate and parcel destinations. Older configurations keep case-insensitive matching.").add()
        .append(new KeyedCodec<>("ChainCapacity", Codec.INTEGER),
            (s, v) -> s.chainCapacity = Math.clamp(v, 1, 64), s -> s.chainCapacity)
        .documentation("Maximum simultaneous loads per chain wheel. A lower setting lets existing cargo drain.").add()
        .append(new KeyedCodec<>("GaugeRestockSeconds", Codec.INTEGER),
            (s, v) -> s.gaugeRestockSeconds = Math.clamp(v, 1, 300), s -> s.gaugeRestockSeconds)
        .documentation("Interval in active seconds between automatic rear-store orders.").add()
        .append(new KeyedCodec<>("ElevatorRange", Codec.INTEGER),
            (s, v) -> s.elevatorRange = Math.clamp(v, 3, 384), s -> s.elevatorRange)
        .documentation("Maximum vertical distance from the pulley to a floor, subject to the world height and shaft clearance.").add()
        .append(new KeyedCodec<>("CartCouplingRange", Codec.INTEGER),
            (s, v) -> s.cartCouplingRange = Math.clamp(v, 1, 32), s -> s.cartCouplingRange)
        .documentation("Maximum distance between two parked Workshop Carts on a level straight.").add()
        .append(new KeyedCodec<>("RailMap", Codec.BOOLEAN),
            (s, v) -> s.railMap = v, s -> s.railMap)
        .documentation("Show loaded trains and named stops in map range. A held signal also reveals track markers for that gauge.").add()
        .append(new KeyedCodec<>("TrainAcceleration", Codec.INTEGER),
            (s, v) -> s.trainAcceleration = Math.clamp(v, 1, 32), s -> s.trainAcceleration)
        .documentation("Speed gained by a train per second in blocks per second. Timetables use the same rate approaching platforms.").add()
        .append(new KeyedCodec<>("TrainPassThroughBlocks", Codec.BOOLEAN),
            (s, v) -> s.trainPassThroughBlocks = v, s -> s.trainPassThroughBlocks)
        .documentation("Allow scheduled and driven trains to pass through scenery. Keep passenger space, moving machines and tool strokes clear.").add()
        .append(new KeyedCodec<>("TrainImpacts", Codec.BOOLEAN),
            (s, v) -> s.trainImpacts = v, s -> s.trainImpacts)
        .documentation("Above 5 blocks per second, trains strike and push people and creatures on the line. Disable to wait for them at all speeds.").add()
        .append(new KeyedCodec<>("TrainCrashes", Codec.BOOLEAN),
            (s, v) -> s.trainCrashes = v, s -> s.trainCrashes)
        .documentation("Unprotected collisions at speed derail both trains. Disable to hold trains before occupied track.").add()
        .append(new KeyedCodec<>("RequireTrainConductor", Codec.BOOLEAN),
            (s, v) -> s.requireTrainConductor = v, s -> s.requireTrainConductor)
        .documentation("Require a Burner or a seated creature at Train Controls for every timetable, including older routes. Manual and numbered lines remain available.").add()
        .append(new KeyedCodec<>("PrinterPlacementsPerPowder", Codec.INTEGER),
            (s, v) -> s.printerPlacementsPerPowder = Math.clamp(v, 0, 65535), s -> s.printerPlacementsPerPowder)
        .documentation("Successful survival placements per Boom Powder at a Blueprint Printer or Symmetry Mirror. Set to zero to disable fuel.").add()
        .append(new KeyedCodec<>("BlueprintGhosts", Codec.BOOLEAN),
            (s, v) -> s.blueprintGhosts = v, s -> s.blueprintGhosts)
        .documentation("Show the player a block-model preview at a printer or while holding a completed Blueprint.").add()
        .append(new KeyedCodec<>("NativeTrainGrids", Codec.BOOLEAN),
            (s, v) -> s.nativeTrainGrids = v, s -> s.nativeTrainGrids)
        .documentation("Experimental. Group plain carriage blocks on a transient native grid. Requires a compatible server and client.").add()
        .append(new KeyedCodec<>("PlacementPreviews", Codec.BOOLEAN),
            (s, v) -> s.placementPreviews = v, s -> s.placementPreviews)
        .documentation("Show the next aligned block and its direction to the player extending a row.").add()
        .append(new KeyedCodec<>("PlacementRange", Codec.INTEGER),
            (s, v) -> s.placementRange = Math.clamp(v, 0, 64), s -> s.placementRange)
        .documentation("Maximum distance to the next free position in an aligned row, in blocks. Zero disables row extension.").add()
        .append(new KeyedCodec<>("HauntWildHorses", Codec.BOOLEAN),
            (s, v) -> s.hauntWildHorses = v, s -> s.hauntWildHorses)
        .documentation("Allow haunting air to change an unclaimed wild adult horse into a skeleton horse.").add()
        .append(new KeyedCodec<>("FanWaterDamage", Codec.INTEGER),
            (s, v) -> s.fanWaterDamage = Math.clamp(v, 0, 100), s -> s.fanWaterDamage)
        .documentation("Water damage per washing air contact to exposed fire and frost elementals. Zero disables this effect.").add()
        .append(new KeyedCodec<>("OfflineDeployerWork", Codec.STRING),
            (s, v) -> s.offlineDeployerWork = switch (v) {
                case "Solo", "Always" -> v;
                default -> "Reviewed";
            }, s -> s.offlineDeployerWork)
        .documentation("Unreviewed Deployer sites while the builder is away. Solo permits local singleplayer, Reviewed needs approval, Always trusts all builders. A claim veto always blocks work.").add()
        .append(new KeyedCodec<>("HerdSizeLimit", Codec.INTEGER),
            (s, v) -> s.herdSizeLimit = Math.clamp(v, 0, 128), s -> s.herdSizeLimit)
        .documentation("Limit tamed livestock within eight blocks for paired Deployer meals. Zero allows individual feeding only.").add()
        .append(new KeyedCodec<>("GluedBearingReach", Codec.INTEGER),
            (s, v) -> s.gluedBearingReach = Math.clamp(v, 1, 2047), s -> s.gluedBearingReach)
        .documentation("Maximum distance out from a glued spindle hub, measured separately along and across its axis. The moving block budget still applies.").add()
        .append(new KeyedCodec<>("CartPickup", Codec.BOOLEAN),
            (s, v) -> s.cartPickup = v, s -> s.cartPickup)
        .documentation("Allow a wrench to pack a parked cart with its load. Empty frames and placement of existing packed carts remain available.").add()
        .append(new KeyedCodec<>("CopperWeatherSamples", Codec.INTEGER),
            (s, v) -> s.copperWeatherSamples = Math.clamp(v, 0, 10000), s -> s.copperWeatherSamples)
        .documentation("Average random selections per stage on an exposed copper roof. Zero disables weathering.").add()
        .append(new KeyedCodec<>("ZincVeins", Codec.INTEGER),
            (s, v) -> s.zincVeins = Math.clamp(v, 0, 12), s -> s.zincVeins)
        .documentation("Veins attempted per new 32-block terrain section. Set to zero to disable natural zinc.").add()
        .append(new KeyedCodec<>("ZincClusterSize", Codec.INTEGER),
            (s, v) -> s.zincClusterSize = Math.clamp(v, 1, 32), s -> s.zincClusterSize)
        .documentation("Maximum number of adjacent ore blocks in a zinc vein.").add()
        .append(new KeyedCodec<>("ZincMinHeight", Codec.INTEGER),
            (s, v) -> s.zincMinHeight = Math.clamp(v, 0, 319), s -> s.zincMinHeight)
        .documentation("Lowest world height where new zinc veins can form, inclusive.").add()
        .append(new KeyedCodec<>("ZincMaxHeight", Codec.INTEGER),
            (s, v) -> s.zincMaxHeight = Math.clamp(v, 0, 319), s -> s.zincMaxHeight)
        .documentation("Highest world height for zinc, inclusive. Below the minimum disables generation.").add()
        .append(new KeyedCodec<>("GuideFrameRate", Codec.INTEGER),
            (s, v) -> s.guideFrameRate = Math.clamp(v, 0, 30), s -> s.guideFrameRate)
        .documentation("Maximum private 3D lesson updates per second and reader. Zero keeps only the illustrated pages.").add()
        .append(new KeyedCodec<>("GuideStepSeconds", Codec.INTEGER),
            (s, v) -> s.guideStepSeconds = Math.clamp(v, 2, 45), s -> s.guideStepSeconds)
        .documentation("Seconds between Field Guide steps during automatic page playback.").add()
        .append(new KeyedCodec<>("Milestones", Codec.BOOLEAN),
            (s, v) -> s.milestones = v, s -> s.milestones)
        .documentation("Record per-character workshop milestones and show the journal in the Field Guide.").add()
        .append(new KeyedCodec<>("MilestoneNotifications", Codec.BOOLEAN),
            (s, v) -> s.milestoneNotifications = v, s -> s.milestoneNotifications)
        .documentation("Notify players of newly earned milestones. Readers can also mute these individually.").add()
        .append(new KeyedCodec<>("MachineAccess", Codec.BOOLEAN),
            (s, v) -> s.machineAccess = v, s -> s.machineAccess)
        .documentation("Allow server plugins to connect to workshop equipment on behalf of online players.").add()
        .append(new KeyedCodec<>("StockProgramBudget", Codec.INTEGER),
            (s, v) -> s.stockProgramBudget = Math.clamp(v, 0, 128), s -> s.stockProgramBudget)
        .documentation("Maximum stock program steps per server tick in each world. Zero suspends programs. Requires MachineAccess.").add()
        .append(new KeyedCodec<>("MachineWatchLimit", Codec.INTEGER),
            (s, v) -> s.machineWatchLimit = Math.clamp(v, 0, 4096), s -> s.machineWatchLimit)
        .documentation("Maximum simultaneous workshop subscriptions per world. Zero disables change notifications.").add()
        .append(new KeyedCodec<>("MachineSampleTicks", Codec.INTEGER),
            (s, v) -> s.machineSampleTicks = Math.clamp(v, 1, 300), s -> s.machineSampleTicks)
        .documentation("World ticks between samples sent to workshop subscriptions.").add()
        .append(new KeyedCodec<>("MachineControl", Codec.BOOLEAN),
            (s, v) -> s.machineControl = v, s -> s.machineControl)
        .documentation("Allow WorkshopAccess to operate machines through the normal player use checks. Disable for read-only connections.").add()
        .append(new KeyedCodec<>("CaptionRows", Codec.INTEGER),
            (s, v) -> s.captionRows = Math.clamp(v, 1, 4), s -> s.captionRows)
        .documentation("Maximum number of simultaneous sound captions per listener.").add()
        .append(new KeyedCodec<>("CaptionSeconds", Codec.INTEGER),
            (s, v) -> s.captionSeconds = Math.clamp(v, 1, 10), s -> s.captionSeconds)
        .documentation("How long a workshop sound caption stays visible after the last repeat.").add()
        .append(new KeyedCodec<>("BacktankMinutes", Codec.INTEGER),
            (s, v) -> s.backtankMinutes = Math.clamp(v, 1, 120), s -> s.backtankMinutes)
        .documentation("Base air capacity of an unmodified backtank, in minutes.").add()
        .append(new KeyedCodec<>("HelmetMinutes", Codec.INTEGER),
            (s, v) -> s.helmetMinutes = Math.clamp(v, 1, 120), s -> s.helmetMinutes)
        .documentation("Reserve air stored in each diving helmet, in minutes.").add()
        .append(new KeyedCodec<>("CapacityRuneMinutes", Codec.INTEGER),
            (s, v) -> s.capacityRuneMinutes = Math.clamp(v, 1, 60), s -> s.capacityRuneMinutes)
        .documentation("Extra air per Capacity Rune, in minutes. A tank accepts up to three.").add()
        .append(new KeyedCodec<>("CompressorPercent", Codec.INTEGER),
            (s, v) -> s.compressorPercent = Math.clamp(v, 1, 1000), s -> s.compressorPercent)
        .documentation("Percent of normal backtank refill speed at the same shaft RPM.").add()
        .append(new KeyedCodec<>("GripAirTenths", Codec.INTEGER),
            (s, v) -> s.gripAirTenths = Math.clamp(v, 1, 600), s -> s.gripAirTenths)
        .documentation("Tenths of a second of backtank air spent per successful Extension Grip action.").add()
        .append(new KeyedCodec<>("CannonAirTenths", Codec.INTEGER),
            (s, v) -> s.cannonAirTenths = Math.clamp(v, 1, 600), s -> s.cannonAirTenths)
        .documentation("Tenths of a second of backtank air spent per successful Potato Cannon shot.").add()
        .append(new KeyedCodec<>("ToolboxRange", Codec.INTEGER),
            (s, v) -> s.toolboxRange = Math.clamp(v, 6, 32), s -> s.toolboxRange)
        .documentation("Distance in blocks for linked refills and nearby toolbox shortcuts.").add()
        .append(new KeyedCodec<>("GripReach", Codec.INTEGER),
            (s, v) -> s.gripReach = Math.clamp(v, 6, 12), s -> s.gripReach)
        .documentation("Reach of a single Extension Grip in blocks.").add()
        .append(new KeyedCodec<>("PairedGripReach", Codec.INTEGER),
            (s, v) -> s.pairedGripReach = Math.clamp(v, 6, 12), KineticSettings::pairedGripReach)
        .documentation("Reach when both hands hold a grip. Never shorter than GripReach.").add()
        .append(new KeyedCodec<>("DisplayRange", Codec.INTEGER),
            (s, v) -> s.displayRange = Math.clamp(v, 1, 256), s -> s.displayRange)
        .documentation("Maximum distance from a Display Link to a board, number tube or indicator lamp in blocks.").add()
        .append(new KeyedCodec<>("PrinterIntervalTicks", Codec.INTEGER),
            (s, v) -> s.printerIntervalTicks = Math.clamp(v, 4, 300), s -> s.printerIntervalTicks)
        .documentation("Ticks between printer shots in Survival. The block must arrive before the next shot.").add()
        .append(new KeyedCodec<>("PrinterScanBudget", Codec.INTEGER),
            (s, v) -> s.printerScanBudget = Math.clamp(v, 1, 1024), s -> s.printerScanBudget)
        .documentation("Maximum planned cells the printer examines in one survival step, including skipped cells.").add()
        .append(new KeyedCodec<>("CreativePrintBudget", Codec.INTEGER),
            (s, v) -> s.creativePrintBudget = Math.clamp(v, 1, 1024), s -> s.creativePrintBudget)
        .documentation("Maximum planned cells per Creative placement step for both scrolls and printers.").add()
        .append(new KeyedCodec<>("PrinterCheckBudget", Codec.INTEGER),
            (s, v) -> s.printerCheckBudget = Math.clamp(v, 16, 4096), s -> s.printerCheckBudget)
        .documentation("Maximum planned cells checked per pass when previewing or confirming a print site.").add()
        .append(new KeyedCodec<>("SurveyReach", Codec.INTEGER),
            (s, v) -> s.surveyReach = Math.clamp(v, 8, 128), s -> s.surveyReach)
        .documentation("Distance in blocks to mark a survey corner, resize a face or aim a scroll.").add()
        .append(new KeyedCodec<>("SurveyCellsPerTick", Codec.INTEGER),
            (s, v) -> s.surveyCellsPerTick = Math.clamp(v, 64, 16384), s -> s.surveyCellsPerTick)
        .documentation("Cells to check per pass of a blueprint survey. Large selections take turns in the world queue.").add()
        .append(new KeyedCodec<>("MirrorRange", Codec.INTEGER),
            (s, v) -> s.mirrorRange = Math.clamp(v, 6, 128), s -> s.mirrorRange)
        .documentation("Radius of a live Symmetry Compass or Mirror in blocks.").add()
        .append(new KeyedCodec<>("BlueprintFileSlots", Codec.INTEGER),
            (s, v) -> s.blueprintFileSlots = Math.clamp(v, 1, 100), s -> s.blueprintFileSlots)
        .documentation("Private numbered drawing files per player. Reducing the limit leaves higher numbered files on disk.").add()
        .append(new KeyedCodec<>("SharedBlueprintSlots", Codec.INTEGER),
            (s, v) -> s.sharedBlueprintSlots = Math.clamp(v, 0, 100), s -> s.sharedBlueprintSlots)
        .documentation("Read-only drawing files on the shared shelf. Set to zero to hide the shelf.").add()
        .append(new KeyedCodec<>("RailCurveSpeed", Codec.INTEGER),
            (s, v) -> s.railCurveSpeed = Math.clamp(v, 1, 64), s -> s.railCurveSpeed)
        .documentation("Maximum ordinary train speed through level bends in blocks per second.").add()
        .append(new KeyedCodec<>("BoostedRailCurveSpeed", Codec.INTEGER),
            (s, v) -> s.boostedRailCurveSpeed = Math.clamp(v, 1, 64), s -> s.boostedRailCurveSpeed)
        .documentation("Maximum fueled or boosted train speed through level bends in blocks per second.").add()
        .append(new KeyedCodec<>("RailStorageFuel", Codec.BOOLEAN),
            (s, v) -> s.railStorageFuel = v, s -> s.railStorageFuel)
        .documentation("Trains can burn plain charcoal from onboard supplies without a Furnace Cart. Freight slots stay separate.").add()
        .append(new KeyedCodec<>("CartCoasting", Codec.BOOLEAN),
            (s, v) -> s.cartCoasting = v, s -> s.cartCoasting)
        .documentation("Unpowered carts roll from a push, slow down and stop. Disable to retain self-driving carts.").add()
        .append(new KeyedCodec<>("FurnaceCartOtherFuels", Codec.BOOLEAN),
            (s, v) -> s.furnaceCartOtherFuels = v, s -> s.furnaceCartOtherFuels)
        .documentation("Let a dedicated Furnace Cart burn other fuel items from its freight or the onboard holds. By default it uses plain Charcoal only.").add()
        .append(new KeyedCodec<>("RailTimedFuel", Codec.BOOLEAN),
            (s, v) -> s.railTimedFuel = v, s -> s.railTimedFuel)
        .documentation("Burn fuel by moving time. Disable for a fixed travel distance per charge.").add()
        .append(new KeyedCodec<>("RailFuelDistance", Codec.INTEGER),
            (s, v) -> s.railFuelDistance = Math.clamp(v, 1, 8192), s -> s.railFuelDistance)
        .documentation("Full-speed blocks per charcoal, up to 8192 stored per wagon. With timed fuel, 3200 at 40 blocks/s lasts 80 seconds in motion.").add()
        .append(new KeyedCodec<>("ControllerRailRange", Codec.INTEGER),
            (s, v) -> s.controllerRailRange = Math.clamp(v, 1, 64), s -> s.controllerRailRange)
        .documentation("Maximum number of aligned controller rails a direct feed reaches in each direction.").add()
        .append(new KeyedCodec<>("DriveSoundRange", Codec.INTEGER),
            (s, v) -> s.driveSoundRange = Math.clamp(v, 0, 32), s -> s.driveSoundRange)
        .documentation("Server radius for repeating drive sounds in blocks. Zero silences those sounds and their captions.").add()
        .append(new KeyedCodec<>("DriveSoundGroups", Codec.INTEGER),
            (s, v) -> s.driveSoundGroups = Math.clamp(v, 1, 16), s -> s.driveSoundGroups)
        .documentation("Maximum distinct nearby drive sounds per player. Nearest sources take priority.").add()
        .append(new KeyedCodec<>("RotationRingBudget", Codec.INTEGER),
            (s, v) -> s.rotationRingBudget = Math.clamp(v, 0, 64), s -> s.rotationRingBudget)
        .documentation("Maximum direction and speed rings per world tick. Zero disables them.").add()
        .append(new KeyedCodec<>("StressPuffBudget", Codec.INTEGER),
            (s, v) -> s.stressPuffBudget = Math.clamp(v, 0, 64), s -> s.stressPuffBudget)
        .documentation("Maximum overload and recovery particles per world tick. Zero disables them.").add()
        .append(new KeyedCodec<>("SpeedChangeLimit", Codec.INTEGER),
            (s, v) -> s.speedChangeLimit = Math.clamp(v, 0, 1024), s -> s.speedChangeLimit)
        .documentation("Starting, stopping or reversing a drive adds five points, decaying by one each tick. Drop it above this score with BreakOnDriveFault. Zero disables this check.").add()
        .afterDecode(s -> {
            // Config files written before the block damage option predate destructive clock bursts.
            if (!s.clockRuleSpecified) s.clockBlockDamage = false;
            if (!s.spillRuleSpecified) s.spillUnplaceableFluids = false;
            if (!s.routeCaseSpecified) s.caseSensitiveRoutes = false;
        })
        .build();

    private static volatile KineticSettings active = new KineticSettings();

    private int gogglesRange = 8;
    private boolean hoverWarnings = true;
    private String[] fixedBlocks = {};
    private int movingBlocks = BlockMotion.MAX_BLOCKS;
    private int chassisReach = 16;
    private int bearingRadius = 32;
    private int bearingHeight = 64;
    private int deliveryRange = 64;
    private int publicStockRange;
    private int gaugeExpirySeconds = 120;
    private int railSpeed = 28;
    private int boostedRailSpeed = 40;
    private int maxTrainLength = 128;
    private int maxTrainBogies = 20;
    private int trainSections = 96;
    private boolean wakeGateWorlds = true;

    private int pumpRange = 16;
    private boolean pumpFollowsRotation;

    private int tankCapacity = 8000;
    private int tankHeight = 32;

    private int hoseRange = 128;
    private int hoseThreshold = 10000;
    private int hoseScanRate = 1024;
    private boolean endlessWater = true;
    private boolean endlessLava = true;
    private boolean singleSourceWater;
    private boolean hoseDisposal = true;
    private boolean placeFluidSources = true;

    private int hoseFillLimit = 10000;

    private int precisionPasses = 5;
    private int precisionYieldPercent = 80;

    private boolean openPipeEnds = true;
    private boolean spillUnplaceableFluids = true;
    private boolean spillRuleSpecified;

    private boolean pipeReactions = true;

    private boolean boilerNeedsFlow;

    private int ropeLength = 384;
    private int pistonPoles = 64;
    private boolean pulleyPickup = true;

    private boolean naturalDrillingOnly;

    private boolean harvestWildPlants = true;

    private boolean movingToolContact = true;

    private int rollerDepth = 12;

    private int interfaceIdleTicks = 60;

    private double crankStaminaCost = .32;
    private int maxRotationSpeed = 256;
    private int moderateSpeed = 30;
    private int fastSpeed = 100;
    private int mediumStressImpact = 4;
    private int highStressImpact = 8;
    private int mediumCapacity = 256;
    private int highCapacity = 1024;
    private boolean stressEnabled = true;
    private int networkSizeLimit;
    private int maxBeltLength = 20;
    private int minimumSails = 8;
    private int sailsPerRpm = 8;
    private int windmillMaxRpm = 16;

    private Map<String, Double> impacts = Map.of();
    private Map<String, Double> capacities = Map.of();

    public DriveRules driveRules() {
        return new DriveRules(maxRotationSpeed, moderateSpeed, fastSpeed, stressEnabled, networkSizeLimit,
            impacts, capacities, driveSoundRange, driveSoundGroups);
    }

    private boolean breakOnDriveFault = true;

    private boolean creativeCrateAlwaysActive = true;

    private boolean automaticSawRecipes = true;

    private boolean automaticPacking = true;
    private boolean automaticMixing = true;
    private boolean automaticBrewing = true;

    private int fanRange = 20;
    private int fanProcessingTicks = 225;
    private int crushingDamage = 20;

    private boolean bulkPressing;
    private boolean bulkCutting;

    private int crushingBonus = 2;

    private int treeLimit = 2048;

    private boolean automaticWallRecipes = true;

    private int wirelessRange = 256;

    private boolean clockBlockDamage = true;
    private boolean clockRuleSpecified;
    private boolean caseSensitiveRoutes = true;
    private boolean routeCaseSpecified;

    private int chainCapacity = 20;
    private int gaugeRestockSeconds = 5;

    private int elevatorRange = 384;

    private int cartCouplingRange = 32;

    private boolean railMap = true;

    private int trainAcceleration = 3;

    private boolean trainPassThroughBlocks = true;

    private boolean trainImpacts = true;

    private boolean trainCrashes = true;

    private boolean requireTrainConductor;

    private int printerPlacementsPerPowder = 400;

    private boolean blueprintGhosts = true;

    private boolean nativeTrainGrids;

    private boolean placementPreviews = true;
    private int placementRange = 16;

    private boolean hauntWildHorses = true;
    private int fanWaterDamage = 2;

    private String offlineDeployerWork = "Solo";
    private int herdSizeLimit = 12;

    private int gluedBearingReach = 2047;

    private boolean cartPickup = true;

    private int copperWeatherSamples = 16;

    private int zincVeins = 1;
    private int zincClusterSize = 8;
    private int zincMinHeight = 8;
    private int zincMaxHeight = 95;

    private int guideFrameRate = 15;
    private int guideStepSeconds = 6;

    private boolean milestones = true;
    private boolean milestoneNotifications = true;

    private boolean machineAccess = true;
    private int stockProgramBudget = 8;
    private int machineWatchLimit = 256;
    private int machineSampleTicks = 6;

    private boolean machineControl = true;

    private int captionRows = 3;
    private int captionSeconds = 3;

    private int backtankMinutes = 15;
    private int helmetMinutes = 15;
    private int capacityRuneMinutes = 5;
    private int compressorPercent = 100;
    private int gripAirTenths = 9;
    private int cannonAirTenths = 45;

    private int toolboxRange = 10;
    private int gripReach = 10;
    private int pairedGripReach = 12;
    private int displayRange = 64;

    private int printerIntervalTicks = 15;
    private int printerScanBudget = 64;
    private int creativePrintBudget = 256;
    private int printerCheckBudget = 1024;

    private int surveyReach = 75;
    private int surveyCellsPerTick = 4096;
    private int mirrorRange = 50;

    private int blueprintFileSlots = 10;
    private int sharedBlueprintSlots = 10;

    private int railCurveSpeed = 14;
    private int boostedRailCurveSpeed = 20;

    private boolean railStorageFuel = true;
    private boolean cartCoasting = true;
    private boolean furnaceCartOtherFuels;
    private boolean railTimedFuel = true;
    private int railFuelDistance = 3200;
    private int controllerRailRange = 8;

    private int driveSoundRange = 16;
    private int driveSoundGroups = 5;
    private int rotationRingBudget = 8;
    private int stressPuffBudget = 12;
    private int speedChangeLimit = 128;

    static void use(KineticSettings settings, boolean newConfig) {
        if (newConfig && !settings.clockRuleSpecified) settings.clockBlockDamage = true;
        if (newConfig && !settings.spillRuleSpecified) settings.spillUnplaceableFluids = true;
        if (newConfig && !settings.routeCaseSpecified) settings.caseSensitiveRoutes = true;
        active = settings;
        DriveRules.install(settings.driveRules());
        MovementRules.install(settings.movementRules());
    }
    public boolean caseSensitiveRoutes() { return caseSensitiveRoutes; }
    public int pumpRange() { return pumpRange; }
    public boolean pumpFollowsRotation() { return pumpFollowsRotation; }
    public int tankCapacity() { return tankCapacity; }
    public int tankHeight() { return tankHeight; }
    public int hoseRange() { return hoseRange; }
    public int hoseThreshold() { return hoseThreshold; }
    public int hoseScanRate() { return hoseScanRate; }
    public boolean endlessWater() { return endlessWater; }
    public boolean endlessLava() { return endlessLava; }
    public boolean singleSourceWater() { return singleSourceWater; }
    public boolean hoseDisposal() { return hoseDisposal; }
    public boolean placeFluidSources() { return placeFluidSources; }
    public int hoseFillLimit() { return hoseFillLimit; }
    public int precisionPasses() { return precisionPasses; }
    public int precisionYieldPercent() { return precisionYieldPercent; }
    public boolean openPipeEnds() { return openPipeEnds; }
    public boolean spillUnplaceableFluids() { return spillUnplaceableFluids; }
    public boolean pipeReactions() { return pipeReactions; }
    public boolean boilerNeedsFlow() { return boilerNeedsFlow; }
    public int ropeLength() { return ropeLength; }
    public int pistonPoles() { return pistonPoles; }
    public boolean pulleyPickup() { return pulleyPickup; }
    public boolean naturalDrillingOnly() { return naturalDrillingOnly; }
    public boolean harvestWildPlants() { return harvestWildPlants; }
    public boolean movingToolContact() { return movingToolContact; }
    public int rollerDepth() { return rollerDepth; }
    public int interfaceIdleTicks() { return interfaceIdleTicks; }
    public float crankStaminaCost() { return (float) crankStaminaCost; }
    public int maxRotationSpeed() { return maxRotationSpeed; }
    public int moderateSpeed() { return moderateSpeed; }
    public int fastSpeed() { return Math.max(moderateSpeed + 1, fastSpeed); }
    public int mediumStressImpact() { return mediumStressImpact; }
    public int highStressImpact() { return Math.max(mediumStressImpact + 1, highStressImpact); }
    public int mediumCapacity() { return mediumCapacity; }
    public int highCapacity() { return Math.max(mediumCapacity + 1, highCapacity); }
    public boolean stressEnabled() { return stressEnabled; }
    public int networkSizeLimit() { return networkSizeLimit; }
    public int maxBeltLength() { return maxBeltLength; }
    public int minimumSails() { return minimumSails; }
    public int sailsPerRpm() { return sailsPerRpm; }
    public int windmillMaxRpm() { return windmillMaxRpm; }
    public boolean breakOnDriveFault() { return breakOnDriveFault; }
    public boolean creativeCrateAlwaysActive() { return creativeCrateAlwaysActive; }
    public boolean automaticSawRecipes() { return automaticSawRecipes; }
    public boolean automaticPacking() { return automaticPacking; }
    public boolean automaticMixing() { return automaticMixing; }
    public boolean automaticBrewing() { return automaticBrewing; }
    public int fanRange() { return fanRange; }
    public int fanProcessingTicks() { return fanProcessingTicks; }
    public int crushingDamage() { return crushingDamage; }
    public boolean bulkPressing() { return bulkPressing; }
    public boolean bulkCutting() { return bulkCutting; }
    public int crushingBonus() { return crushingBonus; }
    public int treeLimit() { return treeLimit; }
    public boolean automaticWallRecipes() { return automaticWallRecipes; }
    public int wirelessRange() { return wirelessRange; }
    public boolean clockBlockDamage() { return clockBlockDamage; }
    public int chainCapacity() { return chainCapacity; }
    public int gaugeRestockSeconds() { return gaugeRestockSeconds; }
    public int elevatorRange() { return elevatorRange; }
    public int cartCouplingRange() { return cartCouplingRange; }
    public boolean railMap() { return railMap; }
    public int trainAcceleration() { return trainAcceleration; }
    public boolean trainPassThroughBlocks() { return trainPassThroughBlocks; }
    public boolean trainImpacts() { return trainImpacts; }
    public boolean trainCrashes() { return trainCrashes; }
    public boolean requireTrainConductor() { return requireTrainConductor; }
    public int printerPlacementsPerPowder() { return printerPlacementsPerPowder; }
    public boolean blueprintGhosts() { return blueprintGhosts; }
    public boolean nativeTrainGrids() { return nativeTrainGrids; }
    public boolean placementPreviews() { return placementPreviews; }
    public int placementRange() { return placementRange; }
    public boolean hauntWildHorses() { return hauntWildHorses; }
    public int fanWaterDamage() { return fanWaterDamage; }
    public boolean offlineDeployerWork() {
        return "Always".equals(offlineDeployerWork)
            || "Solo".equals(offlineDeployerWork) && Options.getOptionSet() != null && Options.getOptionSet().has(Options.SINGLEPLAYER);
    }

    public int herdSizeLimit() { return herdSizeLimit; }
    public int gluedBearingReach() { return gluedBearingReach; }
    public boolean cartPickup() { return cartPickup; }
    public int copperWeatherSamples() { return copperWeatherSamples; }
    public int zincVeins() { return zincVeins; }
    public int zincClusterSize() { return zincClusterSize; }
    public int zincMinHeight() { return zincMinHeight; }
    public int zincMaxHeight() { return zincMaxHeight; }
    public int guideFrameRate() { return guideFrameRate; }
    public int guideStepSeconds() { return guideStepSeconds; }
    public boolean milestones() { return milestones; }
    public boolean milestoneNotifications() { return milestoneNotifications; }
    public boolean machineAccess() { return machineAccess; }
    public int stockProgramBudget() { return machineAccess ? stockProgramBudget : 0; }
    public int machineWatchLimit() { return machineWatchLimit; }
    public int machineSampleTicks() { return machineSampleTicks; }
    public boolean machineControl() { return machineControl; }
    public int captionRows() { return captionRows; }
    public int captionSeconds() { return captionSeconds; }
    public int backtankMinutes() { return backtankMinutes; }
    public int helmetMinutes() { return helmetMinutes; }
    public int capacityRuneMinutes() { return capacityRuneMinutes; }
    public int compressorPercent() { return compressorPercent; }
    public int gripAirTenths() { return gripAirTenths; }
    public int cannonAirTenths() { return cannonAirTenths; }
    public int toolboxRange() { return toolboxRange; }
    public int gripReach() { return gripReach; }
    public int pairedGripReach() { return Math.max(gripReach, pairedGripReach); }
    public int displayRange() { return displayRange; }
    public int printerIntervalTicks() { return printerIntervalTicks; }
    public int printerScanBudget() { return printerScanBudget; }
    public int creativePrintBudget() { return creativePrintBudget; }
    public int printerCheckBudget() { return printerCheckBudget; }
    public int surveyReach() { return surveyReach; }
    public int surveyCellsPerTick() { return surveyCellsPerTick; }
    public int mirrorRange() { return mirrorRange; }
    public int blueprintFileSlots() { return blueprintFileSlots; }
    public int sharedBlueprintSlots() { return sharedBlueprintSlots; }
    public int railCurveSpeed() { return railCurveSpeed; }
    public int boostedRailCurveSpeed() { return boostedRailCurveSpeed; }
    public boolean railStorageFuel() { return railStorageFuel; }
    public boolean cartCoasting() { return cartCoasting; }
    public boolean furnaceCartOtherFuels() { return furnaceCartOtherFuels; }
    public boolean railTimedFuel() { return railTimedFuel; }
    public int railFuelDistance() { return railFuelDistance; }
    public int controllerRailRange() { return controllerRailRange; }
    public int driveSoundRange() { return driveSoundRange; }
    public int driveSoundGroups() { return driveSoundGroups; }
    public int rotationRingBudget() { return rotationRingBudget; }
    public int stressPuffBudget() { return stressPuffBudget; }
    public int speedChangeLimit() { return speedChangeLimit; }
    public static KineticSettings current() { return active; }
    public int gogglesRange() { return gogglesRange; }
    public boolean hoverWarnings() { return hoverWarnings; }
    public MovementRules movementRules() { return new MovementRules(fixedBlocks); }
    public int movingBlocks() { return movingBlocks; }
    public int chassisReach() { return chassisReach; }
    public int bearingRadius() { return bearingRadius; }
    public int bearingHeight() { return bearingHeight; }
    public int deliveryRange() { return deliveryRange; }
    public int publicStockRange() { return publicStockRange; }
    public int maxTrainLength() { return maxTrainLength; }
    public int maxTrainBogies() { return maxTrainBogies; }
    public int trainSections() { return trainSections; }
    public boolean wakeGateWorlds() { return wakeGateWorlds && trainSections > 0; }
    public int railSpeed() { return railSpeed; }
    public int boostedRailSpeed() { return Math.max(railSpeed, boostedRailSpeed); }
    public int gaugeExpirySeconds() { return gaugeExpirySeconds; }
}
