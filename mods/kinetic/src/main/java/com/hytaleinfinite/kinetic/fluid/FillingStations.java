package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3d;

/** Canister transfers, animation and sound are driven by the same world tick. */
public final class FillingStations {
    private static final ItemDisplays DISPLAYS = new ItemDisplays();

    private FillingStations() {}

    public static void setup(KineticPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new TeaHaste());
        LiquidMeasure.registerDrink("Kinetic_Honey_Bottle", "Honey");
        LiquidMeasure.registerDrink("Kinetic_Hot_Chocolate", "Chocolate");
        LiquidMeasure.registerDrink("Kinetic_Builders_Tea", "BuildersTea");
        var registry = plugin.getChunkStoreRegistry();
        GardenVessel.type = registry.registerComponent(GardenVessel.class, "KineticGardenVessel", GardenVessel.CODEC);
        FluidLookup.registerComponent(GardenVessel.type);
        Spout.type = registry.registerComponent(Spout.class, Spout.ID, Spout.CODEC);
        ItemDrain.type = registry.registerComponent(ItemDrain.class, ItemDrain.ID, ItemDrain.CODEC);
        new IdleStock<>(Spout.type) {
            @Override protected void bind(Spout spout, UUID builder) { spout.bind(builder); }
            @Override protected boolean idle(World world, long pos, Spout spout) {
                return spout.idle();
            }
        }.register("Kinetic_Spout");
        IdleStock.register(ItemDrain.type, true, drain -> drain.item() == null && drain.tank.amount() == 0
            && !drain.stroke.active(), "Kinetic_Item_Drain");
        IdleStock.register(GardenVessel.type, false, vessel -> vessel.fluidPort(null).amount() == 0, GardenVessel.POT);
        new IdleStock<>(GardenVessel.type) {
            @Override public boolean clear(World world, long pos) {
                return !GardenVessel.flowers(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
            @Override protected boolean idle(World world, long pos, GardenVessel hive) {
                return hive.fluidPort(null).amount() == 0;
            }
        }.register(GardenVessel.HIVE);
        FluidLookup.registerComponent(Spout.type);
        FluidLookup.registerComponent(ItemDrain.type);
        ItemLookup.registerComponent(ItemDrain.type);
        CarriedComponent.register("Kinetic_Spout", Spout.type);
        CarriedComponent.register("Kinetic_Item_Drain", ItemDrain.type, ItemDrain::turnExit);
        plugin.getCodecRegistry(Interaction.CODEC)
            .register(ItemDrainInteraction.ID, ItemDrainInteraction.class, ItemDrainInteraction.CODEC);
        Inspector.register(FillingStations::inspect);
    }

    public static void start(KineticPlugin plugin) {
        BlockTracker vessels = new BlockTracker(GardenVessel.type) {};
        BlockTracker spouts = new BlockTracker(Spout.type) {};
        BlockTracker drains = new BlockTracker(ItemDrain.type) {};
        var registry = plugin.getChunkStoreRegistry();
        registry.registerSystem(vessels);
        registry.registerSystem(spouts);
        registry.registerSystem(drains);
        registry.registerSystem(new ScatterOnBreak<>(ItemDrain.type, ItemDrain::contents, true) {});
        WorldTicks.register(world -> {
            for (long pos : vessels.positions(world)) GardenVessel.tick(world, pos);
            for (long pos : spouts.positions(world)) {
                fill(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
            long[] positions = drains.positions(world);
            DISPLAYS.keep(world, positions);
            for (long pos : positions) {
                drain(world, pos, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            }
        });
    }

    private static Worktop below(World world, int x, int y, int z) {
        var top = ItemLookup.worktop(world, x, y - 1, z);
        return top == null && Blocks.isClear(Blocks.type(world, x, y - 1, z))
            ? ItemLookup.worktop(world, x, y - 2, z) : top;
    }

    private static void fill(World world, int x, int y, int z) {
        Spout spout = Spout.at(world, x, y, z);
        if (spout == null) {
            return;
        }
        boolean active = spout.stroke.active();
        var top = below(world, x, y, z);
        int before = spout.amount();
        String liquid = spout.fluid();
        spout.tick(world, x, y, z, top);
        if (spout.amount() < before) {
            double height = Blocks.isClear(Blocks.type(world, x, y - 1, z)) ? y - 1.18 : y - .18;
            splash(world, x, height, z, liquid);
        }
        if (active || spout.stroke.active()) {
            BlockEntities.markChanged(world, x, y, z);
        }
        Blocks.setState(world, x, y, z, spout.stroke.state(spout.tank));
        if (!active && spout.stroke.active()) {
            sound(world, x, y, z, "SFX_Kinetic_Spout");
        }
    }

    private static void drain(World world, long pos, int x, int y, int z) {
        ItemDrain drain = ItemDrain.at(world, x, y, z);
        if (drain == null) {
            DISPLAYS.show(world, pos);
            return;
        }
        // A falling item can cross the grate in less than five ticks. Check every tick while free.
        boolean pickedUp = drain.item() == null
            && DroppedItems.collect(world, new Vector3d(x, y + .6, z),
                new Vector3d(x + 1, y + 1.5, z + 1), drain.port(Direction.UP)) > 0;
        int before = drain.tank.amount();
        boolean active = drain.stroke.active();
        if (drain.tick(world, x, y, z) || active || pickedUp) {
            BlockEntities.markChanged(world, x, y, z);
        }
        if (drain.tank.amount() > before) splash(world, x, y + ItemDrain.TOP, z, drain.tank.fluid());
        Blocks.setState(world, x, y, z, drain.stroke.state(drain.tank));
        DISPLAYS.show(world, pos, drain.display(x, y, z));
        if (!active && drain.stroke.active()) {
            sound(world, x, y, z, "SFX_Kinetic_Item_Drain");
        }
    }

    static void splash(World world, int x, double height, int z, String id) {
        String effect = switch (id) {
            case "Lava" -> "Ember";
            case "Honey", "Chocolate", "BuildersTea" -> "Amber";
            case "Milk", "MosshornMilk" -> "Cream";
            default -> "Water";
        };
        ParticleUtil.spawnParticleEffect("Kinetic_Splash_" + effect, new Vector3d(x + .5, height, z + .5),
            world.getEntityStore().getStore());
    }

    private static void sound(World world, int x, int y, int z, String id) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(id, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
    }

    /** The canister currently visible on a drain. */
    public static List<ItemStack> shown(World world, int x, int y, int z) {
        return DISPLAYS.shown(world, x, y, z);
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        GardenVessel vessel = GardenVessel.at(world, x, y, z);
        if (vessel != null) vessel.inspect(world, x, y, z, lines);
        Spout spout = Spout.at(world, x, y, z);
        if (spout != null) {
            lines.add("Spout · " + contents(spout.tank));
            lines.add(spout.makesMud() ? "Dirt items → Mud · 250 mB" : "Dirt items → Grass · 500 mB");
            var top = below(world, x, y, z);
            var transfer = top == null ? null : spout.transfer(top.held());
            if (spout.stroke.active()) {
                lines.add("Applying liquid");
            } else if (transfer != null) {
                lines.add("Needs " + transfer.amount() + " mB of " + FluidContainers.name(transfer.liquid()));
            } else if (top == null && "Water".equals(spout.fluid())) {
                lines.add("Dry tilled soil · 100 mB  /  Dirt to Mud · 250 mB");
            } else if (spout.amount() < FluidContainers.VOLUME) {
                lines.add("Needs " + (FluidContainers.VOLUME - spout.amount()) + " mB to fill a canister");
            } else {
                lines.add("Set a compatible item on a depot or belt one or two blocks below");
            }
        }
        ItemDrain drain = ItemDrain.at(world, x, y, z);
        if (drain != null) {
            lines.add("Item Drain · " + contents(drain.tank));
            if (drain.stroke.active()) {
                lines.add("Emptying container");
            } else if (drain.item() == null) {
                lines.add("Set a filled container on the grate");
            } else {
                var transfer = LiquidMeasure.drain(drain.item());
                if (transfer == null) lines.add("Ready to collect");
                else if (drain.tank.insert(transfer.liquid(), transfer.amount(), true) < transfer.amount())
                    lines.add("Pump out the " + drain.tank.fluid() + " to make room");
            }
        }
    }

    private static String contents(FluidStore tank) {
        return (tank.amount() > 0 ? tank.fluid() : "Empty") + " · " + tank.amount() + " / " + tank.capacity() + " mB";
    }
}
