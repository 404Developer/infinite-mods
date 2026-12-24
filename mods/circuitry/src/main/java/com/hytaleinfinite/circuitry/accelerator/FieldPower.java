package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.UpgradeRack;

/** A motor accepts cable energy. Only a particle can charge an absorber. */
public final class FieldPower implements Component<ChunkStore>, EnergyStorage {
    static final String ID = "CircuitryFieldPower";
    public static final BuilderCodec<FieldPower> CODEC = BuilderCodec.builder(FieldPower.class, FieldPower::new)
        .append(new KeyedCodec<>("Absorber", Codec.BOOLEAN), (m, v) -> m.absorber = v, FieldPower::absorber).add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), FieldPower::setEnergy, FieldPower::getAmount).add()
        .build();

    private boolean absorber;
    private long energy;
    private long offering;

    public boolean absorber() { return absorber; }
    public void setEnergy(long amount) { energy = Math.clamp(amount, offering, getCapacity()); }
    @Override public long getCapacity() { return absorber ? 1_000_000 : 5_000_000; }
    @Override public long getAmount() { return energy - offering; }
    @Override public boolean canInsert() { return !absorber; }
    // A motor's six sockets default to Import. Only a face set to Export or Both exposes its reserve.
    @Override public boolean canExtract() { return true; }

    @Override public long insert(long amount, boolean simulate) {
        long change = absorber ? 0 : Math.clamp(amount, 0, getCapacity() - energy);
        if (!simulate) energy += change;
        return change;
    }

    @Override public long extract(long amount, boolean simulate) {
        long change = Math.clamp(amount, 0, getAmount());
        if (!simulate) energy -= change;
        return change;
    }

    /** A straight pass advances one step. An induction motor beneath the injector can pay several
     * before release. Every step costs ten times the speed before that step, with no flat speed cap. */
    int drive(World world, long pos, int velocity, int target) {
        if (absorber || velocity >= target || energy < 10L * velocity) return velocity;
        int steps = 0;
        while (velocity < target && energy >= 10L * velocity) {
            energy -= 10L * velocity;
            velocity++;
            steps++;
        }
        if (steps > 0) BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return velocity;
    }

    boolean catchRay(World world, long pos, long amount) {
        if (!absorber || amount <= 0) return false;
        // A full collector still intercepts the ray. Surplus radiation cannot feed a second body.
        if (energy >= getCapacity()) return true;
        energy += Math.min(amount, getCapacity() - energy);
        BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        return true;
    }

    void tick(World world, int x, int y, int z) {
        if (absorber && energy > 0) {
            Direction back = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, -1));
            var receiver = EnergyLookup.find(world, x + back.dx, y + back.dy, z + back.dz, back.opposite());
            if (receiver != null && receiver.canInsert()) {
                long pos = BlockPos.pack(x, y, z);
                if (Accelerators.power(world, pos) != this || energy <= 0 || offering != 0) return;
                // A receiving port may immediately poll or draw from the same collector.
                // Reserve the offer until the receiver reports its actual accepted amount.
                offering = energy;
                long moved;
                try {
                    moved = Math.clamp(UpgradeRack.guardedInsert(receiver, offering,
                        () -> Accelerators.power(world, pos) == this
                            && back == Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, -1))), 0, offering);
                    energy -= moved;
                } finally {
                    offering = 0;
                }
                if (Accelerators.power(world, pos) != this) return;
                if (moved > 0) BlockEntities.markChanged(world, x, y, z);
            }
        }
        Blocks.setState(world, x, y, z, energy > 0 ? "Charged" : Blocks.DEFAULT_STATE);
    }

    @Override public FieldPower clone() {
        var copy = new FieldPower();
        copy.absorber = absorber;
        copy.energy = getAmount();
        return copy;
    }
}
