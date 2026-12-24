package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.side.WrenchInteraction;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticText;
import java.util.HashMap;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Workshop hand tools. Settings persist on the item, while confirmations belong to one live player and world. */
public final class Gadgets {
    public static final String TERRAIN = "Kinetic_Terrain_Tool";
    public static final String GUIDE = "Kinetic_Building_Guide";
    public static final String PICKUP = "Kinetic_Pickup_Tool";
    public static final String DOOR = "Kinetic_Workshop_Door";
    private static final HytaleLogger LOGGER = HytaleLogger.forEnclosingClass();
    private static ResourceType<EntityStore, Sessions> sessions;

    private Gadgets() {}

    /** Registered block families. Reach, ownership, contents and safety are checked on each click. */
    public static boolean wrenchable(String id) { return id != null && WrenchParts.matches(id); }

    public static void setup(JavaPlugin plugin) {
        sessions = plugin.getEntityStoreRegistry().registerResource(Sessions.class, Sessions::new);
        var registry = plugin.getCodecRegistry(Interaction.CODEC);
        registry.register("KineticPlaceDrive", DrivePlacement.class, DrivePlacement.CODEC);
        registry.register("KineticGadgetAdjust", Adjust.class, Adjust.CODEC);
        registry.register("KineticGadgetUse", Use.class, Use.CODEC);
        registry.register("KineticCanvas", Canvas.class, Canvas.CODEC);
        registry.register("KineticWorkshopDoorUse", DoorUse.class, DoorUse.CODEC);
        BlockScreen.register(WrenchPage.ID, WrenchPage::open);
        WrenchInteraction.registerMenu((world, buffer, actor, at) ->
            BlockScreen.open(WrenchPage.ID, actor, buffer.getStore(), world, at));
        WrenchInteraction.register(Gadgets::wrench);
        WrenchInteraction.registerTurn((world, buffer, actor, at) -> {
            var player = buffer.getComponent(actor, PlayerRef.getComponentType());
            var hand = player == null ? null : GadgetHand.read(world, player);
            return hand != null && actor.equals(hand.ref()) && WrenchInteraction.ID.equals(hand.tool().getItemId())
                && enqueue(hand, at, true);
        });
        Inspector.register((world, x, y, z, lines) -> {
            var block = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (block == null || !wrenchable(block.getId())) return;
            if (DOOR.equals(block.getId())) {
                lines.add("Wrench · Right-click for mode · Crouch and left-click to pick up a closed panel");
                return;
            }
            if ("Kinetic_Music_Box".equals(block.getId())) {
                lines.add("Wrench · Left-click to turn · Remove the cylinder before crouch pickup");
                return;
            }
            var part = WrenchInteraction.part(block.getId());
            lines.add(part != null && part.turn(block, Blocks.rotation(world, x, y, z)) == null
                ? "Wrench · Crouch and left-click to pick up"
                : "Wrench · Left-click to turn · Crouch and left-click to pick up");
        });
        WorkshopDoor.setup(plugin);
        MachineControls.register(DOOR, WorkshopDoor::toggle);
    }

    public static void start() {
        MusicBoxStock.start();
    }

    public static void systems(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new DriveFittings());
        WorkshopDoor.start(plugin);
        WorldTicks.register(Gadgets::tick);
    }

    public static final class Sessions implements Resource<EntityStore> {
        private final Map<Ref<EntityStore>, Session> players = new HashMap<>();

        @Override
        public Sessions clone() { return new Sessions(); }
    }

    private static final class Session {
        long next;
        long expires;
        long refresh;
        Request pending;
        Preview preview;
        LandscapeStroke landscape;
    }

    private record Request(GadgetHand hand, GadgetHand.Aim aim, boolean primary, ToolPlan.Block anchor) {}
    private record Preview(GadgetHand hand, ToolPlan plan) {}

    public static final class Use extends BlockInteraction {
        public static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Preview, commit or operate a workshop tool.").build();

        @Override
        protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            return input(world, entities, context, block, false);
        }
    }

    public static final class Canvas extends BlockInteraction {
        public static final BuilderCodec<Canvas> CODEC = BuilderCodec.builder(Canvas.class, Canvas::new, SimpleBlockInteraction.CODEC)
            .documentation("Match a wool or plank sample, or shear a stopped sail.").build();

        @Override
        protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            return decorate(world, entities, context, held, block);
        }
    }

    public static boolean decorate(World world, CommandBuffer<EntityStore> entities, InteractionContext context,
                                   @Nullable ItemStack held, Vector3i block) {
        if (ItemStack.isEmpty(held) || !PowerPaint.sample(held.getItemId())) return false;
        var ref = context.getEntity();
        var player = ref == null ? null : entities.getComponent(ref, PlayerRef.getComponentType());
        var hand = player == null ? null : GadgetHand.read(world, player);
        return hand != null && hand.ref().equals(ref) && hand.tool().equals(held) && enqueue(hand, block, false);
    }

    public static final class Adjust extends BlockInteraction {
        public static final BuilderCodec<Adjust> CODEC = BuilderCodec.builder(Adjust.class, Adjust::new, SimpleBlockInteraction.CODEC)
            .documentation("Change a workshop tool's mode or material.").build();

        @Override
        protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            return input(world, entities, context, block, true);
        }
    }

    public static final class DoorUse extends BlockInteraction {
        public static final BuilderCodec<DoorUse> CODEC = BuilderCodec.builder(DoorUse.class, DoorUse::new, SimpleBlockInteraction.CODEC)
            .documentation("Use the handle on a sliding workshop door.").build();

        @Override
        protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            var ref = context.getEntity();
            var player = ref == null ? null : entities.getComponent(ref, PlayerRef.getComponentType());
            return player != null && ref.equals(player.getReference()) && useDoor(world, player, block);
        }
    }

    /** Both halves of a two-high leaf are handles, even with the leaves retracted. */
    public static boolean useDoor(World world, PlayerRef player, Vector3i block) {
        if (!world.isInThread() || !player.isValid()) return false;
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore() != world.getEntityStore().getStore()
                || ref.getStore().getComponent(ref, PlayerRef.getComponentType()) != player
                || !visibleDoor(world, ref, block)) return false;
        if (!WorkshopDoor.toggle(world, block.x, block.y, block.z)) {
            player.sendMessage(Message.raw("This door is controlled by a signal."));
        }
        return true;
    }

    private static boolean visibleDoor(World world, Ref<EntityStore> ref, Vector3i block) {
        if (WorkshopDoor.at(world, block.x, block.y, block.z) == null) return false;
        if (GadgetHand.visible(world, ref, block)) return true;
        long root = Blocks.origin(world, block.x, block.y, block.z);
        return BlockPos.y(root) + 1 == block.y
            && GadgetHand.visible(world, ref, new Vector3i(block.x, block.y - 1, block.z));
    }

    private static boolean input(World world, CommandBuffer<EntityStore> entities, InteractionContext context,
                                 Vector3i block, boolean primary) {
        var ref = context.getEntity();
        var player = ref == null ? null : entities.getComponent(ref, PlayerRef.getComponentType());
        var hand = player == null ? null : GadgetHand.read(world, player);
        return hand != null && hand.ref().equals(ref) && GadgetSettings.known(hand.tool().getItemId())
            && hand.slot() == context.getHeldItemSlot() && hand.bar() == context.getHeldItemContainer()
            && hand.tool().equals(context.getHeldItem()) && enqueue(hand, block, primary);
    }

    private static boolean wrench(World world, CommandBuffer<EntityStore> entities, Ref<EntityStore> ref, Vector3i at) {
        var block = Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z));
        if (block == null || !WrenchParts.secondary(block.getId()) && WorkshopDoor.at(world, at.x, at.y, at.z) == null) return false;
        var player = entities.getComponent(ref, PlayerRef.getComponentType());
        var hand = player == null ? null : GadgetHand.read(world, player);
        return hand != null && hand.ref().equals(ref) && WrenchInteraction.ID.equals(hand.tool().getItemId())
            && enqueue(hand, at, false);
    }

    /** Server entry point shared with the live player tests. */
    public static boolean use(World world, PlayerRef player, Vector3i at, boolean primary) {
        var hand = GadgetHand.read(world, player);
        return hand != null && enqueue(hand, at, primary);
    }

    static boolean landscape(GadgetHand hand) {
        var world = hand.world();
        var session = hand.ref().getStore().getResource(sessions).players.computeIfAbsent(hand.ref(), key -> new Session());
        if (session.pending != null || session.landscape != null || world.getTick() < session.next) return false;
        session.landscape = LandscapeStroke.aim(hand);
        if (session.landscape == null) return false;
        session.next = world.getTick() + Math.max(1, world.getTps() / 4);
        return true;
    }

    private static boolean enqueue(GadgetHand hand, Vector3i at, boolean primary) {
        return enqueue(hand, at, primary, null);
    }

    static boolean enqueue(GadgetHand hand, Vector3i at, boolean primary, @Nullable Direction chosen) {
        String id = hand.tool().getItemId();
        boolean wrench = WrenchInteraction.ID.equals(id);
        if (wrench && primary && BeltTools.request(hand.world(), hand.player(), at, false)) return true;
        boolean decorate = !primary && PowerPaint.sample(id);
        if (!wrench && !decorate && !GadgetSettings.known(id) && (primary || !DriveFittings.fitting(id))) return false;
        World world = hand.world();
        var session = hand.ref().getStore().getResource(sessions).players.computeIfAbsent(hand.ref(), key -> new Session());
        if (session.pending != null || world.getTick() < session.next) return false;
        if (wrench && !primary && visibleDoor(world, hand.ref(), at)) {
            var mode = WorkshopDoor.cycle(world, at.x, at.y, at.z);
            if (mode == null) return false;
            session.preview = null;
            session.next = world.getTick() + Math.max(1, world.getTps() / 4);
            hand.tell("Workshop door · " + mode);
            sound(world, Blocks.origin(world, at.x, at.y, at.z), "Shift");
            return true;
        }
        var aim = hand.aim(at);
        if (aim == null) return false;
        if (chosen != null) {
            if (!wrench || !primary || hand.crouch()) return false;
            aim = new GadgetHand.Aim(aim.pos(), aim.face(), aim.forward(), chosen);
        }
        var anchor = ToolPlan.block(world, aim.pos());
        if (anchor == null || anchor.empty() || wrench && !wrenchable(anchor.id())) return false;
        if (decorate && !PowerPaint.accepts(anchor.id(), id)) return false;
        session.pending = new Request(hand, aim, primary, anchor);
        session.next = world.getTick() + Math.max(1, world.getTps() / 4);
        return true;
    }

    // Inventory changes and cancellable block events run outside ECS command processing.
    private static void tick(World world) {
        var store = world.getEntityStore().getStore();
        var players = store.getResource(sessions).players;
        if (players.isEmpty()) return;
        long now = world.getTick();
        var iterator = players.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var session = entry.getValue();
            if (!entry.getKey().isValid()) {
                iterator.remove();
                continue;
            }
            try {
                if (session.preview != null && (now >= session.expires || !session.preview.hand.valid())) {
                    session.preview = null;
                }
                if (session.landscape != null && !session.landscape.step()) session.landscape = null;
                var request = session.pending;
                if (request != null) {
                    session.pending = null;
                    run(session, request);
                }
                if (session.preview != null && now >= session.refresh) {
                    session.preview.plan.draw(entry.getKey());
                    session.refresh = now + Math.max(1, world.getTps());
                }
                if (session.pending == null && session.preview == null && session.landscape == null && now >= session.next) iterator.remove();
            } catch (RuntimeException | LinkageError error) {
                iterator.remove();
                LOGGER.atSevere().withCause(error).log("Workshop tool action failed");
            }
        }
    }

    private static void run(Session session, Request request) {
        var hand = request.hand;
        var world = hand.world();
        var aim = request.aim;
        var at = aim.block();
        var previous = session.preview;
        session.preview = null;
        if (!hand.valid() || !GadgetHand.visible(world, hand.ref(), at)) return;
        var current = ToolPlan.block(world, aim.pos());
        if (current == null) return;
        if (!request.anchor.equals(current) && !DriveFittings.sameDrive(request.anchor, current)) {
            // A tank may redraw its level between the click and this tick. Require the same
            // base and facing, then build and authorize the edit from the new state and stores.
            if (!WrenchInteraction.ID.equals(hand.tool().getItemId()) || WrenchParts.secondary(current.id())
                    || !request.anchor.id().equals(current.id()) || !request.anchor.rotation().equals(current.rotation())) return;
        }
        if (PowerPaint.sample(hand.tool().getItemId())) {
            PowerPaint.apply(hand, aim.pos(), current);
            return;
        }
        if (aim.chosen() == null && DriveFittings.handle(hand, aim, current, request.primary)) return;
        var settings = GadgetSettings.read(hand.tool());
        boolean wrench = WrenchInteraction.ID.equals(settings.id());
        if (!wrench && (request.primary || hand.crouch())) {
            settings.adjust(hand, at, request.primary);
            return;
        }
        if (PICKUP.equals(settings.id())) {
            Pickup.collect(hand, aim.pos(), settings);
            return;
        }
        var plan = ToolPlan.prepare(hand, aim, settings);
        if (plan == null) return;
        var preview = new Preview(hand, plan);
        if (wrench || preview.equals(previous)) {
            ToolEdits.commit(hand, aim, settings, plan);
            return;
        }
        session.preview = preview;
        session.expires = world.getTick() + 8L * world.getTps();
        session.refresh = 0;
        var labels = new KineticText(hand.player());
        hand.tell(plan.description(hand, settings, labels) + " · " + labels.ui("tools.confirm"));
        sound(world, aim.pos(), "Shift");
    }

    static void sound(World world, long pos, String name) {
        int sound = SoundEvent.getAssetMap().getIndexOrDefault("SFX_Kinetic_" + name, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, BlockPos.x(pos) + .5, BlockPos.y(pos) + .5,
                BlockPos.z(pos) + .5, .8f, 1f, world.getEntityStore().getStore());
        }
    }
}
