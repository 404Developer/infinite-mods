package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.motion.LinearMotion.*;

/** Store only overrides. Old chassis and untouched ones continue to follow the server's reach limit. */
public final class Chassis extends BlockInteraction {
    private static final String USE = "Kinetic_Chassis";
    private static final String KEY = "kinetic.chassis.";
    public static final BuilderCodec<Chassis> CODEC = BuilderCodec
        .builder(Chassis.class, Chassis::new, SimpleBlockInteraction.CODEC)
        .documentation("Choose the working faces or copy settings to a bank of chassis.").build();

    public enum Faces {
        FRONT, BOTH, BACK;
        public boolean front() { return this != BACK; }
        public boolean back() { return this != FRONT; }
        String label() { return switch (this) { case FRONT -> "Front"; case BOTH -> "Both"; case BACK -> "Back"; }; }
    }

    public record Setting(int reach, Faces faces, boolean radial) {
        public int limit() {
            int cap = radial ? KineticSettings.current().bearingRadius() : KineticSettings.current().chassisReach();
            return reach == 0 ? cap : Math.min(reach, cap);
        }
    }

    private static final Setting LINE = new Setting(0, Faces.FRONT, false);
    private static final Setting DISC = new Setting(0, Faces.FRONT, true);

    static void setup(KineticPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register(USE, Chassis.class, CODEC);
        BlockMotion.registerRebuildable(RADIAL);
    }

    public static Setting get(World world, long pos, boolean radial) {
        var saved = MotionSettings.of(world);
        Setting s = saved == null ? null : saved.overrides.get(pos);
        return s == null || s.radial != radial ? (radial ? DISC : LINE) : s;
    }

    private static boolean moving(World world, long pos) {
        return Bearings.swinging(world, pos) || GantryDisplays.hidden(world, pos) || GantryDisplays.mounted(world, pos);
    }

    private static void set(MotionSettings saved, long pos, Setting value) {
        if (value.reach == 0 && value.faces == Faces.FRONT) saved.overrides.remove(pos);
        else saved.overrides.put(pos, value);
    }

    public static boolean configure(World world, long pos, Setting setting) {
        if (!world.isInThread() || setting == null || setting.reach < 0 || setting.reach > 64
            || setting.faces == null || setting.radial && setting.faces != Faces.FRONT
            || !(setting.radial ? RADIAL : CHASSIS).equals(id(world, pos)) || moving(world, pos)) return false;
        var saved = MotionSettings.of(world);
        if (saved == null) return false;
        set(saved, pos, setting);
        return true;
    }

    static Message adjust(World world, long pos, boolean radial, boolean decrease) {
        var saved = MotionSettings.of(world);
        if (saved == null || moving(world, pos)) return Message.translation(KEY + "moving");
        Setting old = get(world, pos, radial);
        int max = (radial ? DISC : LINE).limit();
        int reach = 1 + Math.floorMod(old.limit() - 1 + (decrease ? -1 : 1), max);
        set(saved, pos, new Setting(reach == max ? 0 : reach, old.faces, radial));
        return Message.translation(KEY + "reach").param("reach", reach);
    }

    public static Message use(World world, long pos, boolean group) {
        var saved = MotionSettings.of(world);
        String name = id(world, pos);
        boolean radial = RADIAL.equals(name);
        if (saved == null || !radial && !CHASSIS.equals(name) || moving(world, pos)) return Message.translation(KEY + "moving");
        Setting old = get(world, pos, radial);
        if (group) {
            var members = new LongOpenHashSet();
            var queue = new LongArrayFIFOQueue();
            queue.enqueue(pos);
            Direction front = facing(world, pos);
            while (!queue.isEmpty()) {
                long p = queue.dequeueLong();
                if (!members.add(p)) continue;
                if (moving(world, p) || members.size() > KineticSettings.current().movingBlocks()) {
                    return Message.translation(KEY + "moving");
                }
                for (Direction d : Direction.ALL) {
                    if (!radial && d.axis() == front.axis()) continue;
                    long next = BlockPos.offset(p, d);
                    if (!members.contains(next) && name.equals(id(world, next)) && facing(world, next) == front) queue.enqueue(next);
                }
            }
            for (long p : members) set(saved, p, old);
            return Message.translation(KEY + "group").param("count", members.size()).param("reach", old.limit());
        }
        if (radial) {
            set(saved, pos, DISC);
            return Message.translation(KEY + "reach").param("reach", DISC.limit());
        }
        Faces faces = switch (old.faces) { case FRONT -> Faces.BOTH; case BOTH -> Faces.BACK; case BACK -> Faces.FRONT; };
        set(saved, pos, new Setting(old.reach, faces, false));
        return Message.translation(KEY + "faces").param("faces", faces.label()).param("reach", old.limit());
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        var entity = context.getEntity();
        if (entity == null) return false;
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || transform == null || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144) {
            return false;
        }
        var movement = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        player.sendMessage(use(world, BlockPos.pack(at.x, at.y, at.z), movement != null && movement.getMovementStates().crouching));
        return true;
    }
}
