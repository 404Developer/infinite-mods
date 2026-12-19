package com.hytaleinfinite.kinetic.mobile;

import com.hypixel.hytale.protocol.ChainingInteraction;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.ParallelInteraction;
import com.hypixel.hytale.protocol.ReplaceInteraction;
import com.hypixel.hytale.protocol.SerialInteraction;
import com.hypixel.hytale.protocol.SimpleInteraction;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hytaleinfinite.api.world.BlockBreaking;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import javax.annotation.Nullable;

/** A moving or stationary hand applies sixteen twentieths of a second of ordinary mining per stroke. */
public final class MiningStroke {
    private static final Map<Item, Float> SWINGS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final float SECONDS = 16 / 20f;
    private final Map<String, String> variables;
    private int budget = 64;

    private MiningStroke(@Nullable Item item) {
        variables = item == null || item.getInteractionVars() == null ? Map.of() : item.getInteractionVars();
    }

    /** Read timing only, never execute chains or repeat the actual break event. */
    public static float swings(BlockType block, @Nullable ItemStack held) {
        var item = BlockBreaking.effective(block, held) ? held.getItem() : null;
        return SWINGS.computeIfAbsent(item, MiningStroke::resolve);
    }

    private static float resolve(@Nullable Item item) {
        var timing = new MiningStroke(item);
        float seconds;
        if (item == null) seconds = timing.time(Interaction.getAssetMap().getAsset("Unarmed_Attack_Swing"));
        else {
            String id = item.getInteractions() == null ? null : item.getInteractions().get(InteractionType.Primary);
            seconds = id == null ? 0 : timing.root(RootInteraction.getAssetMap().getAsset(id));
        }
        if (!(seconds > 0) || !Float.isFinite(seconds) || timing.budget < 0) return 1;
        return SECONDS / Math.max(.05f, seconds);
    }

    private float root(@Nullable RootInteraction root) {
        if (root == null || root.getInteractionIds() == null || --budget < 0) return 0;
        float duration = 0;
        for (var id : root.getInteractionIds()) {
            if (budget < 0) break;
            duration += time(Interaction.getAssetMap().getAsset(id));
        }
        return duration;
    }

    private float tracks(@Nullable int[] roots, boolean concurrent) {
        float duration = 0;
        if (roots != null) for (int id : roots) {
            if (budget < 0) break;
            if (id < 0) continue;
            float elapsed = root(RootInteraction.getAssetMap().getAsset(id));
            duration = concurrent ? Math.max(duration, elapsed) : duration + elapsed;
        }
        return duration;
    }

    private float time(@Nullable Interaction action) {
        if (action == null || --budget < 0) return 0;
        var step = action.toPacket();
        float duration = Math.max(0, action.getRunTime());
        if (step instanceof ChainingInteraction chain && chain.chainingNext != null && chain.chainingNext.length > 0) {
            int first = chain.chainingNext[0];
            if (first >= 0) duration += time(Interaction.getAssetMap().getAsset(first));
        } else if (step instanceof ParallelInteraction parallel) {
            duration += tracks(parallel.next, true);
        } else if (step instanceof SerialInteraction serial) {
            duration += tracks(serial.serialInteractions, false);
        } else if (step instanceof ReplaceInteraction choice) {
            String id = choice.variable == null ? null : variables.get(choice.variable);
            if (id != null) duration += root(RootInteraction.getAssetMap().getAsset(id));
            else if (choice.defaultValue >= 0) duration += root(RootInteraction.getAssetMap().getAsset(choice.defaultValue));
        } else if (step instanceof SimpleInteraction simple && simple.next >= 0) {
            duration += time(Interaction.getAssetMap().getAsset(simple.next));
        }
        return duration;
    }
}
