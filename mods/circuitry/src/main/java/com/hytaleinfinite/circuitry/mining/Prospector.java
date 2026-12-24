package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.LongFunction;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Survey nearby loaded sections from the player's own position. The selector travels with the tool. */
public final class Prospector extends SimpleInstantInteraction {
    public static final String ID = "Circuitry_Prospect";
    public static final String ITEM = "Circuitry_Prospector";
    private static final String FILTER = "CircuitryProspectMetal";
    private static final int RADIUS = 12;
    private static final int HEIGHT = 8;
    private static final int SOUNDING = 128;
    private static final Map<PlayerRef, Long> LAST_SCAN = new WeakHashMap<>();

    public static final BuilderCodec<Prospector> CODEC = BuilderCodec
        .builder(Prospector.class, Prospector::new, SimpleInstantInteraction.CODEC)
        .documentation("Locate the nearest deposit or change which metal the tool detects.").build();

    public record Finding(String metal, int x, int y, int z, boolean crafted) {}

    public static String selected(ItemStack stack) {
        String metal = stack.getFromMetadataOrNull(FILTER, Codec.STRING);
        return metal != null && Deposits.GENERATED.contains(metal) ? metal : "";
    }

    public static ItemStack cycle(ItemStack stack) {
        int index = Deposits.GENERATED.indexOf(selected(stack)) + 1;
        String next = index == Deposits.GENERATED.size() ? "" : Deposits.GENERATED.get(index);
        var title = Message.join(stack.getItem().getTranslationMessage(), Message.raw(" · "), label(next));
        var display = new ItemDisplayMetadata(title, stack.getItem().getDescriptionTranslationMessage());
        return stack.withMetadata(FILTER, Codec.STRING, next).withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }

    private static Message label(String metal) {
        return metal.isEmpty() ? Message.translation("circuitry.prospect.any")
            : new ItemStack(Deposits.product(metal)).getItem().getTranslationMessage();
    }

    /** At most eight sections. Resolve their references once and skip air before looking up a type. */
    @Nullable
    public static Finding nearest(World world, int x, int y, int z, String filter) {
        return survey(world, x, y, z, filter, y - HEIGHT, y + HEIGHT, false);
    }

    /** Fallback to a deeper, seam-only sounding. Missing sections are never requested. */
    @Nullable
    public static Finding below(World world, int x, int y, int z, String filter) {
        return survey(world, x, y, z, filter, Math.max(1, y - SOUNDING), y - HEIGHT - 1, true);
    }

    @Nullable
    private static Finding survey(World world, int x, int y, int z, String filter, int low, int high, boolean deep) {
        var scan = new Scan(x, y, z, filter, p -> Deposits.read(world, p), low, high, deep);
        int mask = ChunkUtil.SIZE_MASK;
        for (int sx = (x - RADIUS) & ~mask; sx <= x + RADIUS; sx += ChunkUtil.SIZE) {
            for (int sz = (z - RADIUS) & ~mask; sz <= z + RADIUS; sz += ChunkUtil.SIZE) {
                for (int sy = high & ~mask; sy + mask >= low; sy -= ChunkUtil.SIZE) {
                    if (deep && (long) (y - sy - mask) * (y - sy - mask) >= scan.distance && sy + mask < y) {
                        break;
                    }
                    var section = Blocks.section(world, sx, sy, sz);
                    if (section != null && (!deep || !section.isSolidAir())) {
                        scan.visit(section, sx, sy, sz);
                    }
                }
            }
        }
        return scan.best;
    }

    /** The search lasts for one use. Clip each section to the cylinder and skip anything farther than the best hit. */
    private static final class Scan {
        final int x, y, z;
        final String filter;
        final LongFunction<String> read;
        final int bottom, top;
        final boolean deep;
        int distance = Integer.MAX_VALUE;
        Finding best;

        Scan(int x, int y, int z, String filter, LongFunction<String> read, int bottom, int top, boolean deep) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.filter = filter;
            this.read = read;
            this.bottom = bottom;
            this.top = top;
            this.deep = deep;
        }

        void visit(BlockSection section, int sx, int sy, int sz) {
            int mask = ChunkUtil.SIZE_MASK;
            int low = Math.max(bottom, sy), high = Math.min(top, sy + mask);
            for (int bx = Math.max(x - RADIUS, sx); bx <= Math.min(x + RADIUS, sx + mask); bx++) {
                for (int bz = Math.max(z - RADIUS, sz); bz <= Math.min(z + RADIUS, sz + mask); bz++) {
                    int radial = (bx - x) * (bx - x) + (bz - z) * (bz - z);
                    if (radial > RADIUS * RADIUS || radial >= distance) {
                        continue;
                    }
                    for (int by = high; by >= low; by--) {
                        int d = radial + (by - y) * (by - y);
                        if (deep && d >= distance) {
                            break;
                        }
                        if (d < distance) {
                            consider(section.get(bx, by, bz), bx, by, bz, d);
                        }
                    }
                }
            }
        }

        private void consider(int id, int bx, int by, int bz, int d) {
            if (id == BlockType.EMPTY_ID) {
                return;
            }
            var block = BlockType.getAssetMap().getAsset(id);
            String ore = block == null ? null : Deposits.candidate(block.getId());
            if (ore == null || !filter.isEmpty() && !filter.equals(ore)
                    || deep && !block.getId().startsWith(Deposits.SEAM) && !block.getId().startsWith(Deposits.NODE)) {
                return;
            }
            if (Deposits.check(read, BlockPos.pack(bx, by, bz), block.getId()) == Deposits.Match.DEPOSIT) {
                best = new Finding(ore, bx, by, bz, block.getId().startsWith(Deposits.NODE));
                distance = d;
            }
        }
    }

    private static synchronized boolean ready(PlayerRef player) {
        long now = System.nanoTime();
        Long previous = LAST_SCAN.get(player);
        if (previous != null && now - previous < 1_000_000_000L) {
            return false;
        }
        LAST_SCAN.put(player, now);
        return true;
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                            @Nonnull CooldownHandler cooldown) {
        var entities = context.getCommandBuffer();
        var entity = context.getEntity();
        var held = context.getHeldItem();
        var hand = context.getHeldItemContainer();
        short slot = context.getHeldItemSlot();
        context.getState().state = InteractionState.Failed;
        if (entity == null || entities == null || ItemStack.isEmpty(held)
                || hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) {
            return;
        }
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || transform == null) {
            return;
        }
        var motion = entities.getComponent(entity, MovementStatesComponent.getComponentType());
        boolean crouching = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        var device = Equipment.of(held);
        if (device != null && device.resonator()) {
            if (Resonance.use(entities.getExternalData().getWorld(), player, crouching, context)) {
                context.getState().state = InteractionState.Finished;
            }
            return;
        }
        if (!ITEM.equals(held.getItemId())) return;
        if (crouching) {
            var next = cycle(held);
            if (!hand.replaceItemStackInSlot(slot, held, next).succeeded()) {
                return;
            }
            context.setHeldItem(next);
            player.sendMessage(Message.translation("circuitry.prospect.filter").param("metal", label(selected(next))));
        } else if (ready(player)) {
            var at = transform.getPosition();
            int x = (int) Math.floor(at.x), y = (int) Math.floor(at.y), z = (int) Math.floor(at.z);
            String filter = selected(held);
            World world = entities.getExternalData().getWorld();
            Finding found = nearest(world, x, y, z, filter);
            boolean deep = found == null;
            if (deep) {
                found = below(world, x, y, z, filter);
            }
            if (found == null) {
                Resonance.use(world, player, false, context);
            } else {
                String key = deep ? "circuitry.prospect.deep" : found.crafted() ? "circuitry.prospect.node" : "circuitry.prospect.seam";
                player.sendMessage(Message.translation(key).param("metal", label(found.metal()))
                    .param("x", found.x()).param("y", found.y()).param("z", found.z())
                    .param("dx", found.x() - x).param("dy", found.y() - y).param("dz", found.z() - z));
            }
        }
        context.getState().state = InteractionState.Finished;
    }
}
