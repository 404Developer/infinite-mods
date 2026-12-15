package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.ChargingInteraction;
import com.hypixel.hytale.protocol.InteractionChainData;
import com.hypixel.hytale.protocol.InteractionItemChangeBehavior;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.common.CommonAssetRegistry;
import com.hypixel.hytale.server.core.asset.type.itemanimation.config.ItemPlayerAnimations;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.ToolHoldInteraction;
import com.hytaleinfinite.circuitry.equipment.ToolHoldInteraction.Phase;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.annotation.Nullable;
import org.bson.BsonDocument;

/** Follow the interactions the server actually loaded for each of the eight charge variants. */
final class HeldToolAssetTests {
    private HeldToolAssetTests() {}

    static void check(SelfTest test, ItemStack stack) {
        var kind = Equipment.of(stack);
        boolean drill = kind == Equipment.DRILL;
        String id = stack.getItemId();
        var root = binding(stack, InteractionType.Primary);
        var primary = approvedAction(root, drill ? .25f : .6f);
        var toggle = approvedAction(binding(stack, InteractionType.Secondary), 0);
        test.expect(toggle != null && toggle.toPacket() instanceof SimpleInteraction end && end.next < 0 && end.failed < 0
                && toggle.getRunTime() == .2f && toggle.getEffects() != null
                && toggle.getEffects().isClearAnimationOnFinish() && "Toggle".equals(toggle.getEffects().getItemAnimationId())
                && silent(toggle) && clip(test, stack, "Toggle", false),
            id + " changes mode once per new right click with its short, non-looping gesture");

        if (!(primary instanceof ToolHoldInteraction) || !(primary.toPacket() instanceof ChargingInteraction hold)) {
            test.fail(id + " must enter a single server-approved hold on a fresh left click");
            return;
        }
        var chain = new InteractionChain(InteractionType.Primary, InteractionContext.withoutEntity(),
            new InteractionChainData(), root, null, true);
        test.expect(handoff(chain), id + " keeps the paid press through the gate, drives only the hold and stops on release");
        test.expect(hold.allowIndefiniteHold && !hold.displayProgress && hold.cancelOnOtherClick
                && hold.onItemChangeBehavior == InteractionItemChangeBehavior.Ignore
                && (hold.forks == null || hold.forks.isEmpty()) && hold.failed < 0,
            id + " sustains the same action across lamp changes without a progress bar or extra branches");
        Integer exit = hold.chargedNext == null ? null : hold.chargedNext.get(0f);
        var release = exit == null || exit < 0 ? null : Interaction.getAssetMap().getAsset(exit);
        test.expect(release != null && hold.chargedNext.size() == 1 && !(release instanceof EquipmentInteraction)
                && release.toPacket() instanceof SimpleInteraction stop && stop.next < 0 && stop.failed < 0
                && release.getRunTime() == 0 && quiet(release),
            id + " has one immediate release with no final stroke, sound or animation");
        String motion = drill ? "Bore" : "Cut";
        var effects = hold.effects;
        test.expect(effects != null && motion.equals(effects.itemAnimationId) && effects.clearAnimationOnFinish
                && !effects.waitForAnimationToFinish && effects.startDelay == 0 && clip(test, stack, motion, true),
            id + " moves continuously in first person, third person and while walking, stopping on release");
        String motor = drill ? "Drill" : "Forestry";
        String name = "SFX_Circuitry_" + motor;
        var event = SoundEvent.getAssetMap().getAsset(name);
        test.expect(effects != null && effects.clearSoundEventOnFinish && primary.getEffects().getLocalSoundEventId() == null
                && name.equals(primary.getEffects().getWorldSoundEventId()) && event != null
                && effects.worldSoundEventIndex == SoundEvent.getAssetMap().getIndexOrDefault(name, -1)
                && loop(event, "Sounds/Infinite/Circuitry/" + motor + ".ogg"),
            id + " runs one interruptible world sound loop for the whole press, with no local echo");
    }

    @Nullable
    static RootInteraction binding(ItemStack stack, InteractionType type) {
        String key = stack.getItem().getInteractions().get(type);
        return key == null ? null : RootInteraction.getAssetMap().getAsset(key);
    }

    @Nullable
    private static Interaction approvedAction(@Nullable RootInteraction root, float cooldown) {
        if (root == null || root.getInteractionIds().length != 1 || !root.toPacket().requireNewClick
                || cooldown > 0 && (root.getClickQueuingTimeout() != 0
                    || root.getCooldown() == null || root.getCooldown().cooldown != cooldown)) {
            return null;
        }
        var action = Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
        return action instanceof EquipmentInteraction && quiet(action) && action.toPacket() instanceof SimpleInteraction gate
            && gate.waitForDataFrom == WaitForDataFrom.Server && gate.failed < 0 && gate.next >= 0
            ? Interaction.getAssetMap().getAsset(gate.next) : null;
    }

    /** Advance a private chain through the loaded operations without starting work or sending packets. */
    static boolean handoff(InteractionChain chain) {
        var root = chain.getRootInteraction();
        int gate = -1;
        int hold = -1;
        for (int pc = 0; pc < root.getOperationMax(); pc++) {
            var action = root.getOperation(pc).getInnerOperation();
            if (action instanceof EquipmentInteraction) {
                if (gate >= 0) {
                    return false;
                }
                gate = pc;
            } else if (action instanceof ToolHoldInteraction) {
                if (hold >= 0) {
                    return false;
                }
                hold = pc;
            }
        }
        if (gate < 0 || hold <= gate) {
            return false;
        }
        chain.setOperationCounter(gate);
        int paid = chain.getOperationIndex();
        var press = chain.getOrCreateInteractionEntry(paid);
        press.getServerState().state = InteractionState.Finished;
        if (ToolHoldInteraction.phase(chain, paid) != Phase.STARTING) {
            return false;
        }
        chain.nextOperationIndex();
        chain.setOperationCounter(hold);
        if (ToolHoldInteraction.phase(chain, paid) != Phase.STARTING) {
            return false;
        }
        var motor = chain.getOrCreateInteractionEntry(chain.getOperationIndex());
        if (ToolHoldInteraction.phase(chain, paid) != Phase.HELD) {
            return false;
        }
        // A client can let go before the server has finished the charge or removed its entry.
        var released = new InteractionSyncData(motor.getServerState());
        released.state = InteractionState.Finished;
        motor.setClientState(released);
        return ToolHoldInteraction.phase(chain, paid) == Phase.RELEASED;
    }

    private static boolean silent(Interaction action) {
        var effects = action.getEffects();
        return effects == null || effects.getLocalSoundEventId() == null && effects.getWorldSoundEventId() == null;
    }

    private static boolean quiet(Interaction action) {
        return silent(action) && (action.getEffects() == null || action.getEffects().getItemAnimationId() == null);
    }

    private static boolean loop(SoundEvent event, String path) {
        var layers = event.getLayers();
        if (layers == null || layers.length != 1) {
            return false;
        }
        var voice = layers[0];
        return voice.isLooping() && voice.getStartDelay() == 0 && voice.getFiles().length == 1
            && path.equals(voice.getFiles()[0]) && CommonAssetRegistry.getByName(path) != null;
    }

    private static boolean clip(SelfTest test, ItemStack stack, String motion, boolean loop) {
        String table = stack.getItem().getPlayerAnimationsId();
        var poses = ItemPlayerAnimations.getAssetMap().getAsset(table);
        var pose = poses == null ? null : poses.getAnimations().get(motion);
        String path = "Characters/Animations/Infinite/Circuitry/Equipment_" + motion;
        if (!Equipment.of(stack).id().equals(table) || pose == null || pose.looping != loop
                || !(path + "_FPS.blockyanim").equals(pose.firstPerson)
                || !(path + ".blockyanim").equals(pose.thirdPerson) || !pose.thirdPerson.equals(pose.thirdPersonMoving)) {
            return false;
        }
        // All four bands share the same files. Inspect the actual keys once, off the world tick's I/O path.
        if (loop && table.equals(stack.getItemId())) {
            boolean drill = Equipment.of(stack) == Equipment.DRILL;
            for (String file : List.of(pose.firstPerson, pose.thirdPerson)) {
                var asset = CommonAssetRegistry.getByName(file);
                if (asset == null) {
                    return false;
                }
                var data = asset.getBlob();
                test.when(data::isDone, 45, () -> test.expect(data.isDone() && !data.isCompletedExceptionally()
                        && continuous(data.resultNow(), drill),
                    file + " advances one motor step on every frame, including the loop seam"));
            }
        }
        return true;
    }

    static boolean continuous(byte[] bytes, boolean drill) {
        var clip = BsonDocument.parse(new String(bytes, StandardCharsets.UTF_8));
        int duration = drill ? 15 : 36;
        if (clip.getInt32("duration").getValue() != duration || clip.getBoolean("holdLastKeyframe").getValue()) {
            return false;
        }
        var tracks = clip.getDocument("nodeAnimations");
        for (String name : drill ? List.of("Spindle") : List.of("CamLeft", "CamRight")) {
            var keys = tracks.getDocument(name).getArray("orientation");
            if (keys.size() != duration) {
                return false;
            }
            // The final sample is one angular step short of the first frame of the next turn.
            double step = Math.cos(Math.PI * (drill ? 2 : 4) / duration);
            for (int i = 0; i < duration; i++) {
                var a = keys.get(i).asDocument();
                var b = keys.get((i + 1) % duration).asDocument();
                if (a.getInt32("time").getValue() != i || !"linear".equals(a.getString("interpolationType").getValue())
                        || Math.abs(rotationDot(a, b) - step) > .001) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double rotationDot(BsonDocument a, BsonDocument b) {
        double dot = 0;
        for (String axis : List.of("x", "y", "z", "w")) {
            dot += a.getDocument("delta").getNumber(axis).doubleValue() * b.getDocument("delta").getNumber(axis).doubleValue();
        }
        return Math.abs(dot);
    }
}
