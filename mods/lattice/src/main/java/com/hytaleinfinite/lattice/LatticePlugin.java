package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.List;
import java.util.Set;

public final class LatticePlugin extends JavaPlugin {
    private final com.hypixel.hytale.server.core.util.Config<LatticeSettings> settings=withConfig("Lattice",LatticeSettings.CODEC);
    private final com.hypixel.hytale.server.core.util.Config<ExplosionRecipes> explosions=withConfig("Explosions",ExplosionRecipes.CODEC);
    private final com.hypixel.hytale.server.core.util.Config<FluidReactions> reactions=withConfig("Reactions",FluidReactions.CODEC);
    private final com.hypixel.hytale.server.core.util.Config<EntropyRecipe.Book> entropy=withConfig("Entropy",EntropyRecipe.Book.CODEC);
    private final com.hypixel.hytale.server.core.util.Config<PanelTheme.Preferences> themes=
        withConfig("Themes",PanelTheme.Preferences.CODEC);
    private Networks.Tracker tracker;

    public LatticePlugin(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        LatticeSettings.load(settings);
        EntropyRecipe.load(entropy);
        FluidReactions.load(reactions);
        ExplosionRecipes.load(explosions);
        PanelTheme.load(themes);
        LatticeAddons.setup();
        LatticeProgress.setup(this);
        FleeceDye.setup(this);
        TerminalShortcuts.setup(this);
        getCommandRegistry().registerCommand(new LatticeCommand(settings,themes,getDataDirectory()));
        getCodecRegistry(com.hypixel.hytale.server.core.asset.type.blocktick.config.RandomTickProcedure.CODEC)
            .register("LatticeGrowth",PrismGrowth.class,PrismGrowth.CODEC);
        var registry = getChunkStoreRegistry();
        registry.registerSystem(new ChunkTrace());
        Device.type = registry.registerComponent(Device.class, "LatticeDevice", Device.CODEC);
        Power.type = registry.registerComponent(Power.class, "LatticeEnergy", Power.CODEC);
        EnergyLookup.registerComponent(Power.type);
        EnergyLookup.registerProvider(TunnelPorts::energy);
        EnergyLookup.registerProvider(GridInlet::find);
        ItemLookup.registerComponent(Device.type);
        FluidLookup.registerComponent(Device.type);
        getCodecRegistry(Interaction.CODEC).register("LatticeLabUse",LabUse.class,LabUse.CODEC);
        ItemMetadataValidation.registerCodec(LabUse.MODE);
        ItemMetadataValidation.registerCodec(LabUse.AREA);
        ItemMetadataValidation.registerCodec(LabUse.SAVE);
        ItemMetadataValidation.registerCodec(SpatialContents.KEY);
        ItemMetadataValidation.registerCodec(SpatialContents.SERIAL);
        ItemMetadataValidation.registerCodec(ManualGrid.KEY);
        ItemMetadataValidation.registerCodec(Power.INCOMING);
        MachineSignals.inventories();
        SignalInputs.register("Lattice_Spatial_IO_Port");
        SignalInputs.register("Lattice_IO_Port",MachineSignals::signal);
        SignalInputs.register("Lattice_Pattern_Provider",MachineSignals::signal);
        SignalInputs.register("Lattice_Pulse_Charge");
        ItemMetadataValidation.registerCodec(Quantum.KEY);
        ItemMetadataValidation.registerCodec(ProcessSheet.KEY);
        ItemMetadataValidation.registerCodec(PoweredTools.SELECTED);
        ItemMetadataValidation.registerCodec(Engraving.LETTERS);
        ItemMetadataValidation.registerCodec(Cell.KEY);
        ItemMetadataValidation.registerCodec(Cell.CHEST_CASE);
        ItemMetadataValidation.registerCodec(ExternalStorage.LIQUID);
        ItemMetadataValidation.registerCodec(ResourceStack.WRAPPED);
        ItemMetadataValidation.registerCodec(Settings.KEY);
        ItemMetadataValidation.registerCodec(UpgradeKit.KEY);
        MachineControls.register("Lattice_Crank", (world,x,y,z) -> Machines.turnCrank(Device.at(world,x,y,z))>0);
        ItemMetadataValidation.registerCodec(Crafting.RECIPE);
        ItemMetadataValidation.registerCodec(RecipePattern.KEY);
        ItemMetadataValidation.registerCodec(Handheld.EXTENDED);
        ItemMetadataValidation.registerCodec(Handheld.AUXILIARY);
        ItemMetadataValidation.registerCodec(Handheld.ADDRESS);
        ItemMetadataValidation.registerCodec(Handheld.POSITION);
        getCodecRegistry(Interaction.CODEC).register("LatticeHandheld", Handheld.class, Handheld.CODEC);
        getCodecRegistry(Interaction.CODEC).register("LatticeResearch",Researcher.class,Researcher.CODEC);
        Meteorites.setup(this);
        SpatialPocket.setup(this);
        SkyTank.setup(this);
        PaintLayer.setup(this);
        getCodecRegistry(Interaction.CODEC).register("LatticeFaceUse",Monitor.class,Monitor.CODEC);
        NetworkAnchors.setup(this);
        ReleasedOrders.setup(this);
        FacadeView.register(this);
        getEntityStoreRegistry().registerSystem(new WaterReactions());
        getEntityStoreRegistry().registerSystem(new BlastReactions());
        getEntityStoreRegistry().registerSystem(new ToolActions());
        getEntityStoreRegistry().registerSystem(new PlaneHarvest());
        getEntityStoreRegistry().registerSystem(new PhaseLoot());
        getEntityStoreRegistry().registerSystem(new PhaseLoot.Release());
        getEntityStoreRegistry().registerSystem(new PhaseYield());
        getEntityStoreRegistry().registerSystem(new DevicePlacement());
        registry.registerSystem(tracker = new Networks.Tracker());
        registry.registerSystem(new Networks.Neighbours());
        registry.registerSystem(new Networks.Replacement<>(Device.type) {});
        registry.registerSystem(new Networks.Replacement<>(Power.type) {});
        registry.registerSystem(new ScatterOnBreak<>(Device.type, Device::breakDrops,true) {});
        registry.registerSystem(new KeepEnergy<>(Power.type, Set.of(
            "Lattice_Controller", "Lattice_Energy_Acceptor", "Lattice_Energy_Cell", "Lattice_Dense_Energy_Cell",
            "Lattice_Charger", "Lattice_Inscriber", "Lattice_Crank", "Lattice_Vibration_Chamber",
            "Lattice_Growth_Accelerator", "Lattice_Cell_Chest", "Lattice_Resonance_Generator"), Power::set) {
                @Override protected void restoreEnergy(Power block,ItemStack source,long total) {
                    // Early playtests could drop a Controller with a 16,000 E reserve.
                    // Do not truncate that stored energy when the player places it again.
                    if (source.getItemId().equals("Lattice_Controller") && ItemEnergy.get(source)>block.getCapacity()) {
                        block.reserve.capacity=16000;
                        total=Math.min(16000,ItemEnergy.get(source));
                    }
                    block.restore(source,total);
                }
                @Override protected boolean carriesContents(Power block) { return block.fraction()!=0; }
                @Override protected java.util.function.UnaryOperator<ItemStack> captureEnergy(
                        Power block,com.hytaleinfinite.api.energy.EnergyStorage storage) {
                    var charge=super.captureEnergy(block,storage);
                    int fraction=block.fraction();
                    return fraction==0 ? charge : stack->Power.balance(charge.apply(stack),fraction);
                }
            });
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this, Console.class, "LatticeConsole", Console::open);
        for (String id : List.of("Import_Bus", "Export_Bus", "Storage_Bus", "Fluid_Import_Bus", "Fluid_Export_Bus", "Formation_Plane", "Annihilation_Plane"))
            SignalInputs.register("Lattice_" + id,MachineSignals::signal);
        for (String id : List.of("Toggle_Bus", "Inverted_Toggle_Bus"))
            SignalInputs.register("Lattice_" + id, (world,x,y,z,before,after) -> {
                if ((before == 0) != (after == 0)) Networks.switchChanged(world);
            });
        for (var housing:Tuning.MEDIA) {
            SignalInputs.register("Lattice_"+housing);
            SignalOutputs.register("Lattice_"+housing,(world,x,y,z)->{
                var d=Device.at(world,x,y,z);
                if (d==null || !d.medium().equals("Signal_Tunnel")) return new SignalOutputs.Output(0,null);
                return new SignalOutputs.Output(d.mode==1 ? d.signal() : 0,d.face);
            });
        }
        for (String cable : List.of("Glass_Cable","Covered_Cable","Smart_Cable","Covered_Dense_Cable","Smart_Dense_Cable")) {
            SignalInputs.register("Lattice_"+cable,MachineSignals::signal);
            SignalOutputs.register("Lattice_"+cable,(world,x,y,z)->EmitterPattern.faces(Device.at(world,x,y,z)));
        }
        for (String id : List.of("Level_Emitter", "Energy_Emitter", "Light_Detector"))
            SignalOutputs.register("Lattice_" + id, (world,x,y,z) -> {
                Device d = Device.at(world, x,y,z);
                return new SignalOutputs.Output(d==null ? 0 : d.signal(), null);
            });
    }

    private Runnable removeToolAction;
    private Runnable removeExchange;
    private Runnable removeCharger;
    private Runnable removeTooltips;
    private Runnable removeReader;
    private Runnable removeLabCatalog;
    private Runnable removePressMotion;
    private Runnable removeSurfaceTextures;

    @Override protected void shutdown() {
        if (removeToolAction!=null) removeToolAction.run();
        if (removeExchange!=null) removeExchange.run();
        if (removeCharger!=null) removeCharger.run();
        if (removeTooltips!=null) removeTooltips.run();
        if (removeReader!=null) removeReader.run();
        if (removeLabCatalog!=null) removeLabCatalog.run();
        if (removePressMotion!=null) removePressMotion.run();
        if (removeSurfaceTextures!=null) removeSurfaceTextures.run();
    }

    @Override protected void start() {
        FacadeFinishes.start();
        removeSurfaceTextures=SurfaceTextures.start();
        removeTooltips=CellTooltips.start();
        removeLabCatalog=LabCatalog.start();
        removePressMotion=InscriberCycle.syncMotion();
        PlaneRunes.connect();
        removeCharger=Rechargeable.register(PoweredTools::rechargeable);
        removeToolAction=DispensedItems.registerUse(PoweredTools::dispense);
        removeExchange=DispensedItems.registerExchange(VesselUse::exchange);
        WorldTicks.register(tracker::tick);
        WorldTicks.register(tracker::machines);
        WorldTicks.register(WaterReactions::tick);
        WorldTicks.register(CompassHud::tick);
        BridgePorts.setup(this);
        Inspector.register(LatticeReadout::inspect);
        removeReader=Inspector.registerReader(LatticeReadout::read);
    }
}
