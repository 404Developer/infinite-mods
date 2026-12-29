package com.hytaleinfinite.signals;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** One deliberate action per rising edge. Each program has exactly one kind of destination. */
final class Dispenser {
    enum Mode {
        TRANSFER("Transfer to inventory"), DROP("Drop into open air"), PLANT("Plant on tilled soil"),
        FILL("Fill canisters from tank"), DRAIN("Empty canisters into tank"),
        DROPPER("Dropper · Insert or drop"), USE("Use supplied item");

        final String label;
        Mode(String label) { this.label = label; }
    }

    private static final Mode[] MODES = Mode.values();
    private static final String SEEDS = "Plant_Seeds_";
    private static final int DOSE = FluidContainers.VOLUME;
    // Leave ten texels of clearance at the far edge of the validated empty outlet.
    // A large item fits, even when the first motion is clipped by the next block.
    private static final double DROP_CLEARANCE = 22.0 / 32;
    private static final double DROP_SPEED = 4.5;

    private Dispenser() {}

    static Mode mode(ControlDevice device) {
        return MODES[device.setting];
    }

    static void adjust(ControlDevice d) {
        d.setting = (d.setting + 1) % MODES.length;
        // A finished transfer must never animate in the newly selected direction.
        d.remaining = 0;
        d.blocked = null;
    }

    static void input(World world, int x, int y, int z, int previous, int level) {
        long pos = pack(x, y, z);
        var d = Controls.at(world, pos);
        if (d != null && d.powered != (level > 0)) {
            d.powered = level > 0;
            if (d.powered) {
                d.pending = Math.min(15, d.pending + 1);
            }
            Controls.save(world, pos);
        }
    }

    @Nullable
    static ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        long pos = pack(x, y, z);
        if (!Controls.DISPENSER.equals(Controls.id(world, pos)) || side == Controls.front(world, pos)) {
            return null;
        }
        var d = Controls.at(world, pos);
        return d == null ? null : new Port(world, pos, d, side);
    }

    /** Supply through the sides, rear or top. The bottom gives converted containers only. */
    private record Port(World world, long pos, ControlDevice d, @Nullable Direction side) implements ItemPort {
        private boolean live() {
            return !d.dispensing && Controls.at(world, pos) == d;
        }

        @Override
        public boolean canInsert() { return side != Direction.DOWN; }

        @Override
        public boolean canExtract() { return side == null || side == Direction.DOWN; }

        @Override
        public int insert(@Nonnull ItemStack stack, boolean simulate) {
            if (!canInsert() || !live() || !accepts(mode(d), stack)) {
                return 0;
            }
            int n = ContainerPort.of(d.supply()).insert(stack, simulate);
            if (n > 0 && !simulate) {
                d.blocked = null;
                Controls.save(world, pos);
            }
            return n;
        }

        @Override
        @Nullable
        public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
            if (!canExtract() || !live()) {
                return null;
            }
            var result = ContainerPort.of(d.returns()).extract(max, filter, simulate);
            if (side == null && ItemStack.isEmpty(result)) {
                result = ContainerPort.of(d.supply()).extract(max, filter, simulate);
            }
            if (!ItemStack.isEmpty(result) && !simulate) {
                d.blocked = null;
                Controls.save(world, pos);
            }
            return result;
        }
    }

    private static boolean accepts(Mode program, ItemStack stack) {
        if (ItemStack.isEmpty(stack)) {
            return false;
        }
        return switch (program) {
            case TRANSFER, DROP, DROPPER, USE -> true;
            case PLANT -> crop(stack.getItemId()) != null;
            case FILL -> FluidContainers.empty(stack) && plain(stack);
            case DRAIN -> !FluidContainers.fluid(stack).isEmpty() && plain(stack);
        };
    }

    /** Converting a named or modified canister would discard its metadata. */
    private static boolean plain(ItemStack stack) {
        return stack.isStackableWith(new ItemStack(stack.getItemId(), 1));
    }

    /** The low three bits store the program. Keep the input latch and all queued edges, too. */
    static final class Carriage implements BlockMotion.ActiveStorage {
        @Override public ItemContainer slots(World world, int x, int y, int z) {
            var d = Controls.at(world, pack(x, y, z));
            return d == null || d.dispensing || d.supply().getCapacity() != 6 || d.returns().getCapacity() != 3
                ? null : d.carriage();
        }

        @Override public int setting(World world, int x, int y, int z) {
            var d = Controls.at(world, pack(x, y, z));
            return d == null ? -1 : d.setting | (d.powered ? 8 : 0) | d.pending << 4;
        }

        @Override public boolean validSetting(int setting) {
            return setting >= 0 && setting <= 255 && (setting & 7) < MODES.length;
        }

        @Override public boolean restore(World world, int x, int y, int z, int setting) {
            var d = Controls.at(world, pack(x, y, z));
            if (d == null || d.dispensing || !validSetting(setting)) return false;
            d.setting = setting & 7;
            d.powered = (setting & 8) != 0;
            d.pending = setting >> 4;
            return true;
        }

        @Override public boolean refill(int setting, ItemContainer slots, Iterable<ItemContainer> stores) {
            if (!validSetting(setting) || slots.getCapacity() != 9) return false;
            Mode program = MODES[setting & 7];
            short free = -1;
            // The last three slots are returns. Incompatible feed remains in its original slot.
            for (short i = 0; i < 6; i++) {
                var stack = slots.getItemStack(i);
                if (accepts(program, stack)) return false;
                if (free < 0 && ItemStack.isEmpty(stack)) free = i;
            }
            if (free < 0) return false;
            for (var store : stores) {
                if (store == slots) continue;
                for (short i = 0; i < store.getCapacity(); i++) {
                    if (accepts(program, store.getItemStack(i)) && Containers.move(store, i, slots, free, 1) == 1)
                        return true;
                }
            }
            return false;
        }

        @Override public void pass(World world, long pos, Direction front, int setting, ItemContainer slots) {
            if (!validSetting(setting) || slots.getCapacity() != 9 || slots.isEmpty()) return;
            var device = new ControlDevice();
            device.setting = setting & 7;
            var inventory = device.carriage();
            Containers.copy(slots, inventory);
            // No block is installed on the rail. Use the same program against the real adjacent outlet,
            // then put the remaining items back into the same wagon slots even if a callback throws.
            var task = pulse(pos, device);
            if (task.slots == 0) return;
            slots.clear();
            try {
                if (task.run(world, offset(pos, front), front) == null) Controls.sound(world, pos, "Dispense");
            } finally {
                Containers.copy(inventory, slots);
            }
        }

        @Override public void arrived(World world, long pos) {
            var device = Controls.at(world, pos);
            if (device != null && !device.dispensing && Controls.DISPENSER.equals(Controls.id(world, pos))) {
                pulse(pos, device).activate(world);
            }
        }
    }

    private static Pulse pulse(long pos, ControlDevice d) {
        int slots = 0;
        for (short i = 0; i < d.supply().getCapacity(); i++) {
            if (accepts(mode(d), d.supply().getItemStack(i))) slots |= 1 << i;
        }
        return new Pulse(pos, d, slots);
    }

    static void prepare(World world, long pos, ControlDevice d, double dt, List<Pulse> pulses) {
        if (d.pending > 0) {
            // Snapshot the available slots before any other dispenser moves an item this tick.
            pulses.add(pulse(pos, d));
            return;
        }
        if (d.remaining > 0) {
            d.remaining = Controls.countdown(d.remaining, dt);
            Controls.save(world, pos);
        }
        display(world, pos, d);
    }

    private static void display(World world, long pos, ControlDevice d) {
        // FILL draws from the tank through the same front port that DRAIN delivers to.
        boolean intake = mode(d) == Mode.FILL;
        String state;
        if (d.remaining > 0) {
            state = intake ? "Intake" : "Pulse";
        } else if (d.blocked != null) {
            state = intake ? "BlockedIntake" : "Blocked";
        } else if (d.supply().isEmpty() && d.returns().isEmpty()) {
            state = intake ? "EmptyIntake" : Blocks.DEFAULT_STATE;
        } else {
            state = intake ? "ReadyIntake" : "Ready";
        }
        Controls.show(world, pos, state);
    }

    record Pulse(long pos, ControlDevice device, int slots) {
        void perform(World world) {
            if (Controls.at(world, pos) != device) {
                return;
            }
            device.pending--;
            activate(world);
        }

        private void activate(World world) {
            Direction front = Controls.front(world, pos);
            long dest = offset(pos, front);
            device.dispensing = true;
            try {
                device.blocked = run(world, dest, front);
            } finally {
                device.dispensing = false;
            }
            device.remaining = device.blocked == null ? .2 : 0;
            if (device.blocked == null) {
                Controls.sound(world, pos, "Dispense");
            }
            Controls.save(world, pos);
            display(world, pos, device);
        }

        @Nullable
        private String run(World world, long dest, Direction front) {
            if (slots == 0) {
                return "Load matching supplies";
            }
            if (!Controls.awake(world, dest)) {
                return "Outlet unloaded";
            }
            long base = Blocks.base(world, x(dest), y(dest), z(dest));
            if (base == pos || !Controls.awake(world, base)) {
                return "Outlet unavailable";
            }
            Mode program = mode(device);
            if (program == Mode.USE) {
                // Choose one slot and one action. A blocked canister must never spend the next seed instead.
                int first = Integer.lowestOneBit(slots);
                short slot = (short) Integer.numberOfTrailingZeros(first);
                var result = DispensedItems.use(world, dest, front, device.supply(), slot, device.returns());
                if (result == DispensedItems.Result.USED) return null;
                if (result == DispensedItems.Result.BLOCKED) return "Check supplies, charge and target";
                var item = device.supply().getItemStack(slot);
                if (ItemStack.isEmpty(item)) return "Check supplies";
                boolean full = LiquidMeasure.drain(item) != null;
                if ((full || LiquidMeasure.empty(item)) && plain(item)
                        && FluidLookup.find(world, x(dest), y(dest), z(dest), front.opposite()) != null) {
                    return canister(world, dest, front, device, first, !full);
                }
                var used = DispenserUse.apply(world, pos, dest, front, device, (short) Integer.numberOfTrailingZeros(first));
                if (used != null) return used.refusal();
                program = accepts(Mode.PLANT, item) ? Mode.PLANT : Mode.DROP;
            }
            var target = program == Mode.TRANSFER || program == Mode.DROPPER
                ? ItemLookup.find(world, x(dest), y(dest), z(dest), front.opposite()) : null;
            // A dropper ejects only into open space. A full or filtered destination keeps the item queued.
            if (program == Mode.TRANSFER || target != null) {
                if (target == null || !target.canInsert() || target.storageBase(base) == pos) {
                    return "Face an accepting inventory";
                }
                for (int mask = slots; mask != 0; mask &= mask - 1) {
                    short slot = (short) Integer.numberOfTrailingZeros(mask);
                    if (Containers.move(device.supply(), slot, target, 1) == 1) {
                        return null;
                    }
                }
                return "Inventory full or filtered";
            }
            if (program == Mode.FILL || program == Mode.DRAIN) {
                return canister(world, dest, front, device, slots, program == Mode.FILL);
            }
            int x = x(dest), y = y(dest), z = z(dest);
            if (program == Mode.DROP && Blocks.type(world, x, y, z) != BlockType.EMPTY) {
                var result = DispensedItems.apply(world, dest, front, device.supply(), (short) Integer.numberOfTrailingZeros(slots));
                if (result == DispensedItems.Result.USED) return null;
                if (result == DispensedItems.Result.BLOCKED) return "Check the target and its clearance";
            }
            if (Blocks.type(world, x, y, z) != BlockType.EMPTY || BlockModule.getBlockEntity(world, x, y, z) != null
                    || Fluids.fluid(world, x, y, z) != null) {
                return "Clear the outlet";
            }
            short slot = (short) Integer.numberOfTrailingZeros(slots);
            var stock = device.supply();
            var item = stock.getItemStack(slot);
            if (!accepts(program, item)) {
                return "Check supplies";
            }
            String crop = null;
            if (program == Mode.PLANT) {
                crop = crop(item.getItemId());
                if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()
                        || !Controls.awake(world, offset(dest, Direction.DOWN))
                        || BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, y - 1, z) == null
                        || !Creatures.touching(world, new Vector3d(x, y, z), new Vector3d(x + 1, y + 1, z + 1)).isEmpty()) {
                    return "Needs clear, dry space above tilled soil";
                }
            }
            if (!stock.removeItemStackFromSlot(slot, 1).succeeded()) {
                return "Check supplies";
            }
            boolean placed = crop != null ? Blocks.place(world, x, y, z, crop, Direction.UP)
                : eject(world, pos, front, item.withQuantity(1));
            if (!placed) {
                stock.setItemStackForSlot(slot, item, false);
                return "Outlet refused";
            }
            return null;
        }
    }

    /** The ordinary dropped item owns its motion, collisions and pickup from here on. */
    private static boolean eject(World world, long pos, Direction front, ItemStack item) {
        var axis = new Vector3d(front.dx, front.dy, front.dz);
        var mouth = new Vector3d(x(pos) + .5, y(pos) + .5, z(pos) + .5).fma(.5 + DROP_CLEARANCE, axis);
        var drop = DroppedItems.spawn(world, mouth, axis.mul(DROP_SPEED), item);
        if (drop == null) return false;
        ControlTarget.released(world, offset(offset(pos, front), front), front.opposite(), drop, mouth, DROP_SPEED);
        return true;
    }

    /** Only native seed packets with a one-cell starting crop. Never place a held block directly. */
    @Nullable
    private static String crop(String id) {
        if (!id.startsWith(SEEDS)) {
            return null;
        }
        String name = id.substring(SEEDS.length());
        String key = "Plant_Crop_" + (name.endsWith("_Eternal")
            ? name.substring(0, name.length() - "_Eternal".length()) + "_Block_Eternal" : name + "_Block");
        var type = BlockType.getAssetMap().getAsset(key);
        if (type == null || type.getFarming() == null || type.getBlockForState("StageFinal") == null) {
            return null;
        }
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox() ? key : null;
    }

    /** Reserve an entire measure and a place for the result before changing either inventory. */
    @Nullable
    private static String canister(World world, long dest, Direction front, ControlDevice d, int slots, boolean fill) {
        var tank = FluidLookup.find(world, x(dest), y(dest), z(dest), front.opposite());
        if (tank == null || (fill ? !tank.canExtract() : !tank.canInsert())) {
            return "Face a suitable tank port";
        }
        var tray = ContainerPort.of(d.returns());
        for (int mask = slots; mask != 0; mask &= mask - 1) {
            short slot = (short) Integer.numberOfTrailingZeros(mask);
            var stack = d.supply().getItemStack(slot);
            if (ItemStack.isEmpty(stack)) {
                continue;
            }
            var measure = fill ? LiquidMeasure.fill(stack.withQuantity(1), tank.fluid()) : LiquidMeasure.drain(stack);
            if (measure == null || measure.amount() != DOSE || tray.insert(measure.result(), true) != 1) {
                continue;
            }
            String fluid = measure.liquid();
            ItemStack output = measure.result();
            int allowed = fill ? tank.extract(fluid, DOSE, true) : tank.insert(fluid, DOSE, true);
            if (allowed != DOSE || !d.supply().removeItemStackFromSlot(slot, 1).succeeded()) {
                continue;
            }
            // The port guarantees the previewed amount until it changes. The tray is private
            // throughout this operation and cannot be filled by a neighbouring transfer.
            int moved = fill ? tank.extract(fluid, DOSE, false) : tank.insert(fluid, DOSE, false);
            if (moved == 0) {
                d.supply().setItemStackForSlot(slot, stack, false);
                continue;
            }
            if (tray.insert(output, false) != 1) {
                DroppedItems.scatter(world, x(dest) - front.dx, y(dest), z(dest) - front.dz, List.of(output));
            }
            return null;
        }
        return "Needs a full 1,000 mB transfer and room in the return tray";
    }
}
