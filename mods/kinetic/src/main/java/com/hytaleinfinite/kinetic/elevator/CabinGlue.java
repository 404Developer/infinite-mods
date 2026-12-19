package com.hytaleinfinite.kinetic.elevator;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.WagonBody;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** The original tool also joins ordinary builds. Only an explicit rail click can pick up a wagon body. */
public final class CabinGlue extends BlockInteraction {
    public static final String ID = "Kinetic_JoinCabin";
    public static final String ITEM = "Kinetic_Cabin_Glue";
    public static final BuilderCodec<CabinGlue> CODEC = BuilderCodec
        .builder(CabinGlue.class, CabinGlue::new, SimpleBlockInteraction.CODEC)
        .documentation("Select two corners to join a build. Crouch to release it.").build();
    private static final int WRONG = -1, MOVING = -2, UNSAFE = -3, FLOATING = -4, EMPTY = -5;
    private static BlockTracker devices;

    public static void setup() {
        Inspector.register(CabinGlue::inspect);
        Blocks.onReplaced(GlueSelection::replaced);
        WorldTicks.register(GlueSelection::tick);
        WorldTicks.register(GlueOutline::tick);
    }

    static void track(BlockTracker loadedStops) {
        devices = loadedStops;
    }

    static boolean holding(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && stack.getQuantity() == 1 && ITEM.equals(stack.getItemId());
    }

    /** Include parked cabins saved as a control panel mask, even if no ordinary face bonds exist. */
    static List<Bonds.Face> nearby(World world, Vector3d eye) {
        int radius = Bonds.VIEW_RANGE;
        var faces = Bonds.nearby(world, eye.x, eye.y, eye.z, radius);
        if (devices == null) return faces;
        List<Bonds.Face> combined = null;
        for (long controls : devices.positions(world)) {
            if (eye.distanceSquared(BlockPos.x(controls) + .5, BlockPos.y(controls) + .5, BlockPos.z(controls) + .5)
                > (radius + 4) * (radius + 4)) continue;
            var stop = ElevatorStop.at(world, controls);
            if (stop == null || stop.glue == 0 || stop.carrier != ElevatorStop.NONE
                || !Elevators.CONTROLS.equals(Elevators.id(world, controls))) continue;
            if (combined == null) combined = new ArrayList<>(faces);
            int mask = stop.glue;
            for (int bits = mask; bits != 0; bits &= bits - 1) {
                int bit = Integer.numberOfTrailingZeros(bits);
                if (!filled(world, cabinBlock(controls, bit))) mask &= ~(1 << bit);
            }
            for (int bits = mask; bits != 0; bits &= bits - 1) {
                int bit = Integer.numberOfTrailingZeros(bits);
                long pos = cabinBlock(controls, bit);
                if (bit < 9 && filled(world, BlockPos.offset(pos, Direction.DOWN))) {
                    face(combined, eye, BlockPos.offset(pos, Direction.DOWN), Direction.UP);
                }
                if (bit % 3 < 2 && (mask & (1 << (bit + 1))) != 0) face(combined, eye, pos, Direction.EAST);
                if (bit % 9 < 6 && (mask & (1 << (bit + 3))) != 0) face(combined, eye, pos, Direction.SOUTH);
                if (bit < 18 && (mask & (1 << (bit + 9))) != 0) face(combined, eye, pos, Direction.UP);
            }
        }
        return combined == null ? faces : combined;
    }

    private static long cabinBlock(long controls, int bit) {
        return BlockPos.offset(ElevatorDeck.panel(controls, bit % 9), 0, bit / 9 + 1, 0);
    }

    private static boolean filled(World world, long pos) {
        var type = Elevators.type(world, pos);
        return type != null && type != BlockType.EMPTY && !type.isUnknown();
    }

    private static void face(List<Bonds.Face> faces, Vector3d eye, long pos, Direction d) {
        if (eye.distanceSquared(BlockPos.x(pos) + .5 + d.dx * .5, BlockPos.y(pos) + .5 + d.dy * .5,
            BlockPos.z(pos) + .5 + d.dz * .5) <= Bonds.VIEW_RANGE * Bonds.VIEW_RANGE) {
            faces.add(new Bonds.Face(pos, BlockPos.offset(pos, d)));
        }
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var group = Bonds.group(world, BlockPos.pack(x, y, z));
        if (group.length < 2) return;
        int x0 = x, x1 = x, y0 = y, y1 = y, z0 = z, z1 = z;
        for (long pos : group) {
            x0 = Math.min(x0, BlockPos.x(pos));
            x1 = Math.max(x1, BlockPos.x(pos));
            y0 = Math.min(y0, BlockPos.y(pos));
            y1 = Math.max(y1, BlockPos.y(pos));
            z0 = Math.min(z0, BlockPos.z(pos));
            z1 = Math.max(z1, BlockPos.z(pos));
        }
        lines.add("Assembly Glue · " + group.length + " blocks · " + (x1 - x0 + 1)
            + " × " + (y1 - y0 + 1) + " × " + (z1 - z0 + 1));
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        var ref = context.getEntity();
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        if (ref == null || !ref.isValid() || hand == null || slot < 0 || slot >= hand.getCapacity()
            || !holding(held)
            || !held.equals(hand.getItemStack(slot))) return false;
        long pos = BlockPos.pack(block.x, block.y, block.z);
        if (BlockPos.x(pos) != block.x || BlockPos.y(pos) != block.y || BlockPos.z(pos) != block.z) return false;
        var movement = buffer.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean remove = movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching;
        return use(world, ref, pos, remove, buffer) >= 0;
    }

    /** Server-side click after the hand check. First corner, cancellation and unchanged operations return zero. */
    public static int use(World world, Ref<EntityStore> ref, long pos, boolean crouch) {
        if (!world.isInThread()) return Bonds.INVALID;
        return use(world, ref, pos, crouch, world.getEntityStore().getStore());
    }

    public static boolean selected(World world, Ref<EntityStore> ref, long pos) {
        if (!present(world, ref)) return false;
        var viewer = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
        if (viewer == null || !ref.equals(viewer.getReference())) return false;
        var selection = GlueSelection.get(world, viewer);
        return selection != null && selection.first == pos && selection.valid(world);
    }

    private static boolean present(World world, Ref<EntityStore> ref) {
        return world.isInThread() && ref != null && ref.isValid() && ref.getStore() == world.getEntityStore().getStore();
    }

    private static int use(World world, Ref<EntityStore> ref, long pos, boolean crouch, ComponentAccessor<EntityStore> entities) {
        if (!present(world, ref)) return Bonds.INVALID;
        var player = entities.getComponent(ref, PlayerRef.getComponentType());
        var transform = entities.getComponent(ref, TransformComponent.getComponentType());
        if (player == null || !ref.equals(player.getReference()) || transform == null
            || entities.getComponent(ref, DeathComponent.getComponentType()) != null) return Bonds.INVALID;
        return new Click(world, ref, entities, player, transform.getPosition()).apply(pos, crouch);
    }

    private static Message message(String key) {
        return Message.translation("kinetic.glue." + key);
    }

    private record Click(World world, Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities,
                         PlayerRef player, Vector3d at) {
        private int reply(String key, int result) {
            Message text = message(key);
            player.sendMessage(result > 0 ? text.param("count", result) : text);
            return result;
        }

        int apply(long pos, boolean crouch) {
            if (!GlueSelection.near(at, pos)) return reply("range", Bonds.INVALID);
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            if (y < 0 || Blocks.sectionRef(world, x, y, z) == null) return reply("unloaded", Bonds.UNLOADED);
            var pending = GlueSelection.get(world, player);
            var track = Rail.at(world, x, y, z);
            boolean controls = Elevators.CONTROLS.equals(Elevators.id(world, pos));
            if (crouch) {
                GlueSelection.clear(world, player);
                if (track != null) return wagon(pos, true);
                if (controls && glued(world, pos) != 0) return cabin(pos, true);
                if (controls && !parked(world, pos, ElevatorStop.at(world, pos))) return reply("park", MOVING);
                int result = Bonds.release(world, pos);
                if (result < 0) return refused(result);
                if (result > 0) Elevators.sound(world, pos, "SFX_Kinetic_Toolbox_Open");
                return reply(result > 0 ? "unbound" : "loose", result);
            }
            if (pending == null) {
                if (track != null) return wagon(pos, false);
                if (controls) return cabin(pos, false);
                if (!Bonds.selectable(world, pos)) return reply("invalid", Bonds.INVALID);
                GlueSelection.begin(world, player, ref, entities, pos);
                player.sendMessage(message("first").param("pos", BlockPos.toString(pos)));
                return 0;
            }
            if (!pending.loaded(world)) return reply("unloaded", Bonds.UNLOADED);
            if (!pending.valid(world)) {
                GlueSelection.clear(world, player);
                return reply("changed", Bonds.INVALID);
            }
            if (pending.first == pos) {
                GlueSelection.clear(world, player);
                return reply("cancelled", 0);
            }
            // The material above a parked car is the corner. Never put a bond on its rail.
            long end = pos;
            if (track != null) {
                if (!track.occupied()) return reply("railNone", Bonds.INVALID);
                if (!track.parked() || track.phase() != 0) return reply("railPark", Bonds.INVALID);
                if (track.body() != null) return reply("railMounted", Bonds.INVALID);
                end = BlockPos.offset(pos, 0, 1, 0);
                if (!GlueSelection.near(at, end)) return reply("range", Bonds.INVALID);
                if (!Bonds.selectable(world, end)) return reply("railLoad", Bonds.INVALID);
            }
            int result = Bonds.join(world, pending.first, end);
            if (result < 0) return refused(result);
            GlueSelection.clear(world, player);
            long[] group = Bonds.group(world, end);
            if (track != null) {
                int mounted = wagon(pos, false);
                if (mounted > 0 || result == 0) return mounted;
                // A failed pickup leaves the newly bonded body intact in the world.
            }
            if (result > 0) {
                Elevators.sound(world, end, "SFX_Kinetic_Grip");
                player.sendMessage(message("bonded").param("count", group.length));
            } else {
                reply("already", 0);
            }
            GlueSelection.flash(ref, entities, group);
            return result;
        }

        private int refused(int result) {
            return reply(switch (result) {
                case Bonds.UNLOADED -> "unloaded";
                case Bonds.DISCONNECTED -> "disconnected";
                case Bonds.TOO_LARGE -> "limit";
                default -> "invalid";
            }, result);
        }

        private int wagon(long pos, boolean release) {
            int result = WagonBody.attach(world, pos, release);
            if (result > 0) {
                Elevators.sound(world, pos, release ? "SFX_Kinetic_Toolbox_Open" : "SFX_Kinetic_Grip");
                if (release) GlueSelection.flash(ref, entities, Bonds.group(world, BlockPos.offset(pos, 0, 1, 0)));
                return reply(release ? "railReturned" : "railAttached", result);
            }
            return reply(switch (result) {
                case -1 -> "railPark";
                case -2 -> "railLoad";
                case -3 -> "railSize";
                case -4 -> "railBlocked";
                case -5 -> "railMounted";
                case -6 -> "railEmpty";
                default -> "railNone";
            }, result == 0 ? Bonds.INVALID : result);
        }

        private int cabin(long pos, boolean remove) {
            int result = CabinGlue.apply(world, pos, remove);
            if (result < 0) {
                return reply(switch (result) {
                    case MOVING -> "park";
                    case UNSAFE -> "clear";
                    case FLOATING -> "support";
                    case EMPTY -> "empty";
                    default -> "controls";
                }, result);
            }
            Elevators.sound(world, pos, remove ? "SFX_Kinetic_Toolbox_Open" : "SFX_Kinetic_Grip");
            int mask = glued(world, pos);
            long[] blocks = new long[Integer.bitCount(mask)];
            for (int i = 0; mask != 0; mask &= mask - 1) {
                int bit = Integer.numberOfTrailingZeros(mask);
                blocks[i++] = cabinBlock(pos, bit);
            }
            GlueSelection.flash(ref, entities, blocks);
            return reply(remove ? "released" : "joined", result);
        }
    }

    public static int glued(World world, long controls) {
        var stop = ElevatorStop.at(world, controls);
        return stop == null ? 0 : stop.glue;
    }

    private static boolean parked(World world, long controls, @Nullable ElevatorStop panel) {
        if (panel == null || panel.carrier != ElevatorStop.NONE
            || Elevators.state(world, controls).startsWith("Sliding")) return false;
        var drive = Elevators.at(world, panel.link);
        return drive == null || drive.locked == 0;
    }

    /** Return joined count, zero for release or a negative refusal. Failed edits preserve the previous bonds. */
    public static int apply(World world, long controls, boolean remove) {
        if (!world.isInThread() || !Elevators.CONTROLS.equals(Elevators.id(world, controls))) return WRONG;
        ElevatorStop panel = ElevatorStop.at(world, controls);
        if (!parked(world, controls, panel)) return MOVING;
        int mask = 0;
        if (!remove) {
            ElevatorDeck deck = ElevatorDeck.find(world, panel.link, controls);
            if (deck == null) return UNSAFE;
            for (int bit = 0; bit < 27; bit++) {
                int cell = bit % 9;
                if ((deck.mask() & (1 << cell)) == 0) continue;
                long pos = BlockPos.offset(ElevatorDeck.panel(controls, cell), 0, bit / 9 + 1, 0);
                var block = Elevators.type(world, pos);
                if (block == BlockType.EMPTY) continue;
                if (block == null || cell == 4 && bit < 18 || ElevatorDeck.ANCHOR.equals(block.getId()) != (bit == 22)
                    || !ElevatorCabin.movable(world, pos)
                        && !ElevatorCabin.storage(world, pos) && !ElevatorCabin.decoration(world, pos)
                        && !(BlockMotion.fitting(Blocks.withoutState(block).getId()) != null
                            && BlockMotion.carryable(world, pos))) return UNSAFE;
                mask |= 1 << bit;
            }
            if (mask == 0) return EMPTY;
            if (ElevatorCabin.connected(mask, mask) != mask) return FLOATING;
        }
        panel.glue = mask;
        Elevators.dirty(world, controls);
        return Integer.bitCount(mask);
    }
}
