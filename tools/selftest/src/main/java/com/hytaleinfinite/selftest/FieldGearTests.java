package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import com.hytaleinfinite.circuitry.mining.Resonance;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.equipment.Equipment.*;

record FieldGearTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                      short slot, Vector3i face) {
    private ItemStack hand() {
        return bar.getInventory().getItemStack(slot);
    }

    private void hold(ItemStack stack) {
        bar.getInventory().setItemStackForSlot(slot, stack, false);
    }

    private void put(String id) {
        test.place(face.x, face.y, face.z, id, Direction.UP);
    }

    private boolean primary() { return FieldTools.activate(world, player.ref(), InteractionType.Primary); }

    void use(Runnable restore) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var before = store.getComponent(ref, Player.getComponentType()).getGameMode();
        if (before != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        test.expect(Resonance.detects(CRYSTAL, "Rock_Crystal_Red_Medium") && Resonance.detects(SILVER, "Ore_Cobalt_Slate")
                && Resonance.detects(DEEP, "Circuitry_Seam_Onyxium") && Resonance.detects(OIL, "Circuitry_Oil_Sand")
                && Resonance.detects(NODE, "Circuitry_Resource_Node_Uranium") && !Resonance.detects(NODE, "Ore_Iron_Stone"),
            "all five survey filters distinguish deposits from ordinary terrain");
        for (var kind : new Equipment[]{CRYSTAL, SILVER, DEEP, OIL, NODE, MACE, RAILGUN}) {
            for (long energy : new long[]{0, 1, kind.capacity() / 2, kind.capacity()}) {
                var stack = charged(new ItemStack(kind.id()), energy);
                test.expect(stack.isValid() && of(stack) == kind && Equipment.energy(stack) == energy,
                    kind + " resolves its charged item and meter at " + energy);
            }
        }
        test.expect(FieldTools.smash(1) == 8 && FieldTools.smash(3) == 32 && FieldTools.smash(10) == 58,
            "the mace converts a falling attack into a heavy strike");
        hold(charged(new ItemStack(OIL.id()), 999));
        test.expect(!Resonance.use(world, player.ref(), true, null) && energy(hand()) == 999, "survey refuses insufficient power");
        int ox = face.x - 10, oy = face.y + 12;
        test.place(ox, oy, face.z, "Circuitry_Oil_Sand", Direction.UP);
        hold(charged(hand(), 3_400));
        test.expect(Resonance.use(world, player.ref(), true, null) && energy(hand()) == 2_400
                && !Resonance.use(world, player.ref(), true, null), "one queued survey charges exactly once");
        int tps = world.getTps();
        test.later(5 * tps + 3, () -> {
            var saved = Resonance.fix(hand(), world);
            test.expect(saved != null && saved == BlockPos.pack(ox, oy, face.z)
                    && Resonance.use(world, player.ref(), false, null) && energy(hand()) == 2_300,
                "find oil horizontally and overhead in another section, save on the tool, then guide for 100 E");
            test.place(ox, oy, face.z, "air", Direction.UP);
            put("Rock_Stone");
            hold(new ItemStack(FieldTools.PICK).withMetadata("CircuitryArea", Codec.BOOLEAN, false));
            test.expect(primary() && Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY,
                "specimen setting lifts one intact rock on the server eye ray");
        });
        test.later(6 * tps + 3, () -> {
            test.expect(FieldTools.activate(world, player.ref(), InteractionType.Secondary) && FieldTools.area(hand()),
                "the pickaxe remembers its excavation setting");
        });
        test.later(7 * tps + 3, () -> {
            put("Rock_Stone");
            test.place(face.x, face.y + 1, face.z, "Rock_Stone", Direction.UP);
            test.expect(primary() && Blocks.type(world, face.x, face.y + 1, face.z) == BlockType.EMPTY,
                "excavation extends across the face of the selected rock");
        });
        test.later(8 * tps + 3, () -> {
            hold(charged(new ItemStack(RAILGUN.id()), 99_999));
            test.expect(!primary() && energy(hand()) == 99_999, "the railgun cannot pay part of an explosive shot");
        });
        test.later(9 * tps + 3, () -> {
            put("Rock_Stone");
            hold(charged(hand(), 300_000));
            test.expect(primary() && energy(hand()) == 200_000 && !primary()
                    && Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY,
                "burst breaks the target, costs exactly 100,000 E and cannot double fire");
        });
        test.later(11 * tps + 3, () -> {
            hold(Equipment.toggle(hand()));
            test.expect(primary() && energy(hand()) == 195_904, "a cutting pulse costs exactly 4,096 E");
        });
        test.later(12 * tps + 3, () -> {
            put("Wood_Oak_Trunk");
            hold(new ItemStack(FieldTools.AXE));
            test.expect(primary() && Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY,
                "the axe still cuts an isolated log");
        });
        test.later(13 * tps + 3, () -> {
            put("Rock_Stone");
            test.place(face.x - 2, face.y - 1, face.z, "Soil_Dirt", Direction.UP);
            test.place(face.x - 2, face.y, face.z, "Plant_Grass_Lush", Direction.UP);
            hold(new ItemStack(FieldTools.WEED, 3));
            test.expect(FieldTools.activate(world, player.ref(), InteractionType.Secondary) && hand().getQuantity() == 2,
                "a weed-clearing wave spends one dose");
        });
        test.later(14 * tps + 3, () -> {
            test.expect(Blocks.type(world, face.x, face.y, face.z).getId().equals("Rock_Stone"),
                "a weed-clearing wave cannot remove rock");
            test.expect(Blocks.type(world, face.x - 2, face.y, face.z) == BlockType.EMPTY
                && Blocks.type(world, face.x - 2, face.y - 1, face.z).getId().equals("Soil_Dirt"),
                "the dose reaches a nearby patch, removes grass and retains the soil");
            test.place(face.x - 2, face.y - 1, face.z, "air", Direction.UP);
            put("air");
            var trees = new TreeGearTests(test, world, player, bar, slot, face);
            var induction = new InductionTests(test, world, player, bar, slot, face);
            var manual = new ManualToolTests(test, world, player, bar, slot, face);
            var gun = new RailgunTests(test, world, player, bar, slot, face);
            var starsteel = new StarsteelTests(test, world, player, bar, slot, face);
            var garden = new WeedKillerTests(test, world, player, bar, slot, face);
            garden.run(() -> starsteel.run(() -> trees.run(() -> induction.run(() -> manual.run(() -> gun.run(() -> {
                if (before != GameMode.Adventure) Player.setGameMode(ref, before, store);
                restore.run();
            }))))));
        });
    }
}
