package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.asset.type.itemanimation.config.ItemPlayerAnimations;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.FieldTools;
import org.joml.Vector3i;

/** Play through the actual item bindings, including both modes in a Creative test world. */
record StarsteelSwingTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                           short slot, Vector3i face) {
    private static final String ROCK = "Rock_Stone";
    private ItemStack hand() { return bar.getInventory().getItemStack(slot); }
    private void hold(ItemStack item) { bar.getInventory().setItemStackForSlot(slot, item, false); }
    private void fill(String id) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
            var previous = Blocks.type(world, face.x + dx, face.y + dy, face.z);
            if ("air".equals(id) ? previous == BlockType.EMPTY : previous != null && id.equals(previous.getId())) continue;
            test.place(face.x + dx, face.y + dy, face.z, id, Direction.UP);
        }
    }

    private int cleared() {
        int n = 0;
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
            if (Blocks.type(world, face.x + dx, face.y + dy, face.z) == BlockType.EMPTY) n++;
        }
        return n;
    }

    private void press(InteractionType action) {
        var ref = player.ref().getReference();
        var root = HeldToolAssetTests.binding(hand(), action);
        var type = InteractionModule.get().getInteractionManagerComponent();
        boolean[] started = {false};
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, commands) -> {
            for (int i = 0; i < chunk.size(); i++) if (ref.equals(chunk.getReferenceTo(i))) {
                var manager = chunk.getComponent(i, type);
                var ctx = InteractionContext.forInteraction(manager, ref, action, commands);
                started[0] = root != null && manager.tryStartChain(ref, commands, action, ctx, root);
            }
        });
        test.expect(started[0], "Starsteel " + action + " starts through the equipped item");
    }

    private void swing(String item, String table, String motion) {
        var tool = new ItemStack(item);
        var animations = ItemPlayerAnimations.getAssetMap().getAsset(tool.getItem().getPlayerAnimationsId());
        var clip = animations == null ? null : animations.getAnimations().get(motion);
        var root = HeldToolAssetTests.binding(tool, InteractionType.Primary);
        var start = root == null ? null : Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        var effect = start == null ? null : start.getEffects();
        test.expect(table.equals(tool.getItem().getPlayerAnimationsId()) && clip != null && !clip.looping
                && CommonAssetRegistry.getByName(clip.firstPerson) != null
                && CommonAssetRegistry.getByName(clip.thirdPerson) != null
                && CommonAssetRegistry.getByName(clip.thirdPersonMoving) != null && effect != null
                && motion.equals(effect.getItemAnimationId()) && start.getRunTime() > 0
                && SoundEvent.getAssetMap().getAsset(effect.getLocalSoundEventId()) != null
                && SoundEvent.getAssetMap().getAsset(effect.getWorldSoundEventId()) != null,
            item + " starts a real " + motion + " swing in first person, third person and while moving with swing audio");
    }

    private boolean labelled(ItemStack pick, String key) {
        var display = pick.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var title = display == null ? null : display.getName();
        var text = display == null ? null : display.getDescription();
        var lines = text == null ? null : text.getFormattedMessage().children;
        if (Glyph.YIELD.level(pick) > 0) {
            if (lines == null || lines.length != 3 || !"circuitry.soul.ranks".equals(lines[0].messageId)) return false;
            lines = lines[2].children;
        }
        return title != null && "Field kit".equals(title.getRawText()) && lines != null && lines.length == 5
            && "circuitry.equipment.mode".equals(lines[0].messageId) && key.equals(lines[2].messageId)
            && "My custom notes".equals(lines[4].rawText);
    }

    void run(Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var original = motion.getMovementStates();
        var oldMode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        int step = world.getTps() / 2 + 5;
        swing(FieldTools.PICK, "Pickaxe", "Mine");
        swing(FieldTools.AXE, "Hatchet", "Chop");
        var pick = new ItemStack(FieldTools.PICK).withMetadata(ItemDisplayMetadata.KEYED_CODEC,
            new ItemDisplayMetadata(Message.raw("Field kit"), Message.raw("My custom notes")));
        test.expect(FieldTools.area(pick) && !FieldTools.area(new ItemStack(FieldTools.AXE)),
            "a fresh Starsteel Pickaxe defaults to 3 × 3 excavation");
        hold(pick);
        fill(ROCK);
        test.later(step, () -> press(InteractionType.Primary));
        test.later(step * 2, () -> {
            test.expect(cleared() == 9, "the fresh pick clears all nine stones in Adventure · " + cleared());
            Player.setGameMode(ref, GameMode.Creative, store);
            fill(ROCK);
        });
        test.later(step * 3, () -> press(InteractionType.Primary));
        test.later(step * 4, () -> {
            test.expect(cleared() == 9, "the fresh pick clears all nine stones in Creative · " + cleared());
            fill(ROCK);
            press(InteractionType.Secondary);
        });
        test.later(step * 5, () -> {
            var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(hand(), new ExtraInfo()), new ExtraInfo());
            test.expect(!FieldTools.area(saved) && labelled(saved, "circuitry.equipment.pickSpecimen"),
                "a right click selects intact collection and keeps the tooltip, custom name and text through saving");
            hold(saved);
            press(InteractionType.Primary);
        });
        test.later(step * 6, () -> {
            test.expect(cleared() == 1, "collect intact mode cuts only one stone in Creative");
            press(InteractionType.Secondary);
        });
        test.later(step * 7, () -> {
            test.expect(FieldTools.area(hand()) && labelled(hand(), "circuitry.equipment.pickArea"),
                "the next right click restores area mining without repeating the mode label");
            var crouch = original.clone();
            crouch.crouching = true;
            motion.setMovementStates(crouch);
            fill(ROCK);
            press(InteractionType.Primary);
        });
        test.later(step * 8, () -> {
            test.expect(cleared() == 1 && FieldTools.area(hand()), "crouching narrows only this area cut to one stone");
            motion.setMovementStates(original);
            Player.setGameMode(ref, oldMode, store);
            fill(ROCK);
        });
        test.later(step * 9, () -> {
            var corner = new Vector3i(face).add(1, 1, 0);
            try (var guard = BreakGuard.protect(world, corner)) {
                test.expect(FieldTools.activate(world, player.ref(), InteractionType.Primary)
                        && guard.denied() == 1 && cleared() == 8
                        && ROCK.equals(Blocks.type(world, corner.x, corner.y, corner.z).getId()),
                    "3 × 3 leaves a vetoed corner in place and mines the other eight cells");
            }
            fill("air");
            hold(pick.withMetadata("CircuitryArea", Codec.BOOLEAN, false));
            Equipment.updateMeters(bar.getInventory());
            test.expect(!FieldTools.area(hand()) && labelled(hand(), "circuitry.equipment.pickSpecimen"),
                "old explicit specimen settings stay intact and become visible");
            hold(RuneCutTests.rune(hand(), "Yield", 2));
        });
        test.later(step * 10, () -> press(InteractionType.Secondary));
        test.later(step * 11, () -> {
            var enchanted = hand();
            Equipment.updateMeters(bar.getInventory());
            test.expect(FieldTools.area(hand()) && Glyph.YIELD.level(hand()) == 2 && enchanted.equals(hand())
                    && labelled(hand(), "circuitry.equipment.pickArea"),
                "switching an enchanted pick retains the rune line, mode and notes across meter refreshes");
            hold(pick);
            fill(ROCK);
            test.place(face.x - 1, face.y, face.z, "Soil_Dirt", Direction.UP);
            test.place(face.x + 1, face.y, face.z, "Ore_Gold_Stone", Direction.UP);
            press(InteractionType.Primary);
            hold(new ItemStack(FieldTools.AXE));
        });
        test.later(step * 12, () -> {
            test.expect(cleared() == 0, "swapping tools during the pick swing leaves every cell intact");
            hold(pick);
            press(InteractionType.Primary);
        });
        test.later(step * 13, () -> {
            test.expect(cleared() == 9, "one pick swing mines a mixed stone, soil and gold ore face");
            fill("air");
            test.place(face.x, face.y, face.z, "Wood_Hardwood_Planks", Direction.UP);
            hold(new ItemStack(FieldTools.AXE));
            press(InteractionType.Primary);
        });
        test.later(step * 14, () -> {
            test.expect(cleared() == 9, "the equipped Starsteel Axe chops a board on contact");
            fill("air");
            done.run();
        });
    }
}
