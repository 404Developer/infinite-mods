package com.hytaleinfinite.kinetic.belt;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.Position;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.packets.world.CancelParticleSystems;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticPlacement;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/**
 * Puts belts up, from one shaft to another: straight, level or not, or at 45 degrees. The shafts
 * have to lie the same way, and everything between them has to be clear, but for shafts that lie
 * that way too: those turn with the belt.
 */
public final class BeltBuilder {
    /** The item that a belt's put up with. */
    public static final String ITEM = "Kinetic_Belt";
    /** Default maximum length. See {@link #longest()} for the current limit. */
    public static final int LONGEST = 20;

    public static int longest() { return com.hytaleinfinite.kinetic.KineticSettings.current().maxBeltLength(); }

    /** What a player's told, in kinetic.lang. */
    static final String FIRST = "kinetic.belt.first";
    static final String FORGOTTEN = "kinetic.belt.forgotten";
    public static final String NO_SHAFT = "kinetic.belt.noShaft";
    public static final String OTHER_WAY = "kinetic.belt.otherWay";
    public static final String NOT_IN_LINE = "kinetic.belt.notInLine";
    public static final String UPRIGHT = "kinetic.belt.upright";
    public static final String TOO_FAR = "kinetic.belt.tooFar";
    public static final String OPPOSITE = "kinetic.belt.opposite";
    public static final String IN_THE_WAY = "kinetic.belt.inTheWay";

    /** The particle system that shows the shaft a player has chosen. */
    static final String OUTLINE = "Kinetic_Outline_Shaft";
    /** How far from the shaft they've chosen a player can go before it's forgotten, in blocks. */
    private static final double FORGET = 40;
    private static final String VALID = "Kinetic_Belt_Route";
    private static final String BLOCKED = "Kinetic_Belt_Blocked";
    /** How often the outline round it's drawn, in ticks: a little less than the particles last. */
    private static final int EVERY = 36;
    private static final String BUILT_SOUND = "SFX_Default_Build";

    /** The shaft each player has chosen for a belt to start from. */
    private static final Map<PlayerRef, Choice> CHOICES = Collections.synchronizedMap(new WeakHashMap<>());

    private BeltBuilder() {}

    /** A shaft that a player's chosen, and when they were last shown it, on the world's count of ticks; -1 if they aren't. */
    private static final class Choice {
        private final World world;
        private final Vector3i shaft;
        private long shown = -1;
        private long checked = -1;
        private long traced = -1;
        private Vector3i target;
        private String effect;

        private Choice(World world, Vector3i shaft) {
            this.world = world;
            this.shaft = shaft;
        }
    }

    // --- from one shaft to another ----------------------------------------------------------------

    /**
     * What joining two shafts with a belt comes to.
     *
     * @param path where the belt would run; null if it can't
     * @param rotation how its blocks would be placed
     * @param refusal why it can't (a translation key), or null if it can
     */
    public record Plan(@Nullable BeltPath path, @Nullable RotationTuple rotation, @Nullable String refusal) {
        private static Plan refuse(String why) {
            return new Plan(null, null, why);
        }
    }

    /** What joining the shafts at these places with a belt comes to. */
    @Nonnull
    public static Plan plan(@Nonnull World world, @Nonnull Vector3i first, @Nonnull Vector3i second) {
        Direction shaft = shaft(world, first);
        Direction other = shaft(world, second);
        if (shaft == null || other == null) {
            return Plan.refuse(NO_SHAFT);
        }
        if (shaft != other) {
            return Plan.refuse(OTHER_WAY);
        }
        Vector3i far = new Vector3i(second).sub(first);
        Vector3i off = new Vector3i(far).absolute();
        int most = Math.max(off.x, Math.max(off.y, off.z));
        int ways = (off.x == 0 ? 0 : 1) + (off.y == 0 ? 0 : 1) + (off.z == 0 ? 0 : 1);
        boolean straight = ways == 1;
        boolean slanted = ways == 2 && off.x + off.y + off.z == 2 * most;
        if (far.get(shaft.axis()) != 0 || !straight && !slanted) {
            return Plan.refuse(NOT_IN_LINE);
        }
        if (slanted && shaft == Direction.UP) {
            return Plan.refuse(UPRIGHT);
        }
        int limit = longest();
        if (most >= limit || far.lengthSquared() >= (long) limit * limit) {
            return Plan.refuse(TOO_FAR);
        }
        KineticNetworks networks = KineticNetworks.of(world);
        if (turning(world, networks, first) * turning(world, networks, second) < 0) {
            return Plan.refuse(OPPOSITE);
        }

        // One that isn't level starts at the bottom.
        Vector3i from = far.y < 0 ? second : first;
        Vector3i step = new Vector3i(far).mul(far.y < 0 ? -1 : 1).div(most);
        BeltPath path = new BeltPath(from.x, from.y, from.z, step.x, step.y, step.z, most + 1, shaft);
        for (int i = 1; i < most; i++) {
            long pos = path.block(i);
            Vector3i at = new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            boolean clear = Blocks.isClear(Blocks.type(world, at.x, at.y, at.z)) && !KineticPlacement.isInWheel(world, at);
            if (!clear && shaft(world, at) != shaft) {
                return Plan.refuse(IN_THE_WAY);
            }
        }
        RotationTuple rotation = rotation(path);
        return rotation == null ? Plan.refuse(NOT_IN_LINE) : new Plan(path, rotation, null);
    }

    /** Puts up the belt that's planned. */
    public static void build(@Nonnull World world, @Nonnull Plan plan) {
        BeltPath path = plan.path();
        if (path == null) {
            return;
        }
        Belt.Kind[] kinds = new Belt.Kind[path.length()];
        for (int i = 0; i < kinds.length; i++) {
            kinds[i] = i == 0 ? Belt.Kind.START : i == kinds.length - 1 ? Belt.Kind.END
                : shaft(world, at(path, i)) != null ? Belt.Kind.PULLEY : Belt.Kind.MIDDLE;
        }
        for (int i = 0; i < kinds.length; i++) {
            put(world, path, plan.rotation(), kinds[i], i);
        }
    }

    /** Puts a block of a belt where it goes. */
    private static void put(World world, BeltPath path, RotationTuple rotation, Belt.Kind kind, int index) {
        Vector3i at = at(path, index);
        Blocks.place(world, at.x, at.y, at.z, id(path, kind), rotation);
        Belt block = Belts.at(world, at.x, at.y, at.z);
        if (block != null) {
            block.join(index, path.length());
            Belts.changed(world, at);
        }
    }

    /** Which block a part of a belt is. */
    private static String id(BeltPath path, Belt.Kind kind) {
        if (path.slopes()) {
            return "Kinetic_Belt_Slope_" + switch (kind) {
                case START -> "Low";
                case MIDDLE -> "Middle";
                case PULLEY -> "Pulley";
                case END -> "High";
            };
        }
        return "Kinetic_Belt_" + switch (kind) {
            case START -> path.carries() ? "Start" : "Start_Bare";
            case MIDDLE -> "Middle";
            case PULLEY -> "Pulley";
            case END -> path.carries() ? "End" : "End_Bare";
        };
    }

    /** How a belt's blocks are placed: their model's X along its shafts, and its Z along the belt. */
    @Nullable
    private static RotationTuple rotation(BeltPath path) {
        for (RotationTuple rotation : RotationTuple.VALUES) {
            Vector3i along = Blocks.rotate(rotation, 0, path.slopes() ? 1 : 0, 1);
            Vector3i up = Blocks.rotate(rotation, 0, 1, 0);
            Vector3i across = Blocks.rotate(rotation, 1, 0, 0);
            if (along.equals(path.dx(), path.dy(), path.dz()) && Direction.of(across.absolute()) == path.shaft()
                && (!path.carries() || up.equals(0, 1, 0))) {
                return rotation;
            }
        }
        return null;
    }

    private static Vector3i at(BeltPath path, int index) {
        long pos = path.block(index);
        return new Vector3i(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
    }

    /** Which way the shaft here lies; null if there isn't one. */
    @Nullable
    private static Direction shaft(World world, Vector3i at) {
        BlockType type = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        KineticBlock block = type == null || !type.getId().equals(Belts.SHAFT) ? null : KineticBlock.of(type);
        Direction front = block == null ? null : block.front(Blocks.rotation(world, at.x, at.y, at.z));
        return front == null ? null : front.sign() < 0 ? front.opposite() : front;
    }

    /** How fast the shaft here turns about the world's positive axis along its own. */
    private static float turning(World world, KineticNetworks networks, Vector3i at) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, at.x, at.y, at.z));
        Direction front = block == null ? null : block.front(Blocks.rotation(world, at.x, at.y, at.z));
        return front == null ? 0 : networks.speed(at.x, at.y, at.z) * front.sign();
    }

    // --- by hand --------------------------------------------------------------------------------

    /** What came of a player's using the item on a block. */
    public enum Click {
        /** They've chosen a shaft for the belt to start from. */
        CHOSEN,
        /** They've undone that. */
        FORGOTTEN,
        /** There's a belt. */
        BUILT,
        /** There isn't: they've been told why. */
        REFUSED
    }

    /**
     * A player uses the item on a block.
     *
     * @param told what they're told: takes a translation key
     */
    @Nonnull
    public static Click click(@Nonnull World world, @Nonnull PlayerRef player, boolean crouching, @Nonnull Vector3i block, @Nonnull Consumer<String> told) {
        Choice choice = CHOICES.get(player);
        Vector3i first = choice == null || choice.world != world ? null : choice.shaft;
        if (crouching || block.equals(first)) {
            forget(player);
            if (first != null) {
                told.accept(FORGOTTEN);
            }
            return Click.FORGOTTEN;
        }
        if (first == null) {
            if (shaft(world, block) == null) {
                told.accept(NO_SHAFT);
                return Click.REFUSED;
            }
            CHOICES.put(player, new Choice(world, new Vector3i(block)));
            told.accept(FIRST);
            return Click.CHOSEN;
        }
        Plan plan = plan(world, first, block);
        if (plan.refusal() != null) {
            told.accept(plan.refusal());
            return Click.REFUSED;
        }
        build(world, plan);
        forget(player);
        int sound = SoundEvent.getAssetMap().getIndexOrDefault(BUILT_SOUND, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, block.x + 0.5, block.y + 0.5, block.z + 0.5, world.getEntityStore().getStore());
        }
        return Click.BUILT;
    }

    /** Forgets the shaft a player's chosen. */
    static void forget(@Nonnull PlayerRef player) {
        Choice choice = CHOICES.remove(player);
        if (choice != null) {
            hide(player, choice);
        }
    }

    /** Shows each player the shaft they've chosen, while they have a belt in hand; and forgets one that's gone, or far off. */
    public static void tick(@Nonnull World world) {
        if (CHOICES.isEmpty()) {
            return;
        }
        long tick = world.getTick();
        for (PlayerRef player : world.getPlayerRefs()) {
            Choice choice = CHOICES.get(player);
            if (choice == null) {
                continue;
            }
            Ref<EntityStore> entity = player.getReference();
            Store<EntityStore> store = entity == null || !entity.isValid() ? null : entity.getStore();
            TransformComponent transform = store == null ? null : store.getComponent(entity, TransformComponent.getComponentType());
            Vector3d middle = new Vector3d(choice.shaft.x + 0.5, choice.shaft.y + 0.5, choice.shaft.z + 0.5);
            if (choice.world != world || transform == null || transform.getPosition().distance(middle) > Math.max(FORGET, longest() + WorkshopAim.REACH) || shaft(world, choice.shaft) == null) {
                forget(player);
                continue;
            }
            ItemStack held = InventoryComponent.getItemInHand(store, entity);
            if (ItemStack.isEmpty(held) || !held.getItemId().equals(ITEM)) {
                hide(player, choice);
            } else {
                if (choice.shown < 0 || tick - choice.shown >= EVERY) {
                    choice.shown = tick;
                    ParticleUtil.spawnParticleEffect(OUTLINE, middle, List.of(entity), store);
                }
                if (choice.checked < 0 || tick - choice.checked >= 3) {
                    choice.checked = tick;
                    preview(player, entity, choice, tick);
                }
            }
        }
    }

    private static void preview(PlayerRef player, Ref<EntityStore> entity, Choice choice, long tick) {
        var first = choice.shaft;
        var next = WorkshopAim.find(choice.world, entity, WorkshopAim.REACH);
        if (next == null || next.equals(first)) {
            clearPath(player, choice);
            return;
        }
        String effect = plan(choice.world, first, next).refusal() == null ? VALID : BLOCKED;
        if (!next.equals(choice.target) || !effect.equals(choice.effect)) {
            clearPath(player, choice);
            choice.target = new Vector3i(next);
            choice.effect = effect;
        } else if (tick - choice.traced < EVERY) return;
        choice.traced = tick;
        var d = new Vector3i(next).sub(first);
        int steps = Math.min(64, Math.max(Math.abs(d.x), Math.max(Math.abs(d.y), Math.abs(d.z))));
        var audience = List.of(entity);
        for (int i = 1; i <= steps; i++) {
            var point = new Vector3d(first.x + .5, first.y + .5, first.z + .5)
                .add(d.x * (double) i / steps, d.y * (double) i / steps, d.z * (double) i / steps);
            ParticleUtil.spawnParticleEffect(effect, point, audience, entity.getStore());
        }
    }

    private static void clearPath(PlayerRef player, Choice choice) {
        var a = choice.shaft;
        var b = choice.target;
        if (b == null) return;
        player.getPacketHandler().writeNoCache(new CancelParticleSystems(
            new Position(Math.min(a.x, b.x), Math.min(a.y, b.y), Math.min(a.z, b.z)),
            new Position(Math.max(a.x, b.x) + 1, Math.max(a.y, b.y) + 1, Math.max(a.z, b.z) + 1),
            new String[]{choice.effect}, true));
        choice.target = null;
        choice.effect = null;
    }

    private static void hide(PlayerRef player, Choice choice) {
        clearPath(player, choice);
        choice.checked = -1;
        if (choice.shown < 0) {
            return;
        }
        choice.shown = -1;
        Vector3i at = choice.shaft;
        player.getPacketHandler().writeNoCache(new CancelParticleSystems(
            new Position(at.x, at.y, at.z), new Position(at.x + 1, at.y + 1, at.z + 1), new String[] {OUTLINE}, true));
    }

    // --- shafts along a belt ----------------------------------------------------------------------

    /** Puts a shaft into a belt between its ends, or takes one out. Returns whether it could. */
    public static boolean setShaft(@Nonnull World world, int x, int y, int z, boolean shaft) {
        Belt block = Belts.at(world, x, y, z);
        BeltPath path = block == null || block.gone ? null : block.path(world, x, y, z);
        if (path == null || block.kind() != (shaft ? Belt.Kind.MIDDLE : Belt.Kind.PULLEY)) {
            return false;
        }
        block.gone = true; // Changed for another, not broken: the rest of the belt stays.
        put(world, path, Blocks.rotation(world, x, y, z), shaft ? Belt.Kind.PULLEY : Belt.Kind.MIDDLE, block.index());
        return true;
    }

    /** A player uses a wrench on a belt: gives them the shaft that it runs round there, if it's one between its ends. */
    public static boolean wrench(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> player, @Nonnull Vector3i block) {
        if (!setShaft(world, block.x, block.y, block.z, false)) {
            return false;
        }
        Player body = commandBuffer.getComponent(player, Player.getComponentType());
        if (body == null || body.getGameMode() != GameMode.Creative) {
            ItemUtils.interactivelyPickupItem(player, new ItemStack(Belts.SHAFT, 1), new Vector3d(block.x + 0.5, block.y + 1, block.z + 0.5), commandBuffer);
        }
        return true;
    }

    /** Puts a shaft that a player places on a belt in it, unless they crouch. */
    public static final class ShaftPlacing extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        public ShaftPlacing() {
            super(PlaceBlockEvent.class);
        }

        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event) {
            ItemStack item = event.getItemInHand();
            Vector3i target = event.getTargetBlock();
            if (event.isCancelled() || com.hytaleinfinite.api.kinetic.KineticPlacement.planned(event)
                || !event.getChunkGrid().isMainChunkGrid() || target == null || ItemStack.isEmpty(item) || !Belts.SHAFT.equals(item.getBlockKey())) {
                return;
            }
            MovementStatesComponent movement = chunk.getComponent(index, MovementStatesComponent.getComponentType());
            if (movement != null && movement.getMovementStates() != null && movement.getMovementStates().crouching) {
                return;
            }
            Ref<EntityStore> entity = chunk.getReferenceTo(index);
            World world = store.getExternalData().getWorld();
            Vector3i clicked = KineticPlacement.clicked(world, commandBuffer, entity, target);
            if (clicked == null || !setShaft(world, clicked.x, clicked.y, clicked.z, true)) {
                return;
            }
            event.setCancelled(true);
            Blocks.resend(world, target.x, target.y, target.z); // Their game may already show it there.
            Player player = chunk.getComponent(index, Player.getComponentType());
            InventoryComponent.Hotbar hotbar = chunk.getComponent(index, InventoryComponent.Hotbar.getComponentType());
            if (hotbar != null && hotbar.getActiveSlot() >= 0 && (player == null || player.getGameMode() != GameMode.Creative)) {
                hotbar.getInventory().removeItemStackFromSlot(hotbar.getActiveSlot(), 1);
            }
        }
    }
}
