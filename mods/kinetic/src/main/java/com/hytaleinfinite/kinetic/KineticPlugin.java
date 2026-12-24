package com.hytaleinfinite.kinetic;

import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.util.Config;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticChain;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.BeltInteraction;
import com.hytaleinfinite.kinetic.belt.BeltRiders;
import com.hytaleinfinite.kinetic.belt.BeltRouting;
import com.hytaleinfinite.kinetic.belt.BeltUseInteraction;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.belt.CarriedBelt;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.fan.Fan;
import com.hytaleinfinite.kinetic.fan.Fans;
import com.hytaleinfinite.kinetic.fluid.FillingStations;
import com.hytaleinfinite.kinetic.fluid.FluidValves;
import com.hytaleinfinite.kinetic.fluid.HosePulleys;
import com.hytaleinfinite.kinetic.fluid.KineticTanks;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.steam.SteamPower;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.bearing.MaskUpdates;
import com.hytaleinfinite.kinetic.fan.FanNozzles;
import com.hytaleinfinite.kinetic.farm.FarmSupplies;
import com.hytaleinfinite.kinetic.gadgets.Gadgets;
import com.hytaleinfinite.kinetic.machine.ProductionControls;
import com.hytaleinfinite.kinetic.tutorial.FieldGuide;
import com.hytaleinfinite.kinetic.blueprint.Blueprints;
import com.hytaleinfinite.kinetic.conveyor.ChainConveyors;
import com.hytaleinfinite.kinetic.elevator.CabinFrames;
import com.hytaleinfinite.kinetic.elevator.CabinGlue;
import com.hytaleinfinite.kinetic.elevator.Elevators;
import com.hytaleinfinite.kinetic.freight.FreightSystem;
import com.hytaleinfinite.kinetic.freight.StockMarketSystem;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.rail.RailSeatTargets;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TrackBuilder;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.motion.LinearMotion;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.vault.ItemVaults;
import com.hytaleinfinite.kinetic.fluid.MechanicalPumps;
import com.hytaleinfinite.kinetic.building.Cladding;
import com.hytaleinfinite.kinetic.fluid.PipeFluids;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.logistics.ChuteUse;
import com.hytaleinfinite.kinetic.logistics.Chutes;
import com.hytaleinfinite.kinetic.logistics.Depot;
import com.hytaleinfinite.kinetic.logistics.DepotInteraction;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.logistics.SupplyCrate;
import com.hytaleinfinite.kinetic.logistics.ThresholdSwitches;
import com.hytaleinfinite.kinetic.machine.Crushers;
import com.hytaleinfinite.kinetic.machine.CrushingDrops;
import com.hytaleinfinite.kinetic.machine.CrushingWheel;
import com.hytaleinfinite.kinetic.machine.Drill;
import com.hytaleinfinite.kinetic.machine.Drills;
import com.hytaleinfinite.kinetic.machine.HarvestSeed;
import com.hytaleinfinite.kinetic.machine.Harvester;
import com.hytaleinfinite.kinetic.machine.MountedMachines;
import com.hytaleinfinite.kinetic.machine.Saw;
import com.hytaleinfinite.kinetic.machine.SawInteraction;
import com.hytaleinfinite.kinetic.machine.Saws;
import com.hytaleinfinite.kinetic.machine.Millstone;
import com.hytaleinfinite.kinetic.machine.MillstoneInteraction;
import com.hytaleinfinite.kinetic.machine.Millstones;
import com.hytaleinfinite.kinetic.machine.Press;
import com.hytaleinfinite.kinetic.machine.Presses;
import com.hytaleinfinite.kinetic.mixing.Basin;
import com.hytaleinfinite.kinetic.mixing.BasinInteraction;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.mixing.Burner;
import com.hytaleinfinite.kinetic.mixing.BurnerInteraction;
import com.hytaleinfinite.kinetic.mixing.Burners;
import com.hytaleinfinite.kinetic.mixing.CarriedProduction;
import com.hytaleinfinite.kinetic.mixing.Mixer;
import com.hytaleinfinite.kinetic.mixing.Mixers;
import com.hytaleinfinite.kinetic.power.CrankInteraction;
import com.hytaleinfinite.kinetic.power.DriveEffects;
import com.hytaleinfinite.kinetic.gadgets.DriveFaults;
import com.hytaleinfinite.kinetic.power.Dynamo;
import com.hytaleinfinite.kinetic.power.DynamoTicker;
import com.hytaleinfinite.kinetic.power.EnclosedDrives;
import com.hytaleinfinite.kinetic.power.HandCrank;
import com.hytaleinfinite.kinetic.power.HandCranks;
import com.hytaleinfinite.kinetic.power.Sequencer;
import com.hytaleinfinite.kinetic.power.ShiftInteraction;
import com.hytaleinfinite.kinetic.power.SpeedController;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import com.hytaleinfinite.kinetic.power.WaterWheel;
import com.hytaleinfinite.kinetic.power.WaterWheels;
import com.hytaleinfinite.kinetic.power.CanvasLanding;
import com.hytaleinfinite.kinetic.power.Windmill;
import com.hytaleinfinite.kinetic.power.WindmillInteraction;
import com.hytaleinfinite.kinetic.power.Windmills;
import com.hytaleinfinite.kinetic.ui.ControllerPage;
import com.hytaleinfinite.kinetic.ui.FeedPage;
import com.hytaleinfinite.kinetic.ui.FreightScreen;
import com.hytaleinfinite.kinetic.ui.StockMarketPage;
import com.hytaleinfinite.kinetic.ui.MotorSpeedPage;
import com.hytaleinfinite.kinetic.ui.PulsePage;
import com.hytaleinfinite.kinetic.ui.SequencerPage;
import javax.annotation.Nonnull;

/**
 * Infinite Kinetic: rotational power. Its shafts, cogwheels, gearboxes and motors are plain block
 * data on the Infinite API's rotation networks; blocks with behaviour of their own register here:
 * the dynamo, which turns rotation into the API's energy for any mod's machines; the hand crank and
 * the water wheel and the windmill, which set their own speed; the motor's speed screen; the millstone, the
 * press, the drill and the crushing wheels, the machines it drives; the depot, where a press finds its work; the mixer, with the basin
 * it mixes in and the burner that heats that; the chute, which carries items down into machines and
 * chests; and the belt, which carries them along.
 */
public final class KineticPlugin extends JavaPlugin {
    // The config loader also decodes an empty document for a first install.
    private final boolean newConfig = java.nio.file.Files.notExists(getDataDirectory().resolve("Kinetic.json"));
    private final Config<KineticSettings> settings = withConfig("Kinetic", KineticSettings.CODEC);
    private ComponentType<ChunkStore, Dynamo> dynamoType;
    private ComponentType<ChunkStore, HandCrank> crankType;
    private ComponentType<ChunkStore, Sequencer> sequencerType;
    private ComponentType<ChunkStore, WaterWheel> wheelType;
    private ComponentType<ChunkStore, Windmill> windmillType;
    private ComponentType<ChunkStore, Millstone> millstoneType;
    private ComponentType<ChunkStore, Press> pressType;
    private ComponentType<ChunkStore, Drill> drillType;
    private ComponentType<ChunkStore, Saw> sawType;
    private ComponentType<ChunkStore, Harvester> harvesterType;
    private ComponentType<ChunkStore, CrushingWheel> crushingWheelType;
    private ComponentType<ChunkStore, Depot> depotType;
    private ComponentType<ChunkStore, Chute> chuteType;
    private ComponentType<ChunkStore, Belt> beltType;
    private ComponentType<ChunkStore, Fan> fanType;
    private ComponentType<ChunkStore, Mixer> mixerType;
    private ComponentType<ChunkStore, Basin> basinType;
    private ComponentType<ChunkStore, Burner> burnerType;

    public KineticPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        KineticSettings.use(settings.get(), newConfig);
        settings.save().join();
        getCommandRegistry().registerCommand(new KineticCommand());
        SignalFittings.register("Kinetic", "Riveted", "Verdigris", "Steel", "Lacquer", "Gilt", "Porcelain");
        com.hytaleinfinite.kinetic.worldgen.ZincVeins.setup(this);
        BeltRouting.setup(this);
        sequencerType = getChunkStoreRegistry().registerComponent(Sequencer.class, Sequencer.ID, Sequencer.CODEC);
        Sequencer.register(sequencerType);
        SignalInputs.register("Kinetic_Adjustable_Chain_Drive", KineticChain::signal);
        SignalInputs.register("Kinetic_Clutch", ShiftInteraction::signal);
        SignalInputs.register("Kinetic_Gearshift", ShiftInteraction::signal);
        SignalInputs.register("Kinetic_Sequenced_Gearshift", Sequencer::signal);
        SpeedController.register(getChunkStoreRegistry().registerComponent(SpeedController.class, SpeedController.ID, SpeedController.CODEC));
        dynamoType = getChunkStoreRegistry().registerComponent(Dynamo.class, Dynamo.ID, Dynamo.CODEC);
        EnergyLookup.registerComponent(dynamoType);
        crankType = getChunkStoreRegistry().registerComponent(HandCrank.class, HandCrank.ID, HandCrank.CODEC);
        wheelType = getChunkStoreRegistry().registerComponent(WaterWheel.class, WaterWheel.ID, WaterWheel.CODEC);
        windmillType = getChunkStoreRegistry().registerComponent(Windmill.class, Windmill.ID, Windmill.CODEC);
        millstoneType = getChunkStoreRegistry().registerComponent(Millstone.class, Millstone.ID, Millstone.CODEC);
        ItemLookup.registerComponent(millstoneType);
        pressType = getChunkStoreRegistry().registerComponent(Press.class, Press.ID, Press.CODEC);
        drillType = getChunkStoreRegistry().registerComponent(Drill.class, Drill.ID, Drill.CODEC);
        sawType = getChunkStoreRegistry().registerComponent(Saw.class, Saw.ID, Saw.CODEC);
        ItemLookup.registerProvider(Saws::port);
        harvesterType = getChunkStoreRegistry().registerComponent(Harvester.class, Harvester.ID, Harvester.CODEC);
        crushingWheelType = getChunkStoreRegistry().registerComponent(CrushingWheel.class, CrushingWheel.ID, CrushingWheel.CODEC);
        ItemLookup.registerProvider(Crushers::port);
        getEntityStoreRegistry().registerSystem(new CrushingDrops());
        depotType = getChunkStoreRegistry().registerComponent(Depot.class, Depot.ID, Depot.CODEC);
        ItemLookup.registerComponent(depotType);
        chuteType = getChunkStoreRegistry().registerComponent(Chute.class, Chute.ID, Chute.CODEC);
        Chutes.setup();
        Chutes.registerStock(chuteType);
        getCodecRegistry(Interaction.CODEC).register(ChuteUse.ID, ChuteUse.class, ChuteUse.CODEC);
        com.hytaleinfinite.api.ui.BlockScreen.register(FeedPage.ID, FeedPage::open);
        ItemLookup.registerComponent(chuteType);
        SignalInputs.register("Kinetic_Smart_Chute", Chutes::signal);
        SupplyCrate.setup(this);
        ThresholdSwitches.setup(this);
        KineticTanks.setup(this);
        FluidValves.setup(this);
        Deployers.setup(this);
        DriveFaults.setup(this);
        MechanicalCrafters.setup(this);
        ItemVaults.setup(this);
        FillingStations.setup(this);
        HosePulleys.setup(this);
        MechanicalPumps.setup(this);
        Controls.setup(this);
        EnclosedDrives.setup();
        ValveHandle.setup(this);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, PulsePage.class, PulsePage.ID, PulsePage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, FeedPage.class, FeedPage.ID, FeedPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, FreightScreen.class, FreightScreen.ID, FreightScreen::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, StockMarketPage.class, StockMarketPage.ID, StockMarketPage::open);
        beltType = getChunkStoreRegistry().registerComponent(Belt.class, Belt.ID, Belt.CODEC);
        CarriedBelt.setup(beltType);
        ItemLookup.registerProvider(Belts::port);
        ItemLookup.registerWorktops(Belts::worktop);
        ItemLookup.registerOpen(Belts::open);
        Depots.registerStorage();
        ItemLookup.registerOpen(Depots::open);
        fanType = getChunkStoreRegistry().registerComponent(Fan.class, Fan.ID, Fan.CODEC);
        mixerType = getChunkStoreRegistry().registerComponent(Mixer.class, Mixer.ID, Mixer.CODEC);
        basinType = getChunkStoreRegistry().registerComponent(Basin.class, Basin.ID, Basin.CODEC);
        ItemLookup.registerComponent(basinType);
        Basins.setup(basinType);
        SteamPower.setup(this);
        Instruments.setup(this);
        LinearMotion.setup(this);
        Bonds.setup(this);
        Blocks.onReplaced(Bonds::replaced);
        Bearings.setup(this);
        Handling.setup(this);
        FreightSystem.setup(this);
        StockMarketSystem.setup(this);
        ChainConveyors.setup(this);
        Railways.setup(this);
        RailSeatTargets.setup(this);
        Elevators.setup(this);
        CabinFrames.setup();
        // Rebuild corners from their neighbours after rotation, reflection or staged printing.
        Blocks.registerJoining(id -> id.startsWith("Kinetic_") || id.endsWith("_Stairs")
            || id.endsWith("_Roof") || id.contains("_Roof_"));
        Cladding.setup(this);
        getCodecRegistry(Interaction.CODEC).register(CabinGlue.ID, CabinGlue.class, CabinGlue.CODEC);
        CabinGlue.setup();
        MobileWorkshop.setup(this);
        MountedMachines.setup(harvesterType);
        WorkshopKit.setup(this);
        Blueprints.setup(this);
        FanNozzles.setup(this);
        burnerType = getChunkStoreRegistry().registerComponent(Burner.class, Burner.ID, Burner.CODEC);
        ItemLookup.registerComponent(burnerType);
        IdleStock.register(burnerType, false, burner -> burner.left() == 0 && burner.headwear().isEmpty()
            && !burner.fixed(), "Kinetic_Burner");
        CarriedProduction.setup(mixerType, pressType, basinType, millstoneType, crankType);
        CarriedComponent.register("Kinetic_Sequenced_Gearshift", sequencerType);
        CarriedProduction.transport(fanType, chuteType);
        CarriedComponent.register("Kinetic_Burner", burnerType);
        CarriedComponent.register("Kinetic_Crushing_Wheel", crushingWheelType);
        FarmSupplies.setup(this);
        ProductionControls.setup();
        FieldGuide.setup(this);
        com.hytaleinfinite.kinetic.journal.MilestoneTracker.setup(this);
        com.hytaleinfinite.kinetic.workshop.WorkshopAccess.setup(this);
        getCodecRegistry(Interaction.CODEC).register(CrankInteraction.ID, CrankInteraction.class, CrankInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(ShiftInteraction.ID, ShiftInteraction.class, ShiftInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(MillstoneInteraction.ID, MillstoneInteraction.class, MillstoneInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(SawInteraction.ID, SawInteraction.class, SawInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(DepotInteraction.ID, DepotInteraction.class, DepotInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(BeltInteraction.ID, BeltInteraction.class, BeltInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(BeltUseInteraction.ID, BeltUseInteraction.class, BeltUseInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(BasinInteraction.ID, BasinInteraction.class, BasinInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(BurnerInteraction.ID, BurnerInteraction.class, BurnerInteraction.CODEC);
        getCodecRegistry(Interaction.CODEC).register(WindmillInteraction.ID, WindmillInteraction.class, WindmillInteraction.CODEC);
        WrenchInteraction.register(BeltBuilder::wrench);
        WrenchInteraction.register(Windmills::wrench);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, MotorSpeedPage.class, MotorSpeedPage.ID, MotorSpeedPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, ControllerPage.class, ControllerPage.ID, ControllerPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, SequencerPage.class, SequencerPage.ID, SequencerPage::open);
        Gadgets.setup(this);
        registerSystems();
    }

    @Override
    protected void start() {
        FarmSupplies.registerPlants();
        com.hytaleinfinite.kinetic.journal.MilestoneTracker.start();
        com.hytaleinfinite.kinetic.power.DriveRatings.start();
        Railways.start();
        PipeFluids.start();
        Cladding.start();
        WorkshopKit.start();
        MaskUpdates.start();
        Gadgets.start();
    }

    // Register trackers before saved stores load. Asset lookups and packet hooks stay in start().
    private void registerSystems() {
        com.hytaleinfinite.kinetic.journal.MilestoneTracker.systems(this);
        // One subclass per system: the server registers systems by class.
        BlockTracker sequencers = new BlockTracker(sequencerType) {};
        getChunkStoreRegistry().registerSystem(sequencers);
        WorldTicks.register(world -> Sequencer.tick(world, sequencers));

        BlockTracker dynamos = new BlockTracker(dynamoType) {};
        getChunkStoreRegistry().registerSystem(dynamos);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(dynamoType) {});
        DynamoTicker ticker = new DynamoTicker(dynamoType, dynamos);
        WorldTicks.register(ticker::tick);

        BlockTracker cranks = new BlockTracker(crankType) {};
        getChunkStoreRegistry().registerSystem(cranks);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(crankType) {});
        HandCranks handCranks = new HandCranks(crankType, cranks);
        WorldTicks.register(handCranks::tick);
        var effects = new DriveEffects();
        KineticNetworks.onChange(effects);
        WorldTicks.register(effects::tick);

        BlockTracker wheels = new BlockTracker(wheelType) {};
        getChunkStoreRegistry().registerSystem(wheels);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(wheelType) {});
        WaterWheels waterWheels = new WaterWheels(wheelType, wheels);
        WorldTicks.register(waterWheels::tick);

        BlockTracker windmills = new BlockTracker(windmillType) {};
        getChunkStoreRegistry().registerSystem(windmills);
        getChunkStoreRegistry().registerSystem(new Windmills.Breaking(windmillType));
        getEntityStoreRegistry().registerSystem(new CanvasLanding());
        Windmills turning = new Windmills(windmillType, windmills);
        WorldTicks.register(turning::tick);
        Inspector.register(Windmills::inspect);

        BlockTracker millstones = new BlockTracker(millstoneType) {};
        getChunkStoreRegistry().registerSystem(millstones);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(millstoneType) {});
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(millstoneType, Millstone::contents, true) {});
        Millstones grinding = new Millstones(millstoneType, millstones);
        WorldTicks.register(grinding::tick);
        Inspector.register(Millstones::inspect);

        BlockTracker presses = new BlockTracker(pressType) {};
        getChunkStoreRegistry().registerSystem(presses);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(pressType) {});
        Presses pressing = new Presses(pressType, presses);
        WorldTicks.register(pressing::tick);
        Inspector.register(Presses::inspect);

        BlockTracker drills = new BlockTracker(drillType) {};
        getChunkStoreRegistry().registerSystem(drills);
        Drills drilling = new Drills(drillType, drills);
        WorldTicks.register(drilling::tick);
        Inspector.register(Drills::inspect);

        BlockTracker saws = new BlockTracker(sawType) {};
        getChunkStoreRegistry().registerSystem(saws);
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(sawType, Saw::contents) {});
        WorldTicks.register(new Saws(sawType, saws)::tick);
        Inspector.register(Saws::inspect);

        BlockTracker heads = new BlockTracker(harvesterType) {};
        getChunkStoreRegistry().registerSystem(heads);
        getEntityStoreRegistry().registerSystem(new HarvestSeed());
        WorldTicks.register(world -> Harvester.tick(world, heads));
        Inspector.register(Harvester::inspect);
        BlockTracker crushingWheels = new BlockTracker(crushingWheelType) {};
        getChunkStoreRegistry().registerSystem(crushingWheels);
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(crushingWheelType, CrushingWheel::contents, true) {});
        Crushers crushing = new Crushers(crushingWheelType, crushingWheels);
        WorldTicks.register(crushing::tick);
        Inspector.register(Crushers::inspect);

        Deployers.start(this);
        DriveFaults.start(this);
        MechanicalCrafters.start(this);
        ItemVaults.start(this);
        Handling.start(this);
        FreightSystem.start(this);
        StockMarketSystem.start(this);
        ChainConveyors.start(this);
        Bonds.start();
        Railways.systems(this);
        TrackBuilder.start(this);
        FillingStations.start(this);
        // After the presses, which say what they have to do on the depots; before the chutes, which take what's left.
        BlockTracker depots = new BlockTracker(depotType) {};
        getChunkStoreRegistry().registerSystem(depots);
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(depotType, Depot::contents) {});
        Depots holding = new Depots(depotType, depots);
        WorldTicks.register(holding::tick);
        Inspector.register(Depots::inspect);

        // Likewise.
        BlockTracker belts = new BlockTracker(beltType) {};
        getChunkStoreRegistry().registerSystem(belts);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(beltType) {});
        getChunkStoreRegistry().registerSystem(new Belts.Breaking(beltType));
        getEntityStoreRegistry().registerSystem(new BeltBuilder.ShaftPlacing());
        Belts running = new Belts(beltType, belts);
        BeltRouting.start(this);
        ThresholdSwitches.start(this);
        KineticTanks.start(this);
        FluidValves.start(this);
        HosePulleys.start(this);
        MechanicalPumps.start(this);
        Controls.start(this);
        ValveHandle.start(this);
        WorldTicks.register(running::tick);
        WorldTicks.register(BeltBuilder::tick);
        WorldTicks.register(BeltRiders::tick);
        Inspector.register(Belts::inspect);

        // After the belts and depots: things on them are washed or cooked where they've got to.
        BlockTracker fans = new BlockTracker(fanType) {};
        getChunkStoreRegistry().registerSystem(fans);
        Fans blowing = new Fans(fanType, fans);
        WorldTicks.register(blowing::tick);
        Inspector.register(Fans::inspect);

        // After the belts and depots, which the basins pour out onto.
        BlockTracker burners = new BlockTracker(burnerType) {};
        getChunkStoreRegistry().registerSystem(burners);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(burnerType) {});
        Burners burning = new Burners(burnerType, burners);
        WorldTicks.register(burning::tick);
        SteamPower.start(this);
        Instruments.start(this);
        LinearMotion.start(this);
        MobileWorkshop.start(this);
        Elevators.start(this);
        WorkshopKit.systems(this);
        Blueprints.start(this);
        getEntityStoreRegistry().registerSystem(new MaskUpdates());
        Bearings.start(this);
        FanNozzles.start(this);
        Gadgets.systems(this);
        Inspector.register(Burners::inspect);

        BlockTracker basins = new BlockTracker(basinType) {};
        getChunkStoreRegistry().registerSystem(basins);
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(basinType, Basin::contents, true) {});
        Basins holdingToMix = new Basins(basinType, basins);
        WorldTicks.register(holdingToMix::tick);
        Inspector.register(Basins::inspect);

        BlockTracker mixers = new BlockTracker(mixerType) {};
        getChunkStoreRegistry().registerSystem(mixers);
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(mixerType) {});
        Mixers mixing = new Mixers(mixerType, mixers);
        WorldTicks.register(mixing::tick);
        Inspector.register(Mixers::inspect);

        BlockTracker chutes = new BlockTracker(chuteType) {};
        getEntityStoreRegistry().registerSystem(new SupplyCrate.Placing());
        getChunkStoreRegistry().registerSystem(chutes);
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(chuteType, Chute::contents, true) {});
        Chutes carrying = new Chutes(chuteType, chutes);
        WorldTicks.register(carrying::tick);
        Inspector.register(Chutes::inspect);
        com.hytaleinfinite.kinetic.workshop.WorkshopAccess.start();
    }

    @Override
    protected void shutdown() {
        Deployers.shutdown();
        com.hytaleinfinite.kinetic.rail.CartWorks.shutdown();
        RailSeatTargets.shutdown();
        MaskUpdates.shutdown();
        com.hytaleinfinite.kinetic.power.DriveRatings.shutdown();
        com.hytaleinfinite.kinetic.workshop.DivingVision.shutdown();
        com.hytaleinfinite.kinetic.workshop.SoundCaptions.shutdown();
    }
}
