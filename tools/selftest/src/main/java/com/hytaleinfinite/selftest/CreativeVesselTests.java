package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.TankUse;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** The carried shell is finite. Only its authorized Creative placement supplies unlimited fluid. */
record CreativeVesselTests(SelfTest test, World world, int x, int y, int z) {
    private static final String ID = KineticTank.CREATIVE;
    private static final String FLUID = "SelfTest_Coolant";
    private static final int CAPACITY = 256_000;

    void run(PretendPlayer player, Runnable then) {
        player.stand(x + 2.5, y, z + 2.5);
        test.place(x, y, z, FluidTank.BLOCK, UP);
        test.place(x + 1, y, z, ChargeStations.ID, UP);
        test.later(3, () -> {
            var liquid = FluidLookup.find(world, x, y, z, UP);
            var pipe = ItemLookup.find(world, x, y, z, UP);
            var empty = PackExchangeTests.labelled(new ItemStack(ID));
            int start = CAPACITY - 145;
            test.expect(liquid.insert(FLUID, start, false) == start && TankExchange.supply(empty).isEmpty()
                    && pipe.insert(empty, true) == 1 && liquid.amount() == start && pipe.insert(empty, false) == 1,
                "a named loose Creative Tank enters the fill tray empty and needs real fluid");
            test.later(6, () -> {
                var carried = pipe.extract(1, a -> true, false);
                var proof = TankExchange.drain(carried, Integer.MAX_VALUE);
                test.expect(proof != null && proof.amount() == start && PackExchangeTests.named(carried)
                        && FLUID.equals(proof.liquid()) && liquid.amount() == 0 && pipe.extract(1, a -> true, false) == null,
                    "a carried Creative Tank holds only the partial amount the station paid for");
                var station = ChargeStations.at(world, x + 1, y, z);
                var stack = carried == null ? empty : carried;
                station.output().setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick"), false);
                test.expect(station.inlet().insert(FLUID, 199, false) == 199 && station.port(UP).insert(stack, true) == 1
                        && station.port(UP).insert(stack, false) == 1, "the charging socket accepts the loose section");
                test.later(6, () -> {
                    var tray = station.port(UP);
                    var stopper = tray.extract(1, a -> true, false);
                    test.expect(station.inlet().amount() == 54 && !station.input().isEmpty()
                            && stopper != null && "Ingredient_Stick".equals(stopper.getItemId()),
                        "the blocked charging socket draws exactly 145 mB and holds the finished vessel");
                    test.later(3, () -> {
                        var full = tray.extract(1, a -> true, false);
                        var quote = TankExchange.drain(full, Integer.MAX_VALUE);
                        test.expect(quote != null && quote.amount() == CAPACITY && PackExchangeTests.named(full)
                                && tray.extract(1, a -> true, false) == null && station.inlet().amount() == 54,
                            "the socket returns one full Creative Tank with its own label");
                        if (full != null && quote != null) {
                            full = ItemStack.CODEC.decode(ItemStack.CODEC.encode(full, new ExtraInfo()), new ExtraInfo());
                            placement(player, full);
                            test.expect(pipe.insert(full, false) == 1, "the saved shell can return through a drain tray");
                        }
                        test.later(6, () -> {
                            var spent = pipe.extract(1, a -> true, false);
                            test.expect(PackExchangeTests.named(spent) && TankExchange.drain(spent, 1) == null
                                    && liquid.amount() == CAPACITY && FLUID.equals(liquid.fluid()) && pipe.extract(1, a -> true, false) == null,
                                "the stored liquid leaves exactly once and the returned shell has no unlimited supply");
                            for (int dx : new int[]{0, 1, 3, 4}) test.place(x + dx, y, z, "air", UP);
                            test.later(3, then);
                        });
                    });
                });
            });
        });
    }

    private boolean place(PretendPlayer player, ItemStack stack, int dx, boolean spend) {
        var actor = player.ref().getReference();
        var bar = actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var at = new Vector3i(x + dx, y, z);
        var held = bar.getInventory();
        var slot = bar.getActiveSlot();
        held.setItemStackForSlot(slot, stack, false);
        var turn = RotationTuple.NONE;
        var rotation = new BlockRotation(turn.yaw().toPacket(), turn.pitch().toPacket(), turn.roll().toPacket());
        return BlockPlaceUtils.placeBlock(actor, stack, ID, held, new Vector3i(0, 1, 0), at, rotation, (byte) slot, spend,
            Blocks.sectionRef(world, at.x, at.y, at.z), world.getChunkStore().getStore(), actor.getStore(),
            false, false, false);
    }

    private void placement(PretendPlayer player, ItemStack full) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var old = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot() < 0) bar.setActiveSlot((byte) 0, ref, store);
        var hand = bar.getInventory();
        var slot = bar.getActiveSlot();
        try {
            Player.setGameMode(ref, GameMode.Adventure, store);
            test.expect(!place(player, full, 3, true) && full.equals(hand.getItemStack(slot))
                    && Blocks.type(world, x + 3, y, z) == BlockType.EMPTY,
                "an Adventure player cannot turn the finite contents into a source");
            test.expect(!place(player, new ItemStack(ID), 3, true)
                    && Blocks.type(world, x + 3, y, z) == BlockType.EMPTY,
                "an empty Creative vessel also cannot give an Adventure player a source");
            Player.setGameMode(ref, GameMode.Creative, store);
            boolean[] denied = {false};
            try (var rule = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x + 3 && c.y() == y && c.z() == z) {
                    denied[0] = player.ref().getUuid().equals(c.builder()) && c.kind() == MachinePermissions.Kind.PLACE;
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            })) {
                test.expect(!place(player, full, 3, false) && full.equals(hand.getItemStack(slot)) && denied[0],
                    "a claim vetoes placement with its liquid selected");
            }
            test.place(x + 3, y, z, ID, UP);
            test.expect("Water".equals(FluidLookup.find(world, x + 3, y, z, UP).fluid()),
                "a cancelled source leaves no sample for its replacement");
            test.place(x + 3, y, z, "air", UP);
            try (var rule = MachinePermissions.register(c -> {
                if (c.world() == world && c.x() == x + 3 && c.y() == y && c.z() == z)
                    hand.setItemStackForSlot(slot, new ItemStack("Ingredient_Stick"), false);
                return MachinePermissions.Decision.PASS;
            })) {
                test.expect(!place(player, full, 3, false) && Blocks.type(world, x + 3, y, z) == BlockType.EMPTY,
                    "a changed Creative hand cannot leave a stale sample");
            }
            var target = new Vector3i(x + 3, y, z);
            hand.setItemStackForSlot(slot, full, false);
            var preview = new PlaceBlockEvent(world.getChunkStore(), full, new Vector3i(target), RotationTuple.NONE);
            BlockDrops.preview(preview, () -> store.invoke(ref, preview));
            test.place(x + 3, y, z, ID, UP);
            test.expect("Water".equals(FluidLookup.find(world, x + 3, y, z, UP).fluid()),
                "consulting a Creative placement cannot install the sample on another block");
            test.place(x + 3, y, z, "air", UP);
            var moved = new PlaceBlockEvent(world.getChunkStore(), full, new Vector3i(target), RotationTuple.NONE);
            store.invoke(ref, moved);
            moved.getTargetBlock().add(0, 1, 0);
            test.place(x + 3, y, z, ID, UP);
            test.expect(!moved.isCancelled() && "Water".equals(FluidLookup.find(world, x + 3, y, z, UP).fluid()),
                "redirecting the request prevents a later install at its old position");
            test.place(x + 3, y, z, "air", UP);
            var malformed = new FluidStore(CAPACITY + 1);
            malformed.set(FLUID, CAPACITY + 1);
            var forged = full.withMetadata("CreativeTankContents", FluidStore.CODEC, malformed);
            test.expect(!place(player, forged, 3, false) && TankExchange.supply(forged).isEmpty(),
                "an oversized shell cannot create a source or release fluid");
            test.expect(place(player, full, 3, false) && full.equals(hand.getItemStack(slot)),
                "a live Creative placement copies only the selection");
            var source = FluidLookup.find(world, x + 3, y, z, UP);
            test.expect(source != null && source.extract(FLUID, CAPACITY + 1, false) == CAPACITY + 1,
                "the placed section uses the carried liquid identity");
            test.expect(!place(player, full, 4, false) && Blocks.type(world, x + 4, y, z) == BlockType.EMPTY
                    && source != null && FLUID.equals(source.fluid()),
                "a second loaded section cannot override a neighboring creative volume");
            hand.setItemStackForSlot(slot, new ItemStack(ID), false);
            var copy = TankUse.use(world, ref, new Vector3i(x + 3, y, z))
                ? TankExchange.drain(hand.getItemStack(slot), Integer.MAX_VALUE) : null;
            test.expect(copy != null && FLUID.equals(copy.liquid()) && copy.amount() == CAPACITY,
                "Use with an empty Creative Tank picks a working copy into a paid shell");
            test.place(x + 3, y, z, "air", UP);
            test.place(x + 3, y, z, ID, UP);
            test.expect("Water".equals(FluidLookup.find(world, x + 3, y, z, UP).fluid()),
                "a paid selection is consumed on the first spawn");
        } finally {
            hand.clear();
            Player.setGameMode(ref, old, store);
        }
    }
}
