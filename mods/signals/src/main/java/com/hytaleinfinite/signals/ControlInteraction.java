package com.hytaleinfinite.signals;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Both halves of a door and both leaves of a pair offer the same physical controls. */
public final class ControlInteraction extends BlockInteraction {
    public static final BuilderCodec<ControlInteraction> CODEC = BuilderCodec
        .builder(ControlInteraction.class, ControlInteraction::new, SimpleBlockInteraction.CODEC)
        .documentation("Latch a doorway, stock a utility dispenser or touch a target.").build();

    private static final String TEXT = "signals.control.";

    static boolean wrench(World world, CommandBuffer<EntityStore> buffer, Ref<EntityStore> entity, Vector3i block) {
        PlayerRef player = buffer.getComponent(entity, PlayerRef.getComponentType());
        if (player == null) {
            return false;
        }
        long pos = Blocks.origin(world, block.x, block.y, block.z);
        String result = adjust(world, pos, true);
        if (result == null) {
            return false;
        }
        player.sendMessage(Message.translation(TEXT + result));
        Controls.sound(world, pos, "Press");
        return true;
    }

    @Nullable
    public static String adjust(World world, long pos, boolean wrench) {
        var d = Controls.at(world, pos);
        if (d == null) {
            return null;
        }
        return switch (Controls.id(world, pos)) {
            case Controls.DOOR, Controls.GATE -> {
                if (!SignalGate.adjust(world, pos, d, wrench)) {
                    yield "waiting";
                }
                yield wrench ? "hold" + SignalGate.delay(d) : d.latched ? "latched" : "released";
            }
            case Controls.DISPENSER -> {
                if (!wrench) {
                    yield null;
                }
                Dispenser.adjust(d);
                Controls.save(world, pos);
                yield "program" + d.setting;
            }
            case Controls.PAD -> {
                if (!wrench) {
                    yield null;
                }
                ControlTarget.adjust(d);
                Controls.save(world, pos);
                yield "pulse" + d.setting;
            }
            default -> null;
        };
    }

    public static int hit(World world, long pos, @Nullable BlockHit hit) {
        if (hit == null || !Controls.PAD.equals(Controls.id(world, pos))) {
            return 0;
        }
        var pad = Controls.at(world, pos);
        if (pad == null) {
            return 0;
        }
        int score = ControlTarget.click(Controls.front(world, pos), hit);
        if (score > pad.pending) {
            pad.pending = score;
            Controls.save(world, pos);
        }
        return score;
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var actor = context.getEntity();
        if (actor == null) {
            return false;
        }
        var player = buffer.getComponent(actor, PlayerRef.getComponentType());
        var body = buffer.getComponent(actor, Player.getComponentType());
        long pos = Blocks.origin(world, block.x, block.y, block.z);
        if (player == null || body == null || Controls.at(world, pos) == null) {
            return false;
        }
        switch (Controls.id(world, pos)) {
            case Controls.PAD -> {
                int score = hit(world, pos, BlockHit.of(world, buffer, actor, block));
                player.sendMessage(score == 0 ? Message.translation(TEXT + "front")
                    : Message.translation(TEXT + "score").param("level", score));
            }
            case Controls.DOOR, Controls.GATE -> {
                String result = adjust(world, pos, false);
                if (result == null) {
                    return false;
                }
                player.sendMessage(Message.translation(TEXT + result));
            }
            case Controls.DISPENSER -> {
                var port = Dispenser.port(world, x(pos), y(pos), z(pos), null);
                var hand = context.getHeldItemContainer();
                short slot = context.getHeldItemSlot();
                ItemStack stack = hand == null || slot < 0 || slot >= hand.getCapacity() ? null : hand.getItemStack(slot);
                if (port == null || (ItemStack.isEmpty(held) ? !ItemStack.isEmpty(stack) : !held.equals(stack))) {
                    return false;
                }
                if (ItemStack.isEmpty(stack)) {
                    ItemStack item = port.extract(Integer.MAX_VALUE, any -> true, false);
                    if (ItemStack.isEmpty(item)) {
                        player.sendMessage(Message.translation(TEXT + "empty"));
                    } else {
                        var at = new Vector3d(x(pos) + .5, y(pos) + .85, z(pos) + .5);
                        ItemUtils.interactivelyPickupItem(actor, item, at, buffer);
                        Controls.sound(world, pos, "Release");
                    }
                } else {
                    boolean creative = body.getGameMode() == GameMode.Creative;
                    int n = creative ? port.insert(stack, false) : Containers.move(hand, slot, port, stack.getQuantity());
                    if (n > 0 && !creative) {
                        context.setHeldItem(hand.getItemStack(slot));
                    }
                    player.sendMessage(n > 0 ? Message.translation(TEXT + "loaded").param("count", n)
                        : Message.translation(TEXT + "refused"));
                    if (n > 0) {
                        Controls.sound(world, pos, "Load");
                    }
                }
            }
            default -> { return false; }
        }
        return true;
    }

    static void inspect(World world, int x, int y, int z, List<String> lines) {
        long pos = Blocks.origin(world, x, y, z);
        var d = Controls.at(world, pos);
        if (d == null) {
            return;
        }
        switch (Controls.id(world, pos)) {
            case Controls.DOOR, Controls.GATE -> {
                String position = d.leaf == 0 ? "Single" : d.leaf < 0 ? "Pair · Left" : "Pair · Right";
                lines.add(position + " · " + Math.round(d.travel * 100) + "% open");
                lines.add((d.latched ? "Latched open" : "Automatic") + " · Hold " + SignalGate.delay(d) + " s");
                if (d.waiting) {
                    lines.add("Waiting for the other leaf to load");
                } else if (d.obstructed) {
                    lines.add("Safety stop · Clear the doorway");
                } else if (d.powered) {
                    lines.add(d.leaf == 0 ? "Signal holds the door open" : "Signal holds both leaves open");
                } else if (!d.latched && d.travel == 1 && d.remaining > 0) {
                    lines.add("Closing in " + Math.round(d.remaining * 1000) + " ms");
                }
                lines.add("F toggles the latch · Wrench changes hold time");
            }
            case Controls.DISPENSER -> {
                lines.add(Dispenser.mode(d).label + " · " + Controls.front(world, pos).name().toLowerCase(Locale.ROOT));
                int supply = Containers.stacks(d.supply()).stream().mapToInt(ItemStack::getQuantity).sum();
                int returns = Containers.stacks(d.returns()).stream().mapToInt(ItemStack::getQuantity).sum();
                lines.add("Supply " + supply + " · Returns " + returns + " · " + (d.powered ? "Waiting for low" : "Armed"));
                if (d.blocked != null) {
                    lines.add(d.blocked);
                }
                lines.add("F loads · Empty hand collects · Wrench changes program");
                lines.add("One item per rising edge · Collect canisters below");
            }
            case Controls.PAD -> {
                lines.add("Score " + d.strength + " / 15 · Pulse " + Math.round(1000 * ControlTarget.duration(d)) + " ms");
                lines.add("Touch the face or toss an item · Wrench changes pulse length");
            }
        }
    }
}
