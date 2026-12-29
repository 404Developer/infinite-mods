package com.hytaleinfinite.circuitry;

import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.signal.SignalFittings;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.journal.CircuitryGoals;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.duct.IndustrialDucts;
import com.hytaleinfinite.circuitry.reactor.Reactors;
import com.hytaleinfinite.circuitry.ui.PlantPage;
import com.hytaleinfinite.circuitry.forge.AtomicForges;
import com.hytaleinfinite.circuitry.storage.IndustrialStorage;
import com.hytaleinfinite.circuitry.suit.PoweredSuit;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.energy.CarriedPower;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.energy.SolarPanels;
import com.hytaleinfinite.circuitry.fluid.FluidAttachments;
import com.hytaleinfinite.circuitry.fluid.FluidTransport;
import com.hytaleinfinite.circuitry.fluid.IndustrialFlow;
import com.hytaleinfinite.circuitry.fluid.Pumps;
import com.hytaleinfinite.circuitry.machine.CompactGenerators;
import com.hytaleinfinite.circuitry.machine.CompostBin;
import com.hytaleinfinite.circuitry.companion.SkyCocoon;
import com.hytaleinfinite.circuitry.machine.FluidProcessors;
import com.hytaleinfinite.circuitry.machine.IndustrialDoors;
import com.hytaleinfinite.circuitry.machine.IndustrialLights;
import com.hytaleinfinite.circuitry.machine.HangarDoors;
import com.hytaleinfinite.circuitry.machine.MachinePaint;
import com.hytaleinfinite.circuitry.machine.MachineFinishes;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.PressurePlate;
import com.hytaleinfinite.circuitry.machine.AssemblyVariants;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.machine.SteamTurbines;
import com.hytaleinfinite.circuitry.ui.SteamTurbinePage;
import com.hytaleinfinite.circuitry.ui.FieldPage;
import com.hytaleinfinite.circuitry.ui.CropPickerPage;
import com.hytaleinfinite.circuitry.ui.ProcessingPage;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import com.hytaleinfinite.circuitry.ui.ChargeStationPage;
import com.hytaleinfinite.circuitry.ui.DronePage;
import com.hytaleinfinite.circuitry.machine.Generator;
import com.hytaleinfinite.circuitry.machine.Generators;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.MachineReadings;
import com.hytaleinfinite.circuitry.machine.PlacedBlockTracker;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.circuitry.monitor.MachineReaders;
import com.hytaleinfinite.circuitry.transport.Transport;
import com.hytaleinfinite.circuitry.ui.BatteryPage;
import com.hytaleinfinite.circuitry.ui.FuelGeneratorPage;
import com.hytaleinfinite.circuitry.ui.FurnacePage;
import com.hytaleinfinite.circuitry.ui.GeneratorPage;
import com.hytaleinfinite.circuitry.ui.LargeBatteryPage;
import com.hytaleinfinite.circuitry.ui.LargeGeneratorPage;
import com.hytaleinfinite.circuitry.ui.PulverizerPage;
import com.hytaleinfinite.circuitry.ui.SolarPage;
import com.hytaleinfinite.circuitry.ui.WorkshopPage;
import java.util.Set;
import javax.annotation.Nonnull;

/** Infinite Circuitry: electric power. */
public final class CircuitryPlugin extends JavaPlugin {
    private static final String BATTERY = "Circuitry_Battery";
    private static final String GENERATOR = "Circuitry_Fuel_Generator";
    private static final String LARGE_GENERATOR = "Circuitry_Large_Generator";
    private static final String FURNACE = "Circuitry_Powered_Furnace";
    private static final String PULVERIZER = "Circuitry_Pulverizer";

    private ComponentType<ChunkStore, Battery> batteryType;
    private ComponentType<ChunkStore, Generator> generatorType;
    private ComponentType<ChunkStore, PoweredMachine> machineType;

    public CircuitryPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        SignalFittings.register("Circuitry", "Enamel", "Graphite", "Hazard", "Marine", "Violet", "Jade");
        Transport.setup(this);
        IndustrialFlow.setup(this);
        Pumps.setup(this);
        FluidAttachments.setup(this);
        FluidTransport.setup(this);
        MachineReaders.setup(this);
        Cores.setup();
        FluidContainers.register("Turbofuel", "Turbofuel");
        FluidContainers.register("SulfuricAcid", "Sulfuric Acid");
        FluidContainers.register("SheolFire", "Sheol Fire");
        FluidContainers.register("MineralSlurry", "Mineral Slurry");
        FluidContainers.register("SiliconWash", "Silicon Wash");
        FluidContainers.register("StrangeMatter", "Strange Matter");
        AssemblyVariants.setup();
        MiningMachines.setup(this);
        ChargeStations.setup(this);
        PoweredSuit.setup(this);
        Augmentations.setup(this);
        CircuitryGoals.setup(this);
        AtomicForges.setup(this);
        IndustrialStorage.setup(this);
        Transmission.register(this);
        SolarPanels.setup(this);
        CreativePower.setup(this);
        CompactGenerators.setup(this);
        CompostBin.setup(this);
        SkyCocoon.setup(this);
        SteamTurbines.setup(this);
        FieldMachines.setup(this);
        PressurePlate.setup(this);
        FluidProcessors.setup(this);
        var fixtures = IndustrialLights.setup(this);
        MachinePaint.setup(this);
        HangarDoors.setup(this);
        IndustrialDoors.setup(this, fixtures);
        IndustrialDucts.setup(this);
        ArcaneMachines.setup(this);
        Reactors.setup(this);
        Accelerators.setup(this);
        PlantPage.setup(this);
        SignalInputs.register("Circuitry_Powered_Furnace");
        SignalInputs.register("Circuitry_Pulverizer");
        SignalInputs.register("Circuitry_Grinder");
        SignalInputs.register("Circuitry_Assembler");
        SignalInputs.register(WorkshopPage.FOUNDRY);
        SignalInputs.register(WorkshopPage.CENTRIFUGE);
        SignalInputs.register(PoweredMachine.SPLICER);
        batteryType = getChunkStoreRegistry().registerComponent(Battery.class, Battery.ID, Battery.CODEC);
        generatorType = getChunkStoreRegistry().registerComponent(Generator.class, Generator.ID, Generator.CODEC);
        machineType = getChunkStoreRegistry().registerComponent(PoweredMachine.class, PoweredMachine.ID, PoweredMachine.CODEC);
        for (var id : Set.of(BATTERY, Batteries.HIGH_CAPACITY, Batteries.LARGE)) CarriedPower.register(id, batteryType, Battery.CODEC);
        for (var id : Set.of(GENERATOR, LARGE_GENERATOR)) CarriedPower.register(id, generatorType, Generator.CODEC);
        for (var id : Set.of(FURNACE, PULVERIZER, WorkshopPage.GRINDER, WorkshopPage.ASSEMBLER,
                WorkshopPage.FOUNDRY, WorkshopPage.CENTRIFUGE, PoweredMachine.SPLICER)) CarriedPower.register(id, machineType, PoweredMachine.CODEC);
        for (var tier : Set.of("Cable", "Advanced_Cable", "Ultimate_Cable")) {
            CarriedPower.registerCable("Circuitry_" + tier);
            CarriedPower.registerCable("Circuitry_Framed_" + tier);
            CarriedPower.registerCable("Circuitry_" + tier + "_Duct");
        }
        EnergyLookup.registerComponent(batteryType);
        ItemLookup.registerComponent(batteryType);
        EnergyLookup.registerComponent(generatorType);
        EnergyLookup.registerComponent(machineType);
        ItemLookup.registerComponent(generatorType);
        FluidLookup.registerComponent(generatorType);
        SignalInputs.register(LARGE_GENERATOR);
        SignalInputs.register(Batteries.LARGE);
        SignalInputs.register(Batteries.HIGH_CAPACITY);
        ItemLookup.registerComponent(machineType);
        FluidLookup.registerComponent(machineType);
        MachineReadings.setup();
        MachineModule.setup(this);
        Inspector.register(Batteries::inspect);
        Inspector.register(Generators::inspect);
        Inspector.register(PoweredMachines::inspect);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, BatteryPage.class, BatteryPage.ID, BatteryPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, GeneratorPage.class, GeneratorPage.ID, GeneratorPage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, PulverizerPage.class, PulverizerPage.ID, PulverizerPage::open);
        BlockScreen.register(ProcessingPage.REFINERY, ProcessingPage::refinery);
        BlockScreen.register(FluidProcessors.TAINTED, ProcessingPage::refinery);
        BlockScreen.register(ProcessingPage.CHILLER, ProcessingPage::chiller);
        BlockScreen.register(MiningPage.DRILL, MiningPage::drill);
        BlockScreen.register(MiningPage.LASER, MiningPage::laser);
        BlockScreen.register(DronePage.ID, DronePage::open);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, ChargeStationPage.class, ChargeStationPage.ID, ChargeStationPage::placed);
        BlockScreen.register(SteamTurbinePage.ID, SteamTurbinePage::open);
        BlockScreen.register(FieldPage.BREAKER, FieldPage::breaker);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, CropPickerPage.class, CropPickerPage.ID, CropPickerPage::placed);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, FieldPage.class, FieldPage.PLACER, FieldPage::placed);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, FieldPage.class, FieldPage.CUTTER, FieldPage::placed);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, FieldPage.class, FieldPage.FERTILIZER, FieldPage::placed);
        BlockScreen.register(SolarPage.ID, SolarPage::open);
        BlockScreen.register(LargeBatteryPage.ID, LargeBatteryPage::open);
        BlockScreen.register(LargeGeneratorPage.ID, LargeGeneratorPage::open);
        BlockScreen.register(FuelGeneratorPage.BIO, FuelGeneratorPage::openBio);
        BlockScreen.register(FuelGeneratorPage.LAVA, FuelGeneratorPage::openLava);
        BlockScreen.register(FurnacePage.ID, FurnacePage::open);
        BlockScreen.register(WorkshopPage.GRINDER, WorkshopPage::grinder);
        BlockScreen.register(WorkshopPage.ASSEMBLER, WorkshopPage::assembler);
        BlockScreen.register(WorkshopPage.FOUNDRY, WorkshopPage::foundry);
        BlockScreen.register(WorkshopPage.CENTRIFUGE, WorkshopPage::centrifuge);
        BlockScreen.register(PoweredMachine.SPLICER, WorkshopPage::splicer);
        registerSystems();
    }

    private Runnable removeCharger;

    @Override
    protected void shutdown() {
        if (removeCharger != null) removeCharger.run();
    }

    @Override
    protected void start() {
        removeCharger = Rechargeable.register(Equipment::rechargeable);
        MachineFinishes.start();
    }

    // Only the finish variants require live assets. Register systems before world stores load.
    private void registerSystems() {
        Transport.start(this);
        Pumps.start(this);
        FluidAttachments.start(this);
        FluidTransport.start(this);
        LineOwners.start(this);
        MachineReaders.start(this);
        MiningMachines.start(this);
        ChargeStations.start(this);
        PoweredSuit.start(this);
        Augmentations.start(this);
        AtomicForges.start(this);
        IndustrialStorage.start(this);
        Transmission.start(this);
        SolarPanels.start(this);
        CreativePower.start(this);
        CompactGenerators.start(this);
        CompostBin.start(this);
        SkyCocoon.start(this);
        FieldMachines.start(this);
        FluidProcessors.start(this);
        IndustrialLights.start(this);
        IndustrialDoors.start();
        HangarDoors.start(this);
        IndustrialDucts.start(this);
        ArcaneMachines.start(this);
        Reactors.start(this);
        Accelerators.start(this);
        // One subclass per system: the server registers systems by class.
        getChunkStoreRegistry().registerSystem(new PlacedBlockTracker.PortableCharge(batteryType));
        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(batteryType) {});
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(batteryType, Battery::contents, true) {});
        getChunkStoreRegistry().registerSystem(new KeepEnergy<>(batteryType,
            Set.of(BATTERY, Batteries.HIGH_CAPACITY, Batteries.LARGE), Battery::setEnergy) {
            @Override
            protected long restoreCapacity(Battery block, EnergyStorage storage) {
                return block.portableCapacity();
            }
        });
        BlockTracker batteryTracker = new BlockTracker(batteryType) {};
        getChunkStoreRegistry().registerSystem(batteryTracker);
        Batteries batteries = new Batteries(batteryType, batteryTracker);
        WorldTicks.register(batteries::tick);

        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(generatorType) {});
        getChunkStoreRegistry().registerSystem(new KeepEnergy<>(generatorType, Set.of(GENERATOR, LARGE_GENERATOR), Generator::restoreEnergy) {
            @Override protected long restoreCapacity(Generator block, EnergyStorage storage) {
                return block.portableCapacity();
            }
        });
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(generatorType, Generator::contents, true) {});
        BlockTracker generatorTracker = new BlockTracker(generatorType) {};
        getChunkStoreRegistry().registerSystem(generatorTracker);
        Generators generators = new Generators(generatorType, generatorTracker);
        WorldTicks.register(generators::tick);
        SteamTurbines.start(this);

        getChunkStoreRegistry().registerSystem(new BlockConfigSync<>(machineType) {});
        getChunkStoreRegistry().registerSystem(new KeepEnergy<>(machineType,
            Set.of(FURNACE, PULVERIZER, WorkshopPage.GRINDER, WorkshopPage.ASSEMBLER,
                WorkshopPage.FOUNDRY, WorkshopPage.CENTRIFUGE, PoweredMachine.SPLICER), PoweredMachine::restoreEnergy) {
            @Override
            protected long restoreCapacity(PoweredMachine block, EnergyStorage storage) {
                return block.portableCapacity();
            }
        });
        getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(machineType, PoweredMachine::contents, true) {});
        BlockTracker machineTracker = new PlacedBlockTracker<>(machineType, Set.of(PoweredMachine.SPLICER, PULVERIZER)) {
            @Override protected void installed(PoweredMachine block, com.hypixel.hytale.server.core.inventory.ItemStack stack,
                                               java.util.UUID builder) {
                block.installedBy(builder);
            }
        };
        getChunkStoreRegistry().registerSystem(machineTracker);
        PoweredMachines machines = new PoweredMachines(machineType, machineTracker, MachineModule.track(this));
        WorldTicks.register(machines::tick);
    }
}
