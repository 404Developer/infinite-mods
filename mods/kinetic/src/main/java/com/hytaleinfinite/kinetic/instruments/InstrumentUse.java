package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.instruments.Instruments.*;

/** Use always adjusts a placed instrument. Only copying a frequency writes to a held item. */
public final class InstrumentUse extends BlockInteraction {
    public static final BuilderCodec<InstrumentUse> CODEC = BuilderCodec
        .builder(InstrumentUse.class, InstrumentUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Adjust a dial, select a sample or tune a row of displays.").build();

    static boolean crouching(CommandBuffer<EntityStore> entities, Ref<EntityStore> player) {
        var motion = entities.getComponent(player, MovementStatesComponent.getComponentType());
        return motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
    }

    private static boolean withinReach(CommandBuffer<EntityStore> entities, Ref<EntityStore> player, Vector3i at) {
        var transform = entities.getComponent(player, TransformComponent.getComponentType());
        return transform != null && transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) <= 144;
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        var player = entity == null ? null : entities.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || !withinReach(entities, entity, at)) {
            return false;
        }
        if (!ItemStack.isEmpty(held) && RemoteControl.ITEM.equals(held.getItemId())
            && WIRELESS.equals(block(world, at.x, at.y, at.z))) {
            var link = Instrument.at(world, at.x, at.y, at.z);
            if (link == null || !RemoteControl.tune(context, player, link.channel)) {
                return false;
            }
        } else {
            String result = adjust(world, at.x, at.y, at.z, crouching(entities, entity), held, false);
            if (result == null) {
                return false;
            }
            player.sendMessage(Message.raw(result));
        }
        click(world, at.x, at.y, at.z);
        return true;
    }

    static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> entity, Vector3i at) {
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        if (player == null || !withinReach(entities, entity, at)) {
            return false;
        }
        String result = adjust(world, at.x, at.y, at.z, crouching(entities, entity), null, true);
        if (result == null) {
            return false;
        }
        click(world, at.x, at.y, at.z);
        player.sendMessage(Message.raw(result));
        return true;
    }

    @Nullable
    public static String adjust(World world, int x, int y, int z, boolean crouch, @Nullable ItemStack held, boolean wrench) {
        Instrument s = Instrument.at(world, x, y, z);
        if (s == null) {
            return null;
        }
        String id = block(world, x, y, z);
        switch (id) {
            case WIRELESS -> {
                if (crouch || wrench) {
                    s.channel = Instrument.tune(s.channel, wrench);
                } else {
                    s.receiving = !s.receiving;
                }
                s.output = 0;
            }
            case OBSERVER -> {
                if (crouch || wrench) {
                    s.mode = s.mode.next(true);
                } else {
                    s.filter = ItemStack.isEmpty(held) ? "" : held.getItemId();
                    s.mode = Instrument.Mode.AUTO;
                }
                s.holdUntil = 0;
                s.output = 0;
            }
            case LINK -> {
                if (wrench) {
                    s.count = 0;
                } else if (crouch) {
                    s.channel = Instrument.tune(s.channel, false);
                } else {
                    s.mode = s.mode.next(false);
                }
            }
            case BOARD, TUBE -> {
                int channel = Instrument.tune(s.channel, crouch || wrench);
                Direction front = front(world, x, y, z);
                Direction right = Direction.of(front.dz, 0, -front.dx);
                for (Direction way : new Direction[]{right, right.opposite()}) {
                    for (int i = 1; i < 20; i++) {
                        int nx = x + i * way.dx, nz = z + i * way.dz;
                        var next = Instrument.at(world, nx, y, nz);
                        if (next == null || next.channel != s.channel || !id.equals(block(world, nx, y, nz))
                            || front != front(world, nx, y, nz)) {
                            break;
                        }
                        next.channel = channel;
                        BlockEntities.markChanged(world, nx, y, nz);
                    }
                }
                s.channel = channel;
            }
            case LAMP -> {
                if (wrench) {
                    var colours = Instrument.Colour.values();
                    s.colour = colours[(s.colour.ordinal() + 1) % colours.length];
                } else if (crouch) {
                    s.channel = Instrument.tune(s.channel, false);
                } else {
                    s.limit = (s.limit + 1) % Instrument.LIMITS.length;
                }
                s.high = false;
                s.latched = false;
            }
            case CLOCK -> s.alarm = Math.floorMod(s.alarm + (crouch || wrench ? -1 : 1), 24);
            default -> { return null; }
        }
        BlockEntities.markChanged(world, x, y, z);
        return setting(id, s);
    }

    static void click(World world, int x, int y, int z) {
        int index = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_Shift", -1);
        if (index >= 0) {
            SoundUtil.playSoundEvent3d(index, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
    }
}
