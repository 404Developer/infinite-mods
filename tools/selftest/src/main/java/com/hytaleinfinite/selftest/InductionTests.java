package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import com.hytaleinfinite.circuitry.mining.Resonance;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.equipment.Equipment.*;
import static com.hytaleinfinite.selftest.EquipmentTests.item;

/** Exercise the real hand and charge bands. Measure each debit on the same tick as its action. */
record InductionTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                      short slot, Vector3i face) {
    private ItemStack hand() { return bar.getInventory().getItemStack(slot); }
    private void hold(ItemStack stack) { bar.getInventory().setItemStackForSlot(slot, stack, false); }
    private void put(int dx, String id) { test.place(face.x + dx, face.y, face.z, id, Direction.UP); }
    private boolean air(int dx) { return Blocks.type(world, face.x + dx, face.y, face.z) == BlockType.EMPTY; }
    private boolean stroke() { return EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary); }

    static ItemStack rank(ItemStack stack, int level) {
        for (int i = 1; i <= level; i++) stack = Glyph.INDUCTION.raise(stack, i > 3);
        return stack;
    }

    void run(Runnable next) {
        for (var kind : new Equipment[]{DRILL, FORESTRY, CRYSTAL, SILVER, DEEP, OIL, NODE, MACE,
                RAILGUN, PULSE, VECTOR, ION, HARNESS}) {
            var base = item(kind, 0);
            var normal = rank(base, 3);
            var boosted = rank(item(kind, kind.capacity()), 7);
            test.expect(Glyph.INDUCTION.level(normal) == 3 && Glyph.INDUCTION.raise(normal, false) == null
                && Glyph.INDUCTION.level(boosted) == 7 && operatingCost(base, 1_000) == 1_000
                && operatingCost(normal, 1_000) == 625 && operatingCost(boosted, 1_000) == 250
                && operatingCost(boosted, 1) == 1 && operatingCost(boosted, 0) == 0,
                kind + " accepts ordinary and overcharged Induction with a 75% savings limit");
        }
        var tools = new SimpleItemContainer((short) 2);
        var unused = new SimpleItemContainer((short) 4);
        tools.setItemStackForSlot((short) 0, rank(item(BANK, 512), 3));
        tools.setItemStackForSlot((short) 1, rank(item(OIL, 0), 3));
        test.expect(supply(unused, tools, unused) == 512 && energy(tools.getItemStack((short) 0)) == 0
            && energy(tools.getItemStack((short) 1)) == 512, "Induction cannot discount a bank transfer at either end");

        put(0, "Circuitry_Oil_Sand");
        hold(rank(item(OIL, 624), 3));
        test.expect(!Resonance.use(world, player.ref(), true, null) && energy(hand()) == 624,
            "Induction III refuses an underfunded rescan without starting a cooldown");
        hold(charged(hand(), 625));
        test.expect(Resonance.use(world, player.ref(), true, null) && energy(hand()) == 0,
            "625 E funds an Induction III survey down to the empty model");
        test.later(5 * world.getTps() + 3, () -> {
            var fix = Resonance.fix(hand(), world);
            test.expect(fix != null && fix == BlockPos.pack(face.x, face.y, face.z) && energy(hand()) >= 5 * 384,
                "survey and passive renewal coexist through item model changes");
            hold(charged(hand(), 62));
            test.expect(!Resonance.use(world, player.ref(), false, null) && energy(hand()) == 62,
                "a fractional 62.5 E guidance cost rounds up");
            hold(charged(hand(), 63));
            test.expect(Resonance.use(world, player.ref(), false, null) && energy(hand()) == 0,
                "guidance accepts the last 63 E without losing the fix");
            drill(next);
        });
    }

    private void drill(Runnable next) {
        put(0, "Ore_Iron_Stone");
        put(1, "Ore_Iron_Stone");
        var base = item(DRILL, 0);
        long single = EquipmentWork.preview(world, base, face).cost();
        var tool = rank(toggle(base), 3);
        var quote = EquipmentWork.preview(world, tool, face);
        long one = Math.ceilDiv(5 * single, 8);
        long two = Math.ceilDiv(10 * single, 8);
        hold(charged(tool, two - 1));
        test.expect(one < single && quote.blocks() == 2 && quote.cost() == two
            && !stroke() && !air(0) && !air(1) && energy(hand()) == two - 1,
            "a priced seam never starts one E below its discounted quote");
        int time = EquipmentInteraction.strokeTicks(world, DRILL) + 1;
        test.later(time, () -> {
            hold(charged(tool, two));
            try (var guard = BreakGuard.protect(world, new Vector3i(face).add(1, 0, 0))) {
                test.expect(stroke() && air(0) && !air(1) && guard.denied() == 1
                    && energy(hand()) == two - one && alternate(hand()) && Glyph.INDUCTION.level(hand()) == 3,
                    "the second ore's veto refunds only the unused part of the discounted reservation");
            }
            put(1, "air");
        });
        test.later(2 * time, () -> {
            put(0, "Wood_Oak_Trunk");
            long full = EquipmentWork.preview(world, item(FORESTRY, 0), face).cost();
            long due = Math.ceilDiv(5 * full, 8);
            hold(rank(item(FORESTRY, due), 3));
            test.expect(due < full && stroke() && air(0) && energy(hand()) == 0,
                "the forestry motor cuts immediately at its discounted price");
            test.later(EquipmentInteraction.strokeTicks(world, FORESTRY) + 1, () -> {
                hold(rank(item(FORESTRY, 5), 7));
                test.expect(stroke() && energy(hand()) == 3,
                    "an overcharged idle saw still pays two whole E out of five");
                var storm = new StormMaceTests(test, world, player, bar, slot);
                mace(1_279, 1_279, () -> mace(11_519, 10_239, () -> mace(11_520, 0, () -> storm.run(next))));
            });
        });
    }

    private void mace(long before, long expected, Runnable next) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var look = TargetUtil.getLook(ref, store);
        var point = new Vector3d(look.getPosition()).fma(2.5, look.getDirection()).sub(0, .25, 0);
        var npc = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(point), new Rotation3f());
        // A valid NPC reference can precede its hitbox or spatial-index entry. Wait for this
        // particular body in the real melee ray, then attempt the strike exactly once.
        test.when(() -> {
            if (npc == null || !npc.first().isValid()) return true;
            var body = store.getComponent(npc.first(), TransformComponent.getComponentType());
            var bounds = store.getComponent(npc.first(), BoundingBox.getComponentType());
            if (body == null || bounds == null) return false;
            var aim = TargetUtil.getLook(ref, store);
            var box = bounds.getBoundingBox();
            var center = new Vector3d(box.min).add(box.max).mul(.5);
            body.setPosition(new Vector3d(aim.getPosition()).fma(2.5, aim.getDirection()).sub(center));
            return npc.first().equals(FieldRay.aim(world, ref, aim.getPosition(), aim.getDirection(), 7).target());
        }, world.getTps(), () -> {
            if (test.expect(npc != null && npc.first().isValid(), "live melee target for " + before + " E")) {
                var enemy = npc.first();
                hold(rank(Glyph.EDGE.raise(item(MACE, before), false), 3));
                var aim = TargetUtil.getLook(ref, store);
                boolean target = enemy.equals(FieldRay.aim(world, ref, aim.getPosition(), aim.getDirection(), 7).target());
                boolean hit = target && FieldTools.activate(world, player.ref(), InteractionType.Primary);
                test.expect(hit && energy(hand()) == expected
                    && Glyph.EDGE.level(hand()) == 1 && Glyph.INDUCTION.level(hand()) == 3,
                    "Induction III with Edge pays only funded mace effects at " + before + " E, left " + energy(hand())
                        + ", target " + target + ", hit " + hit);
                if (enemy.isValid()) store.removeEntity(enemy, RemoveReason.REMOVE);
            }
            test.later(world.getTps(), next);
        });
    }
}
