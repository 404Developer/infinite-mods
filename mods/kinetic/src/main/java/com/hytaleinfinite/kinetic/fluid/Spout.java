package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.Worktop;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.fluid.FluidContainers.VOLUME;

/** A nozzle one or two blocks above a depot or a level belt. Only the bottom face is reserved. */
public final class Spout implements Component<ChunkStore>, FluidPorts, FluidPort, MachineOwners.Machine {
    static final String ID = "KineticSpout";
    static ComponentType<ChunkStore, Spout> type;
    public static final BuilderCodec<Spout> CODEC = BuilderCodec.builder(Spout.class, Spout::new)
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (s, v) -> s.owner = v, s -> s.owner)
        .documentation("Builder for protection checks when applying water to soil.").add()
        .append(new KeyedCodec<>("Tank", FluidStore.CODEC), (s, v) -> {
            s.tank.set(v.fluid(), v.amount());
            // All saved spouts from before the selector made mud. A fresh empty definition makes grass.
            if (s.mud == null) s.mud = true;
        }, s -> s.tank)
        .documentation("Liquid available for filling one canister.").add()
        .append(new KeyedCodec<>("Mud", Codec.BOOLEAN), (s, v) -> s.mud = v, Spout::makesMud)
        .documentation("Choose mud instead of grass for loose dirt. Placed dirt still turns into mud.").add()
        .append(new KeyedCodec<>("Stroke", FillingStroke.CODEC), (s, v) -> s.stroke = v, s -> s.stroke)
        .documentation("Filling progress.").add().build();

    @Nullable private Boolean mud;
    public boolean makesMud() { return Boolean.TRUE.equals(mud); }

    public boolean selectSoil(String product) {
        if (stroke.active() || !"Soil_Mud".equals(product) && !"Soil_Grass".equals(product)) return false;
        mud = "Soil_Mud".equals(product);
        return true;
    }

    @Nullable private UUID owner;
    @Override @Nullable public UUID owner() { return owner; }
    @Override public void bind(UUID builder) { if (owner == null) owner = builder; }

    final FluidStore tank = new FluidStore(VOLUME);
    FillingStroke stroke = new FillingStroke();
    @Nullable private SpoutTarget target;

    @Nullable
    public static Spout at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    @Override
    @Nullable
    public FluidPort fluidPort(@Nullable Direction side) {
        return side == Direction.DOWN ? null : this;
    }

    @Override @Nonnull public String fluid() { return tank.fluid(); }
    @Override public int amount() { return tank.amount(); }
    @Override public int capacity() { return tank.capacity(); }

    @Override
    public int insert(@Nonnull String id, int amount, boolean simulate) {
        return FluidContainers.supported(id) ? tank.insert(id, amount, simulate) : 0;
    }

    @Override
    public int extract(@Nonnull String id, int amount, boolean simulate) {
        return tank.extract(id, amount, simulate);
    }

    public boolean accepts(@Nullable ItemStack item) {
        return LiquidMeasure.empty(item) && amount() == 0 || transfer(item) != null;
    }

    @Nullable
    LiquidMeasure transfer(@Nullable ItemStack work) {
        var container = LiquidMeasure.fill(work, fluid());
        if (container != null) return container;
        var job = SpoutRecipes.match(work, fluid(), makesMud());
        return job == null ? null : job.transfer();
    }

    boolean idle() { return amount() == 0 && !stroke.active() && target == null; }

    void tick(World world, int x, int y, int z, @Nullable Worktop top) {
        int tps = world.getTps();
        var next = top == null && !stroke.returning() ? SpoutTarget.find(world, x, y, z, this) : null;
        if (!java.util.Objects.equals(next, target)) {
            if (!stroke.returning()) stroke.reset();
            target = next;
        }
        if (next != null) {
            if (stroke.ready(fluid()) && stroke.advance(tps) && !next.apply(world, x, y, z, this)) stroke.reset();
            return;
        }
        var work = top == null ? null : top.held();
        var transfer = transfer(work);
        boolean waiting = transfer != null || amount() == 0 && LiquidMeasure.empty(work);
        ItemStack made = transfer != null && !stroke.returning() && amount() >= transfer.amount()
            ? transfer.result() : null;
        boolean start = !stroke.active() && made != null && top.make(1, List.of(made), true);
        if (waiting) {
            // Hold compatible work until the complete measure and space for the result are available.
            top.claim(start);
        }
        boolean ready = made != null && (start || stroke.active());
        if (!stroke.ready(ready ? fluid() : "")) {
            return;
        }
        if (stroke.advance(tps)) {
            // Commit the measured liquid only once the worktop accepts the replacement.
            if (made != null && top.make(1, List.of(made), false)) {
                tank.extract(transfer.liquid(), transfer.amount(), false);
            } else {
                stroke.reset();
            }
        }
    }

    @Override
    public Spout clone() {
        Spout copy = new Spout();
        copy.owner = owner;
        copy.mud = mud;
        copy.target = target;
        copy.tank.set(fluid(), amount());
        copy.stroke = stroke.copy();
        return copy;
    }
}
