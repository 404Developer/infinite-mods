package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.itemanimation.config.ItemPlayerAnimations;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.equipment.Equipment.*;
import static com.hytaleinfinite.selftest.EquipmentTests.item;
import static com.hytaleinfinite.selftest.EquipmentTests.tooltip;

/** Check the native hold bindings and replay their server strokes on the visitor's active hand. */
record HeldToolTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                     short slot, Vector3i face) {
    static void bindings(SelfTest test, ItemStack stack) {
        boolean drill = Equipment.of(stack) == DRILL;
        test.expect(gesture(stack, InteractionType.Primary, drill ? "Bore" : "Cut", drill ? .25f : .6f),
            stack.getItemId() + " repeats only while held, with one powered motion per approved stroke");
        test.expect(gesture(stack, InteractionType.Secondary, "Toggle", .2f),
            stack.getItemId() + " changes mode once per fresh right click");
    }

    private static boolean gesture(ItemStack stack, InteractionType type, String animation, float seconds) {
        String id = stack.getItem().getInteractions().get(type);
        var root = id == null ? null : RootInteraction.getAssetMap().getAsset(id);
        boolean held = type == InteractionType.Primary;
        if (root == null || root.getInteractionIds().length != 1 || root.toPacket().requireNewClick == held
                || held && (root.getClickQueuingTimeout() != 0 || root.getCooldown() == null
                    || root.getCooldown().cooldown != seconds)) {
            return false;
        }
        var action = Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        if (!(action instanceof EquipmentInteraction) || !(action.toPacket() instanceof SimpleInteraction gate)
                || gate.waitForDataFrom != WaitForDataFrom.Server || gate.failed >= 0 || gate.next < 0) {
            return false;
        }
        var motion = Interaction.getAssetMap().getAsset(gate.next);
        var gestures = ItemPlayerAnimations.getAssetMap().getAsset(stack.getItem().getPlayerAnimationsId());
        var clip = gestures == null ? null : gestures.getAnimations().get(animation);
        return motion != null && motion.toPacket() instanceof SimpleInteraction end && end.next < 0 && end.failed < 0
            && motion.getRunTime() == seconds && motion.getEffects().isClearAnimationOnFinish()
            && animation.equals(motion.getEffects().getItemAnimationId()) && clip != null && !clip.looping
            && clip.firstPerson != null && clip.thirdPerson != null && clip.thirdPersonMoving != null;
    }

    private ItemStack hand() {
        return bar.getInventory().getItemStack(slot);
    }

    private void hold(ItemStack stack) {
        bar.getInventory().setItemStackForSlot(slot, stack, false);
    }

    private boolean stroke() {
        return EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary);
    }

    private Vector3i target() {
        var ref = player.ref().getReference();
        var look = TargetUtil.getLook(ref, ref.getStore());
        return EquipmentWork.target(world, look.getPosition(), look.getDirection());
    }

    private long emptyWarnings() {
        return player.messages().stream().filter("circuitry.equipment.empty"::equals).count();
    }

    void use(Runnable restore) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var before = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var items = bar.getInventory();
        short other = (short) ((slot + 1) % items.getCapacity());
        var saved = items.getItemStack(other);
        long warnings = emptyWarnings();
        int drill = EquipmentInteraction.strokeTicks(world, DRILL);
        int saw = EquipmentInteraction.strokeTicks(world, FORESTRY);
        int cut = 6 * drill;
        int creative = cut + 3 * saw + drill;
        test.later(creative, () -> Player.setGameMode(ref, GameMode.Creative, store));
        int forestry = creativeHold(creative, DRILL, 2, "Rock_Stone");
        int finish = creativeHold(forestry, FORESTRY, 5, "Wood_Oak_Trunk");
        test.later(finish, () -> {
            if (before != GameMode.Creative) {
                Player.setGameMode(ref, before, store);
            }
            if (ItemStack.isEmpty(saved)) {
                items.removeItemStackFromSlot(other, false);
            } else {
                items.setItemStackForSlot(other, saved, false);
            }
            restore.run();
        });
        if (before != GameMode.Adventure) {
            Player.setGameMode(ref, GameMode.Adventure, store);
        }
        hold(Equipment.toggle(item(DRILL, 3_400)));
        test.expect(target() == null && stroke() && Equipment.energy(hand()) == 3_398
                && (DRILL.id() + "_Low").equals(hand().getItemId()) && tooltip(hand(), "seam"),
            "spinning in air pays 2 E, crosses a charge band and retains seam mode");
        var replacement = item(FORESTRY, 800);
        items.setItemStackForSlot(other, replacement, false);
        bar.setActiveSlot((byte) other, ref, store);
        test.expect(!stroke() && replacement.equals(items.getItemStack(other)) && Equipment.energy(hand()) == 3_398,
            "changing the active hand cannot bypass the current stroke or charge either tool again");
        bar.setActiveSlot((byte) slot, ref, store);
        items.setItemStackForSlot(other, new ItemStack(BANK.id()), false);
        test.later(drill, () -> test.expect(stroke() && !stroke() && Equipment.energy(hand()) == 3_396 && tooltip(hand(), "seam"),
            "a held drill resumes on the next stroke and ignores a duplicate in the same tick"));
        // No more native callbacks after release. Leave a whole stroke idle before pressing again.
        test.later(3 * drill, () -> {
            test.expect(Equipment.energy(hand()) == 3_396, "releasing the drill stops the drain");
            hold(item(DRILL, 1));
            test.expect(stroke() && Equipment.energy(hand()) == 0 && DRILL.id().equals(hand().getItemId()),
                "one last partial charge runs one stroke and returns to the empty model");
        });
        for (int i : new int[]{4, 5}) {
            test.later(i * drill, () -> test.expect(!stroke() && Equipment.energy(hand()) == 0,
                "holding an empty Adventure drill cannot run the motor"));
        }
        test.later(cut, () -> {
            test.expect(emptyWarnings() == warnings + 1, "an empty held tool gives one reminder across repeated attempts");
            hold(item(FORESTRY, 6_700));
            test.expect(target() == null && stroke() && Equipment.energy(hand()) == 6_695
                    && (FORESTRY.id() + "_Half").equals(hand().getItemId()) && tooltip(hand(), "single"),
                "the forestry motor starts in air, spends 5 E and refreshes its lamp and description");
        });
        test.later(cut + saw, () -> test.expect(stroke() && Equipment.energy(hand()) == 6_690 && tooltip(hand(), "single"),
            "a second forestry stroke has its own cadence and cost"));
        test.later(cut + 2 * saw, this::wood);
        test.later(cut + 3 * saw, () -> {
            var bank = items.getItemStack(other);
            test.expect(Equipment.of(bank) == BANK && Equipment.energy(bank) == 0 && tooltip(bank, "on"),
                "a new bank in an inactive hotbar slot gains a description meter without visiting the charger");
            underfunded();
        });
    }

    /** A held tool spends charge in Creative air, but a real cut stays free, even on an empty cell. */
    private int creativeHold(int start, Equipment kind, int cost, String block) {
        int ticks = EquipmentInteraction.strokeTicks(world, kind);
        int remaining = 1_000 - 2 * cost;
        test.later(start, () -> {
            hold(item(kind, 1_000));
            creativeAir(kind, 1_000, 1_000 - cost);
        });
        test.later(start + ticks, () -> creativeAir(kind, 1_000 - cost, remaining));
        test.later(start + 3 * ticks, () -> {
            test.expect(Equipment.energy(hand()) == remaining && tooltip(hand(), "single"),
                "releasing the Creative " + kind + " leaves the displayed " + remaining + " E untouched");
            creativeCut(kind, block, remaining);
        });
        test.later(start + 4 * ticks, () -> {
            hold(item(kind, 1));
            creativeAir(kind, 1, 0);
        });
        test.later(start + 5 * ticks, () -> creativeAir(kind, 0, 0));
        test.later(start + 6 * ticks, () -> creativeCut(kind, block, 0));
        return start + 7 * ticks;
    }

    private void creativeAir(Equipment kind, int before, int expected) {
        test.expect(Equipment.energy(hand()) == before && target() == null && stroke() && Equipment.of(hand()) == kind
                && Equipment.energy(hand()) == expected && tooltip(hand(), "single"),
            "Creative " + kind + " in air updates the description from " + before + " to " + expected + " E");
    }

    private void creativeCut(Equipment kind, String block, int energy) {
        test.place(face.x, face.y, face.z, block, Direction.UP);
        test.expect(face.equals(target()) && EquipmentWork.preview(world, hand(), face).blocks() == 1
                && stroke() && Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY
                && Equipment.of(hand()) == kind && Equipment.energy(hand()) == energy && tooltip(hand(), "single"),
            "Creative " + kind + " harvests " + block + " while retaining " + energy + " E");
        if (Blocks.type(world, face.x, face.y, face.z) != BlockType.EMPTY) {
            test.place(face.x, face.y, face.z, "air", Direction.UP);
        }
    }

    private void wood() {
        test.place(face.x, face.y, face.z, "Wood_Oak_Trunk", Direction.UP);
        var job = EquipmentWork.preview(world, hand(), face);
        test.expect(face.equals(target()) && job.blocks() == 1 && job.cost() > 0 && stroke()
                && Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY
                && Equipment.energy(hand()) == 6_690 - job.cost(),
            "a held forestry tool reaching timber pays exactly the live harvest quote without an air surcharge");
    }

    private void underfunded() {
        test.place(face.x, face.y, face.z, "Rock_Stone", Direction.UP);
        long cost = EquipmentWork.preview(world, item(DRILL, 1_000), face).cost();
        hold(item(DRILL, cost - 1));
        test.expect(face.equals(target()) && cost > 0 && !stroke() && Equipment.energy(hand()) == cost - 1
                && Blocks.type(world, face.x, face.y, face.z) != BlockType.EMPTY,
            "an unaffordable cut leaves the full block and the last charge untouched");
        test.place(face.x, face.y, face.z, "air", Direction.UP);
    }
}
