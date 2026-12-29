package com.hytaleinfinite.rootstock;

import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;

public final class RootstockPlugin extends JavaPlugin {
    private final com.hypixel.hytale.server.core.util.Config<Settings> config=withConfig("Rootstock",Settings.CODEC);
    private Machines machines;
    private Fields fields;
    private Frost frost;
    private RecordPlayer.Driver records;
    private Runnable removeHand,removeGrowth;
    public RootstockPlugin(JavaPluginInit init) { super(init); }
    @Override protected void setup() {
        Settings.live=config.get();
        config.save().join();
        getCodecRegistry(com.hypixel.hytale.server.core.asset.type.item.config.container.ItemDropContainer.CODEC)
            .register("RootstockBonus",Settings.Bonus.class,Settings.Bonus.CODEC);
        var registry=getChunkStoreRegistry();
        GraftStation.type=registry.registerComponent(GraftStation.class,"RootstockStation",GraftStation.CODEC);
        Power.type=registry.registerComponent(Power.class,"RootstockPower",Power.CODEC);
        GrowingConditions.Moisture.type=registry.registerComponent(GrowingConditions.Moisture.class,
            "RootstockMoisture",GrowingConditions.Moisture.CODEC);
        Fields.Accelerator.type=registry.registerComponent(Fields.Accelerator.class,"RootstockAccelerator",Fields.Accelerator.CODEC);
        Frost.Sheet.type=registry.registerComponent(Frost.Sheet.class,"RootstockFrost",Frost.Sheet.CODEC);
        registry.registerSystem(frost=new Frost());
        ItemLookup.registerComponent(GraftStation.type);
        RecordPlayer.type=registry.registerComponent(RecordPlayer.class,"RootstockPlayer",RecordPlayer.CODEC);
        ItemLookup.registerComponent(RecordPlayer.type);
        registry.registerSystem(records=new RecordPlayer.Driver());
        registry.registerSystem(new ScatterOnBreak<>(RecordPlayer.type,RecordPlayer::drops){});
        com.hytaleinfinite.api.signal.SignalOutputs.register(RecordPlayer.BLOCK,RecordPlayer::sample);
        getCodecRegistry(Interaction.CODEC).register("RootstockRecord",RecordPlayer.Use.class,RecordPlayer.Use.CODEC);
        EnergyLookup.registerComponent(Power.type);
        Absorption.type=getEntityStoreRegistry().registerComponent(Absorption.class,"RootstockAbsorption",Absorption.CODEC);
        ReturningSpear.Pending.type=getEntityStoreRegistry().registerComponent(ReturningSpear.Pending.class,
            "RootstockThrownSpear",ReturningSpear.Pending.CODEC);
        EssenceUse.Reserve.type=getEntityStoreRegistry().registerComponent(EssenceUse.Reserve.class,"RootstockExperience",EssenceUse.Reserve.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockRead",FieldGuide.class,FieldGuide.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockEssence",EssenceUse.class,EssenceUse.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockFish",Fishing.class,Fishing.CODEC);
        FishingLine.Link.type=getEntityStoreRegistry().registerComponent(FishingLine.Link.class,FishingLine.Link::new);
        getEntityStoreRegistry().registerSystem(new FishingLine());
        ExperienceBottle.Shot.type=getEntityStoreRegistry().registerComponent(ExperienceBottle.Shot.class,ExperienceBottle.Shot::new);
        getCodecRegistry(Interaction.CODEC).register("RootstockBottle",ExperienceBottle.class,ExperienceBottle.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockSplash",ExperienceBottle.Splash.class,ExperienceBottle.Splash.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockWater",WateringCan.class,WateringCan.CODEC);
        ItemMetadataValidation.registerCodec(WateringCan.MODE);
        ItemMetadataValidation.registerCodec(ToolAim.RIGHT);
        ItemMetadataValidation.registerCodec(ToolAim.FORWARD);
        getCodecRegistry(Interaction.CODEC).register("RootstockAim",ToolAim.class,ToolAim.CODEC);
        ItemMetadataValidation.registerCodec(Grafts.SOCKETS);
        ItemMetadataValidation.registerCodec(Grafts.MAGIC);
        ItemMetadataValidation.registerCodec(Grafts.SPELL_LEVEL);
        ItemMetadataValidation.registerCodec(Grafts.CHARGE);
        getCodecRegistry(Interaction.CODEC).register("RootstockUse",ToolUse.class,ToolUse.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockRank",Volley.Rank.class,Volley.Rank.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockBolt",Volley.Bolt.class,Volley.Bolt.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockThrow",ReturningSpear.class,ReturningSpear.CODEC);
        getCodecRegistry(Interaction.CODEC).register("RootstockVolley",Volley.class,Volley.CODEC);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(this,Workbench.class,"RootstockPage",Workbench::open);
        registry.registerSystem(machines=new Machines());
        registry.registerSystem(new ScatterOnBreak<>(GraftStation.type,GraftStation::drops){});
        var boosts=new BlockTracker(Fields.Accelerator.type){};
        registry.registerSystem(boosts);
        var beds=new Fields.Beds();
        registry.registerSystem(beds);
        registry.registerSystem(new Fields.Irrigation());
        registry.registerSystem(fields=new Fields(boosts,beds));
        for(String s:Catalog.STATIONS) SignalInputs.register("Rootstock_"+s);
        getEntityStoreRegistry().registerSystem(new Harvest());
        getEntityStoreRegistry().registerSystem(new Souls());
        getEntityStoreRegistry().registerSystem(new Combat());
        getEntityStoreRegistry().registerSystem(new Combat.BlastShield());
        getEntityStoreRegistry().registerSystem(new Combat.Mining());
        getEntityStoreRegistry().registerSystem(new Combat.Fortune());
        getEntityStoreRegistry().registerSystem(new Wearables());
        Deposits.setup(this);
    }
    private Runnable removeExperience;
    @Override protected void shutdown() {
        if(removeExperience!=null) removeExperience.run();
        if(removeHand!=null) removeHand.run();
        if(removeGrowth!=null) removeGrowth.run();
    }
    @Override protected void start() {
        Catalog.refresh();
        WorkbenchRecipes.register();
        Fields.registerBeds();
        removeHand=FieldHand.register();
        removeExperience=com.hytaleinfinite.api.entity.ExperienceProvider.register(new PersonalExperience());
        removeGrowth=com.hytaleinfinite.api.world.CropGrowth.register(Catalog.CROPS.keySet(),Fields::machineSet);
        WorldTicks.register(machines::tick);
        WorldTicks.register(fields::tick);
        WorldTicks.register(frost::tick);
        WorldTicks.register(records::tick);
        WorldTicks.register(ExperienceBottle::tick);
        WorldTicks.register(Fishing::tick);
        WorldTicks.register(ReturningSpear::tick);
        WorldTicks.register(Wearables::tick);
        Inspector.register(Fields::inspect);
        Inspector.register((world,x,y,z,lines)->{
            var s=GraftStation.at(world,x,y,z);
            if(s!=null) lines.add(Catalog.title(s.kind)+"   /   "+s.status);
        });
    }
}
