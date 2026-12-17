package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import javax.annotation.Nullable;

/** A one-bucket open pot or a one-bottle hive. A hive has no input port. */
public final class GardenVessel implements Component<ChunkStore>, FluidPorts {
    public static final String HIVE = "Kinetic_Apiary";
    public static final String POT = "Kinetic_Cauldron";
    static final int SECONDS = 30;
    static ComponentType<ChunkStore, GardenVessel> type;
    public static final BuilderCodec<GardenVessel> CODEC = BuilderCodec.builder(GardenVessel.class, GardenVessel::new)
        .append(new KeyedCodec<>("Apiary", Codec.BOOLEAN), (v, flag) -> v.apiary = flag, v -> v.apiary)
        .documentation("Collect nectar from flowers and allow extraction only.").add()
        .append(new KeyedCodec<>("Nectar", Codec.INTEGER), (v, n) -> v.nectar = Math.clamp(n, 0, SECONDS - 1), v -> v.nectar)
        .documentation("Seconds of foraging towards one bottle.").add()
        .append(new KeyedCodec<>("Tank", FluidStore.CODEC), (v, tank) -> v.tank = tank, v -> v.tank)
        .documentation("Collected honey or the contents of the cauldron.").add()
        .afterDecode(GardenVessel::restore).build();

    private boolean apiary;
    private int nectar;
    private FluidStore tank = new FluidStore(1_000);
    private String drawn;

    private void restore() {
        FluidStore old = tank;
        tank = new FluidStore(apiary ? 250 : 1_000);
        if (!apiary || "Honey".equals(old.fluid())) tank.set(old.fluid(), old.amount());
    }

    @Nullable public static GardenVessel at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Override public FluidPort fluidPort(@Nullable Direction side) {
        return apiary ? tank.output() : tank;
    }

    private static boolean flowers(World world, int x, int y, int z) {
        for (int dy = -1; dy <= 1; dy++) for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            var block = Blocks.withoutState(Blocks.type(world, x + dx, y + dy, z + dz));
            if (block != null && block.getId().startsWith("Plant_Flower_")) return true;
        }
        return false;
    }

    /** One loaded second. The next batch waits for the entire previous measure to leave. */
    private boolean forage(World world, int x, int y, int z) {
        if (!apiary || tank.amount() != 0 || !flowers(world, x, y, z)) return false;
        if (++nectar >= SECONDS) {
            tank.set("Honey", 250);
            nectar = 0;
        }
        BlockEntities.markChanged(world, x, y, z);
        return true;
    }

    private String state() {
        if (tank.amount() == 0) return Blocks.DEFAULT_STATE;
        if (apiary) return "Ready";
        String style = switch (tank.fluid()) {
            case "Water", "Lava", "Honey", "Chocolate" -> tank.fluid();
            default -> "Other";
        };
        return style + Math.ceilDiv(tank.amount(), 250);
    }

    static void tick(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var vessel = at(world, x, y, z);
        if (vessel == null) return;
        if (vessel.apiary && Math.floorMod(world.getTick() + Long.hashCode(pos), Math.max(1, world.getTps())) == 0) {
            vessel.forage(world, x, y, z);
        }
        String state = vessel.state();
        if (!state.equals(vessel.drawn) && (state.equals(Blocks.state(world, x, y, z))
                || Blocks.setState(world, x, y, z, state))) vessel.drawn = state;
    }

    void inspect(World world, int x, int y, int z, List<String> lines) {
        lines.add((tank.amount() == 0 ? "Empty" : FluidContainers.name(tank.fluid()))
            + " · " + tank.amount() + " / " + tank.capacity() + " mB");
        if (!apiary) lines.add("Use a container, a pipe or a Spout above the pot.");
        else if (tank.amount() > 0) lines.add("Collect the honey with a bottle or a pipe.");
        else lines.add(flowers(world, x, y, z) ? "Gathering nectar · " + nectar + " / " + SECONDS + " s"
            : "Plant a flower within two blocks, at most one level above or below.");
    }

    @Override public GardenVessel clone() {
        var copy = new GardenVessel();
        copy.apiary = apiary;
        copy.nectar = nectar;
        copy.tank = tank.copy();
        return copy;
    }
}
