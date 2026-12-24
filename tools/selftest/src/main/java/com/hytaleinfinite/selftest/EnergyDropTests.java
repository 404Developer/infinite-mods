package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.KeepEnergy;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A collector can take a new drop before its first movement or spatial-index update. */
record EnergyDropTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BATTERY = "Circuitry_Battery";

    void schedule() {
        test.step(26, () -> {
            for (int i = 0; i < 3; i++) test.place(x + i, y, z, BATTERY, Direction.UP);
        });
        test.step(39, () -> {
            var loose = new ArrayList<Ref<EntityStore>>();
            for (int i = 0; i < 3; i++) {
                var pos = new Vector3i(x + i, y, z);
                long amount = 8301 + i;
                var battery = Batteries.at(world, pos.x, y, z);
                battery.setEnergy(amount);
                // A nearby uncharged item must never receive the energy, even if the
                // native item has already gone or the block was cleared without a drop.
                loose.add(DroppedItems.spawn(world, new Vector3d(pos.x + .5, y + .5, z + .5),
                    new Vector3d(), new ItemStack(BATTERY)));
                if (i == 2) {
                    test.place(pos.x, y, z, "air", Direction.UP);
                    test.place(pos.x, y, z, BATTERY, Direction.UP);
                }
                harvest(pos);
                var actual = inspect(test, world, pos.x, y, z, BATTERY, i == 2 ? null : Long.valueOf(amount));
                var tray = new SimpleItemContainer((short) 1);
                var port = ContainerPort.of(tray);
                test.expect(actual != null && DroppedItems.collect(world, actual, port) == 1
                    && DroppedItems.collect(world, actual, port) == 0
                    && ItemEnergy.get(tray.getItemStack((short) 0)) == (i == 2 ? 0 : amount),
                    i == 2 ? "a replacement battery broken on the same tick cannot inherit a silently removed reserve"
                        : "same-tick collection carries " + amount + " E once with no help from nearby stock");
            }
            test.later(3, () -> {
                var tray = new SimpleItemContainer((short) 3);
                var port = ContainerPort.of(tray);
                for (var ref : loose) if (ref != null) DroppedItems.collect(world, ref, port);
                var stacks = Containers.stacks(tray);
                test.expect(stacks.stream().allMatch(s -> s.isStackableWith(new ItemStack(BATTERY)))
                        && stacks.stream().mapToInt(ItemStack::getQuantity).sum() == 3,
                    "neither a paid pickup nor a silent removal charges unrelated loose batteries");
            });
        });
        test.step(54, () -> {
            for (int i = 0; i < 3; i++) test.place(x + i, y, z, FluidTank.BLOCK, Direction.UP);
        });
        test.step(64, () -> {
            tank(0, "Water", 1_307, false);
            tank(1, "Lava", 152_379, false);
            tank(2, "Steam", FluidTank.CAPACITY, true);
        });
        test.step(75, this::placedAndBroken);
        test.step(84, this::rejectedPlacements);
    }

    private PlaceBlockEvent placement(int dx, ItemStack stack) {
        return new PlaceBlockEvent(world.getChunkStore(), stack, new Vector3i(x + dx, y, z), RotationTuple.NONE);
    }

    @Nullable
    private ItemStack collect(int dx, String id) {
        harvest(new Vector3i(x + dx, y, z));
        var drops = at(world, x + dx, y, z, id);
        var slot = new SimpleItemContainer((short) 1);
        if (drops.size() != 1 || DroppedItems.collect(world, drops.getFirst(), ContainerPort.of(slot)) != 1) {
            test.expect(false, "expected one immediately recoverable " + id);
            return null;
        }
        return slot.getItemStack((short) 0);
    }

    private void placedAndBroken() {
        var charged = ItemEnergy.with(new ItemStack(BATTERY), 713, 50_000);
        KeepEnergy.place(world, placement(0, charged));
        test.place(x, y, z, BATTERY, Direction.UP);
        test.expect(ItemEnergy.get(collect(0, BATTERY)) == 713,
            "a battery broken on its placement tick keeps its 713 E");
        test.place(x, y, z, BATTERY, Direction.UP);

        var store = new FluidStore(FluidTank.CAPACITY);
        store.set("Water", 724);
        var tank = TankItems.packed(new ItemStack(FluidTank.BLOCK), store);
        TankItems.place(world, placement(1, tank));
        test.place(x + 1, y, z, FluidTank.BLOCK, Direction.UP);
        var liquid = TankItems.contents(collect(1, FluidTank.BLOCK));
        test.expect(liquid != null && liquid.fluid().equals("Water") && liquid.amount() == 724,
            "a tank broken on its placement tick keeps its 724 mB of Water");
        test.place(x + 1, y, z, FluidTank.BLOCK, Direction.UP);

        // A denied or superseded placement cannot fill a subsequent empty item.
        var denied = placement(2, tank);
        TankItems.place(world, denied);
        denied.setCancelled(true);
        test.place(x + 2, y, z, FluidTank.BLOCK, Direction.UP);
        test.later(3, () -> {
            test.expect(Batteries.at(world, x, y, z).getAmount() == 0,
                "a fresh battery never inherits the previous placement's 713 E");
            test.expect(FluidTank.at(world, x + 1, y, z).fluidPort(null).amount() == 0,
                "a fresh tank never inherits the previous placement's 724 mB");
            test.expect(FluidTank.at(world, x + 2, y, z).fluidPort(null).amount() == 0,
                "a cancelled placement cannot give its liquid to a different tank");
            for (int i = 0; i < 3; i++) test.place(x + i, y, z, "air", Direction.UP);
        });
    }

    private void rejectedPlacements() {
        var charged = ItemEnergy.with(new ItemStack(BATTERY), 731, 50_000);
        var store = new FluidStore(FluidTank.CAPACITY);
        store.set("Water", 741);
        var tank = TankItems.packed(new ItemStack(FluidTank.BLOCK), store);
        var preview = placement(0, tank);
        KeepEnergy.preview(preview, () -> TankItems.place(world, preview));
        test.place(x, y, z, FluidTank.BLOCK, Direction.UP);
        KeepEnergy.place(world, placement(1, charged));
        KeepEnergy.place(world, placement(1, new ItemStack(BATTERY)));
        test.place(x + 1, y, z, BATTERY, Direction.UP);
        KeepEnergy.place(world, placement(2, ItemEnergy.with(new ItemStack(Batteries.HIGH_CAPACITY), 751, 1_000_000)));
        test.place(x + 2, y, z, BATTERY, Direction.UP);
        test.later(3, () -> {
            test.expect(FluidTank.at(world, x, y, z).fluidPort(null).amount() == 0,
                "a placement preview cannot donate its stored liquid");
            test.expect(Batteries.at(world, x + 1, y, z).getAmount() == 0,
                "a newer empty item supersedes a pending charged placement");
            test.expect(Batteries.at(world, x + 2, y, z).getAmount() == 0,
                "a different battery type sharing the same component cannot claim the charge");
            for (int i = 0; i < 3; i++) test.place(x + i, y, z, "air", Direction.UP);
            var free = placement(0, tank);
            TankItems.place(world, free);
            free.setConsumeItem(false);
            test.place(x, y, z, FluidTank.BLOCK, Direction.UP);
            KeepEnergy.place(world, placement(1, charged));
            StorageTransfer.during(world, p -> true, () -> {
                test.place(x + 1, y, z, BATTERY, Direction.UP);
                return true;
            });
            TankItems.place(world, placement(2, tank));
        });
        test.later(19, () -> {
            test.place(x + 2, y, z, FluidTank.BLOCK, Direction.UP);
            test.expect(FluidTank.at(world, x, y, z).fluidPort(null).amount() == 0,
                "a placement without item payment cannot copy stored liquid");
            test.expect(Batteries.at(world, x + 1, y, z).getAmount() == 0,
                "a storage move cannot claim a nearby placement request");
            test.expect(FluidTank.at(world, x + 2, y, z).fluidPort(null).amount() == 0,
                "a failed placement expires before a later tank arrives");
            for (int i = 0; i < 3; i++) test.place(x + i, y, z, "air", Direction.UP);
        });
    }

    private void harvest(Vector3i pos) {
        var block = Blocks.type(world, pos.x, y, z);
        var drops = block.getGathering().getBreaking();
        BlockHarvestUtils.naturallyRemoveBlock(pos, block, 0, drops.getQuantity(), drops.getItemId(),
            drops.getDropListId(), 0, Blocks.sectionRef(world, pos.x, y, z),
            world.getEntityStore().getStore(), world.getChunkStore().getStore());
    }

    @SuppressWarnings("deprecation")
    private void tank(int dx, String fluid, int amount, boolean replace) {
        var pos = new Vector3i(x + dx, y, z);
        var port = FluidTank.at(world, pos.x, y, z).fluidPort(null);
        test.expect(port.insert(fluid, amount, false) == amount, "load a tank with " + amount + " mB of " + fluid);
        if (replace) {
            test.place(pos.x, y, z, "air", Direction.UP);
            test.place(pos.x, y, z, FluidTank.BLOCK, Direction.UP);
        }
        var spare = DroppedItems.spawn(world, new Vector3d(pos.x + .5, y + .5, z + .5),
            new Vector3d(), new ItemStack(FluidTank.BLOCK));
        harvest(pos);
        var items = at(world, pos.x, y, z, FluidTank.BLOCK);
        var tray = new SimpleItemContainer((short) 1);
        var intake = ContainerPort.of(tray);
        boolean once = items.size() == 1 && DroppedItems.collect(world, items.getFirst(), intake) == 1
            && DroppedItems.collect(world, items.getFirst(), intake) == 0;
        var tank = tray.getItemStack((short) 0);
        var stored = TankItems.contents(tank);
        test.expect(once && (replace ? stored == null
                : stored != null && stored.amount() == amount && fluid.equals(stored.fluid())),
            replace ? "a replacement tank broken on the same tick cannot inherit a full steam reserve"
                : "same-tick tank collection carries " + amount + " mB of " + fluid + " once");
        if (once) {
            if (tank.getMetadata() != null) ItemMetadataValidation.requireValid(tank.getMetadata());
            var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(tank));
            TankItems.place(world, new PlaceBlockEvent(world.getChunkStore(), saved, pos, RotationTuple.NONE));
            test.place(pos.x, y, z, FluidTank.BLOCK, Direction.UP);
        }
        test.later(4, () -> {
            var bag = new SimpleItemContainer((short) 1);
            test.expect(spare != null && DroppedItems.collect(world, spare, ContainerPort.of(bag)) == 1
                    && new ItemStack(FluidTank.BLOCK).equals(bag.getItemStack((short) 0)),
                "the spare tank beside " + fluid + " stays empty after pickup");
            var placed = FluidTank.at(world, pos.x, y, z);
            var supply = placed == null ? null : placed.fluidPort(null);
            test.expect(supply != null && supply.amount() == (replace ? 0 : amount)
                    && (replace || supply.extract(fluid, amount, false) == amount && supply.amount() == 0),
                "saved tank restores the exact " + fluid + " balance once");
            test.place(pos.x, y, z, "air", Direction.UP);
        });
    }

    static void floor(World world, int x, int y, int z) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Blocks.isClear(Blocks.type(world, x + dx, y, z + dz))) {
                Blocks.place(world, x + dx, y, z + dz, "Rock_Stone", Direction.UP);
            }
        }
    }

    private static List<Ref<EntityStore>> at(World world, int x, int y, int z, String id) {
        var store = world.getEntityStore().getStore();
        var items = ItemComponent.getComponentType();
        var transforms = TransformComponent.getComponentType();
        var found = new ArrayList<Ref<EntityStore>>();
        store.forEachChunk(Query.and(items, transforms), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var stack = chunk.getComponent(i, items).getItemStack();
                if (!ItemStack.isEmpty(stack) && stack.getItemId().equals(id)
                        && chunk.getComponent(i, transforms).getPosition().equals(x + .5, y, z + .5)) {
                    found.add(chunk.getReferenceTo(i));
                }
            }
        });
        return found;
    }

    @Nullable
    static Ref<EntityStore> inspect(SelfTest test, World world, int x, int y, int z, String id, @Nullable Long amount) {
        var found = at(world, x, y, z, id);
        var first = found.size() == 1 ? found.getFirst() : null;
        var store = world.getEntityStore().getStore();
        ItemStack result = first == null ? null : store.getComponent(first, ItemComponent.getComponentType()).getItemStack();
        test.expect(!ItemStack.isEmpty(result) && result.getQuantity() == 1
                && Objects.equals(amount, result.getFromMetadataOrNull(ItemEnergy.KEY)),
            "native drop holds " + (amount == null ? "no charge marker" : amount + " E") + " before first movement · " + id
                + " · found " + found.size() + ", carried " + (result == null ? null : result.getFromMetadataOrNull(ItemEnergy.KEY)));
        return first;
    }
}
