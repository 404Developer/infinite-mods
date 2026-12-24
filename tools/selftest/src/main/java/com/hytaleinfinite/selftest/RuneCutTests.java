package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Enchantments;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.Locale;
import org.joml.Vector3i;

/** Harvest one actual ore with each handheld mode and keep every source, extra drop and energy debit separate. */
record RuneCutTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                    short slot, Vector3i face) {
    private static final String ORE = "Ore_Iron_Stone", RAW = "Ore_Iron", COBBLE = "Rock_Stone_Cobble";

    static ItemStack rune(ItemStack tool, String title, int rank) {
        var glyph = Enchantments.find("circuitry:" + title.toLowerCase(Locale.ROOT));
        return glyph == null ? tool.withMetadata("CircuitryGlyph" + title, Codec.INTEGER, rank)
            : glyph.write().apply(tool, rank);
    }

    private void hold(ItemStack tool) { bar.getInventory().setItemStackForSlot(slot, tool, false); }
    private ItemStack hand() { return bar.getInventory().getItemStack(slot); }
    private boolean drill() { return EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary); }
    private BlockType target() { return Blocks.type(world, face.x, face.y, face.z); }
    private void place(String id) { test.place(face.x, face.y, face.z, id, Direction.UP); }

    void run(Runnable done) {
        var actor = player.ref().getReference();
        var store = actor.getStore();
        var initial = store.getComponent(actor, Player.getComponentType()).getGameMode();
        if (initial != GameMode.Adventure) Player.setGameMode(actor, GameMode.Adventure, store);
        var visit = new Visit(player, () -> {
            if (initial != GameMode.Adventure) Player.setGameMode(actor, initial, store);
            done.run();
        });
        var drill = EquipmentTests.item(Equipment.DRILL, 20_000);
        var pick = new ItemStack(FieldTools.PICK).withMetadata("CircuitryArea", Codec.BOOLEAN, true);
        for (String id : java.util.List.of("circuitry:yield", "circuitry:specimen")) {
            var design = Enchantments.find(id);
            test.expect(design != null && design.supports().test(drill) && design.supports().test(pick)
                    && design.supports().test(EquipmentTests.item(Equipment.RAILGUN, 24_000))
                    && !design.supports().test(new ItemStack("Tool_Pickaxe_Iron"))
                    && !design.supports().test(new ItemStack("Armor_Iron_Chest")),
                "the infusion category follows tools with controlled drops · " + id);
        }
        var rich = rune(drill, "Yield", 4);
        var intact = rune(rich, "Specimen", 1);
        int pause = EquipmentInteraction.strokeTicks(world, Equipment.DRILL) + 3;
        place(ORE);
        hold(rich);
        try (var guard = BreakGuard.protect(world, face)) {
            test.expect(!drill() && guard.denied() == 1 && rich.equals(hand()) && ORE.equals(target().getId())
                    && visit.count(RAW) == 0, "a protected Yield stroke leaves the ore and full drill charge");
        }
        test.later(pause, () -> {
            try (var policy = MachinePermissions.register(contact -> player.ref().getUuid().equals(contact.builder())
                    && face.equals(contact.x(), contact.y(), contact.z()) && contact.kind() == MachinePermissions.Kind.BREAK
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                test.expect(!drill() && rich.equals(hand()) && ORE.equals(target().getId()) && visit.count(RAW) == 0,
                    "a claim veto also prevents the enchanted stroke");
            }
        });
        test.later(2 * pause, () -> {
            hold(drill);
            if (target() == BlockType.EMPTY) place(ORE);
            try (var policy = MachinePermissions.register(contact -> face.equals(contact.x(), contact.y(), contact.z())
                    && contact.kind() == MachinePermissions.Kind.BREAK ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                test.expect(!drill() && drill.equals(hand()) && ORE.equals(target().getId()),
                    "turning off the glyph does not bypass the same drill claim");
            }
            hold(rich);
        });
        test.later(3 * pause, () -> {
            if (target() == BlockType.EMPTY) place(ORE);
            var price = EquipmentWork.preview(world, hand(), face).cost();
            var before = Equipment.energy(hand());
            test.expect(drill() && price > 0 && target() == BlockType.EMPTY && Equipment.energy(hand()) == before - price
                    && visit.count(RAW) == 5 && visit.count(COBBLE) == 1 && visit.count(ORE) == 0,
                "Yield IV pays for one real drill cut and adds four raw iron while leaving the rock drop alone");
            hold(intact);
            place(ORE);
        });
        test.later(4 * pause, () -> {
            try (var guard = BreakGuard.observe(world, face, () -> { place("air"); place(ORE); })) {
                test.expect(!drill() && guard.actor() != null && intact.equals(hand()) && ORE.equals(target().getId())
                        && visit.count(ORE) == 0, "a same-block replacement during the break callback voids the reserved specimen");
            }
        });
        test.later(5 * pause, () -> {
            if (target() == BlockType.EMPTY) place(ORE);
            test.expect(drill() && target() == BlockType.EMPTY && visit.count(ORE) == 1
                    && visit.count(RAW) == 5 && visit.count(COBBLE) == 1,
                "Specimen takes priority over Yield and returns exactly one intact ore");
            place(ORE);
            hold(rune(pick, "Specimen", 1));
        });
        test.later(6 * pause, () -> {
            test.expect(FieldTools.activate(world, player.ref(), InteractionType.Primary) && target() == BlockType.EMPTY
                    && visit.count(ORE) == 2 && visit.count(RAW) == 5,
                "a Starsteel area cut also honours Specimen without a second harvest");
            place("Circuitry_Uranium_Ore");
            test.place(face.x, face.y + 1, face.z, "Circuitry_Uranium_Ore", Direction.UP);
            test.place(face.x, face.y + 2, face.z, ORE, Direction.UP);
            hold(Equipment.toggle(rich));
        });
        test.later(7 * pause + world.getTps() / 2, () -> {
            var plan = EquipmentWork.preview(world, hand(), face);
            var before = Equipment.energy(hand());
            test.expect(drill() && plan.blocks() == 2 && target() == BlockType.EMPTY
                    && Blocks.type(world, face.x, face.y + 1, face.z) == BlockType.EMPTY
                    && ORE.equals(Blocks.type(world, face.x, face.y + 2, face.z).getId())
                    && Equipment.energy(hand()) == before - plan.cost() && visit.count("Circuitry_Raw_Uranium") == 10,
                "seam mode cuts two connected uranium ore blocks with Yield IV and leaves the adjoining iron · " + plan);
            for (int dy = 0; dy <= 2; dy++) test.place(face.x, face.y + dy, face.z, "air", Direction.UP);
            test.later(world.getTps() / 2, visit::finish);
        });
    }
}
