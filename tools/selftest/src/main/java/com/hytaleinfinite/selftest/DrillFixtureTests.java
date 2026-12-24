package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A single powered stroke must leave a protected fixture intact, even when a listener changes its contents. */
record DrillFixtureTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                         short slot, Vector3i at) {
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String BENCH = "Bench_WorkBench";
    private static final String BATTERY = "Circuitry_High_Capacity_Battery";

    private ItemStack hand() { return bar.getInventory().getItemStack(slot); }
    private void equip(ItemStack stack) { bar.getInventory().setItemStackForSlot(slot, stack, false); }
    private boolean stroke() { return EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary); }
    private void put(String block) { test.place(at.x, at.y, at.z, block, Direction.UP); }
    private BlockType block() { return Blocks.type(world, at.x, at.y, at.z); }
    private EquipmentWork.Estimate preview() { return EquipmentWork.preview(world, hand(), at); }
    private ItemContainerBlock chest() {
        return BlockEntities.get(ItemContainerBlock.getComponentType(), world, at.x, at.y, at.z);
    }

    private void materials() {
        var cell = new Vector3i(at).add(4, 2, 0);
        for (String id : new String[]{"Soil_Clay", "Rock_Stone", "Wood_Oak_Trunk", "Rock_Volcanic",
                "Metal_Goblin_Iron", "Furniture_Goblin_Stool", "Deco_Target", "Ore_Copper_Stone", "Ore_Iron_Stone",
                "Ore_Silver_Stone", "Ore_Gold_Stone", "Ore_Thorium_Sandstone", "Ore_Cobalt_Slate",
                "Ore_Adamantite_Magma", "Ore_Mithril_Stone"}) {
            test.place(cell.x, cell.y, cell.z, id, Direction.UP);
            var quote = EquipmentWork.preview(world, hand(), cell);
            test.expect(quote.blocks() == 1 && quote.cost() > 0, "powered pick and shovel survey " + id + " · " + quote);
            test.place(cell.x, cell.y, cell.z, "air", Direction.UP);
        }
    }

    void run(Runnable done) {
        var ref = player.ref().getReference();
        var mode = ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        var previous = hand();
        var drill = EquipmentTests.item(Equipment.DRILL, 4_000);
        equip(drill);
        materials();
        for (int dx = -1; dx <= 1; dx++) test.place(at.x + dx, at.y - 1, at.z, "Rock_Stone", Direction.UP);
        put(CHEST);
        int step = EquipmentInteraction.strokeTicks(world, Equipment.DRILL) + 4;
        test.later(step, () -> {
            var coin = new ItemStack("Ingredient_Bar_Iron");
            var inventory = chest().getItemContainer();
            var before = hand();
            test.expect(preview().blocks() == 1 && EquipmentWork.preview(world, Equipment.toggle(before), at).blocks() == 0,
                "a direct single stroke can recover a closed empty chest while seam mode leaves it intact");
            try (var claim = BreakGuard.observe(world, at, () -> inventory.setItemStackForSlot((short) 0, coin))) {
                test.expect(!stroke() && player.ref().getUuid().equals(claim.actor()) && chest() != null
                        && before.equals(hand()) && coin.equals(chest().getItemContainer().getItemStack((short) 0))
                        && preview().blocks() == 0,
                    "a chest deposit inside the native break callback vetoes the stroke and returns its reserve");
            }
            inventory.removeItemStackFromSlot((short) 0);
        });
        test.later(2 * step, () -> {
            var replacement = new ItemStack("Tool_Pickaxe_Iron");
            try (var claim = BreakGuard.observe(world, at, () -> equip(replacement))) {
                test.expect(!stroke() && player.ref().getUuid().equals(claim.actor()) && replacement.equals(hand())
                    && chest() != null && chest().getItemContainer().isEmpty(),
                    "a changed hand cannot authorize the fixture cut or receive the reserved tool's refund");
            }
            equip(drill);
        });
        test.later(3 * step, () -> {
            extract(CHEST);
            if (block() != BlockType.EMPTY) put("air");
            put(BENCH);
        });
        test.later(4 * step, () -> {
            var other = filler();
            var saw = new AtomicBoolean();
            var before = hand();
            try (var claim = MachinePermissions.register(contact -> {
                if (contact.world() == world && player.ref().getUuid().equals(contact.builder())
                        && contact.kind() == MachinePermissions.Kind.BREAK
                        && BlockPos.pack(contact.x(), contact.y(), contact.z()) == other) {
                    saw.set(true);
                    return Decision.DENY;
                }
                return Decision.PASS;
            })) {
                test.expect(!stroke() && saw.get() && before.equals(hand()) && BENCH.equals(block().getId()),
                    "a claim on the second bench cell protects the entire bench and refunds the operator");
            }
        });
        test.later(5 * step, () -> {
            long other = filler();
            var before = hand();
            try (var veto = BreakGuard.protect(world, new Vector3i(BlockPos.x(other), BlockPos.y(other), BlockPos.z(other)))) {
                test.expect(!stroke() && veto.denied() == 1 && before.equals(hand()) && BENCH.equals(block().getId()),
                    "a native break veto on the second bench cell wins over all grants");
            }
        });
        test.later(6 * step, () -> {
            long other = filler();
            extract(BENCH);
            test.expect(Blocks.type(world, BlockPos.x(other), BlockPos.y(other), BlockPos.z(other)) == BlockType.EMPTY,
                "one successful bench cut clears the second cell");
            if (block() != BlockType.EMPTY) put("air");
            put(BATTERY);
        });
        test.later(7 * step, () -> {
            var bank = Batteries.at(world, at.x, at.y, at.z);
            bank.setEnergy(1);
            test.expect(preview().blocks() == 0 && bank.getAmount() == 1, "even a one-unit battery reserve blocks the drill");
            bank.setEnergy(0);
            extract(BATTERY);
        });
        var bare = new BareControlTests(test, world, player, bar, slot, at);
        test.later(8 * step, () -> bare.run(() -> new WrenchFittingTests(test, world, player, bar, slot, at).run(() -> {
            if (block() != BlockType.EMPTY) put("air");
            for (int dx = -1; dx <= 1; dx++) test.place(at.x + dx, at.y - 1, at.z, "air", Direction.UP);
            equip(previous);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, ref.getStore());
            done.run();
        })));
    }

    private long filler() {
        long origin = BlockPos.pack(at.x, at.y, at.z);
        return Arrays.stream(Blocks.spaces(world, at.x, at.y, at.z)).filter(p -> p != origin).findFirst().orElse(origin);
    }

    private void extract(String id) {
        var quote = preview();
        long before = Equipment.energy(hand());
        test.expect(stroke() && quote.blocks() == 1 && quote.cost() > 0 && block() == BlockType.EMPTY
                && Equipment.energy(hand()) == before - quote.cost(), "single paid native cut of " + id + " · " + quote);
        test.later(2, () -> {
            int count = 0;
            for (var ref : DroppedItems.within(world, new Vector3d(at).sub(2, 2, 2), new Vector3d(at).add(3, 3, 3))) {
                var stack = ref.getStore().getComponent(ref, ItemComponent.getComponentType()).getItemStack();
                if (id.equals(stack.getItemId())) count += stack.getQuantity();
            }
            test.expect(count == 1, "exactly one ordinary or packed drop of " + id + " · " + count);
        });
    }
}
