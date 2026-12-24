package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockBreaks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.machine.TreeSurvey;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** All targeting and spending are authoritative. Slot changes cannot refresh a weapon's cooldown. */
public final class FieldTools extends SimpleInstantInteraction {
    public static final String PICK = "Circuitry_Starsteel_Pickaxe";
    static final String AREA = "CircuitryArea";
    public static final String AXE = "Circuitry_Starsteel_Axe";
    public static final String WEED = "Circuitry_Weed_Killer";
    public static final BuilderCodec<FieldTools> CODEC = BuilderCodec
        .builder(FieldTools.class, FieldTools::new, SimpleInstantInteraction.CODEC)
        .documentation("Use an active workshop instrument on the server's eye ray.").build();
    private static ResourceType<EntityStore, Sessions> sessions;

    static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryFieldTool", FieldTools.class, CODEC);
        sessions = plugin.getEntityStoreRegistry().registerResource(Sessions.class, Sessions::new);
        WorldTicks.register(world -> world.getEntityStore().getStore().getResource(sessions).tick(world));
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                      @Nonnull CooldownHandler cooldown) {
        var commands = context.getCommandBuffer();
        var ref = context.getEntity();
        var held = context.getHeldItem();
        context.getState().state = InteractionState.Failed;
        int grid = context.getTargetChunkGridNetworkId();
        if (commands == null || ref == null || ItemStack.isEmpty(held)
                || grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
        var player = commands.getComponent(ref, PlayerRef.getComponentType());
        var bar = commands.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (player == null || bar == null || bar.getActiveSlot() < 0 || bar.getInventory() != context.getHeldItemContainer()
                || bar.getActiveSlot() != context.getHeldItemSlot()) return;
        var world = commands.getExternalData().getWorld();
        short slot = bar.getActiveSlot();
        if (type == InteractionType.Primary && Equipment.of(held) == Equipment.RAILGUN) {
            var user = commands.getComponent(ref, Player.getComponentType());
            if (user == null || !ref.equals(ChargeStations.live(world, player)) || !held.equals(bar.getInventory().getItemStack(slot))) return;
            var motion = commands.getComponent(ref, MovementStatesComponent.getComponentType());
            boolean safe = !Equipment.alternate(held) && motion != null && motion.getMovementStates() != null
                && motion.getMovementStates().crouching;
            long cost = PulseRailgun.operatingCost(held, safe || Equipment.alternate(held));
            if (user.getGameMode() != GameMode.Creative && Equipment.energy(held) < cost) {
                player.sendMessage(Message.translation("circuitry.prospect.charge").param("cost", cost));
                return;
            }
            var press = ToolHold.rail(world, player, ref, user.getGameMode(), bar, held, context, safe);
            if (press == null) return;
            ToolHoldInteraction.attach(context, press);
            context.getState().state = InteractionState.Finished;
            return;
        }
        // Block edits and native damage must run after the current ECS iteration.
        world.execute(() -> {
            if (ref.equals(ChargeStations.live(world, player)) && bar.getActiveSlot() == slot
                && ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == bar
                && held.equals(bar.getInventory().getItemStack(slot))) activate(world, player, type);
        });
        context.getState().state = InteractionState.Finished;
    }

    public static int reachBonus(@Nullable ItemStack held) {
        if (ItemStack.isEmpty(held) || held.getMaxDurability() > 0 && held.isBroken()) return 0;
        return PICK.equals(held.getItemId()) || AXE.equals(held.getItemId()) ? 2 : 0;
    }

    /** The mace extends strikes and entity interactions only, including when discharged. */
    public static int entityBonus(@Nullable ItemStack held) {
        return Equipment.of(held) == Equipment.MACE && !(held.getMaxDurability() > 0 && held.isBroken())
            ? 3 : reachBonus(held);
    }

    public static boolean activate(World world, PlayerRef player, InteractionType type) {
        return activate(world, player, type, false, false);
    }

    static boolean rail(World world, PlayerRef player, boolean entitiesOnly) {
        return activate(world, player, InteractionType.Primary, true, entitiesOnly);
    }

    private static boolean activate(World world, PlayerRef player, InteractionType type, boolean liveHold, boolean entitiesOnly) {
        var ref = world.isInThread() ? ChargeStations.live(world, player) : null;
        if (ref == null || type != InteractionType.Primary && type != InteractionType.Secondary) return false;
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0) return false;
        short slot = bar.getActiveSlot();
        var hand = bar.getInventory();
        var held = hand.getItemStack(slot);
        if (ItemStack.isEmpty(held)) return false;
        var kind = Equipment.of(held);
        boolean pick = PICK.equals(held.getItemId()), axe = AXE.equals(held.getItemId()), weed = WEED.equals(held.getItemId());
        if (!pick && !axe && !weed && kind != Equipment.MACE && kind != Equipment.RAILGUN) return false;
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        boolean crouching = motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching;
        var state = store.getResource(sessions).players.computeIfAbsent(player.getUuid(), id -> new Use(player));
        long tick = world.getTick();
        int tps = Math.max(1, world.getTps());
        if (tick * 20 < state.ready) return liveHold;
        boolean secondary = type == InteractionType.Secondary;
        boolean rail = kind == Equipment.RAILGUN;
        boolean cutting = rail && Equipment.alternate(held);
        boolean beam = cutting || rail && !secondary && (liveHold ? entitiesOnly : crouching);
        if (secondary && (pick || rail && crouching)) {
            var next = pick ? Equipment.pickMeter(held.withMetadata(AREA, Codec.BOOLEAN, !area(held))) : Equipment.toggle(held);
            if (!Equipment.replace(hand, slot, held, next)) return false;
            player.sendMessage(pick ? Message.translation("circuitry.equipment." + (area(next) ? "area" : "specimen"))
                : Equipment.readout(next));
            state.ready = tick * 20 + 5L * tps;
            return true;
        }
        if (weed != secondary && !(rail && secondary && !beam)) return false;
        var look = TargetUtil.getLook(ref, store);
        var eye = look.getPosition();
        var direction = look.getDirection();
        if (!EquipmentWork.validRay(eye, direction)) return false;
        var profile = Augmentations.profile(player);
        int bonus = entityBonus(held);
        double reach = EquipmentWork.reach(profile) + reachBonus(held);
        double melee = 4 + bonus + (bonus > 0 && profile != null && profile.active(Implant.LUNGE) ? 1.2 : 0);
        var ray = rail ? FieldRay.rail(world, ref, eye, direction, beam)
            : FieldRay.aim(world, ref, eye, direction, Math.max(reach, melee));
        var at = ray.block();
        var target = ray.target();
        boolean creative = Creatures.isCreative(store, ref);
        var user = store.getComponent(ref, Player.getComponentType());
        if (user == null) return false;
        var mode = user.getGameMode();
        if (weed) {
            if (at == null || state.wave != null || !creative && !hand.removeItemStackFromSlot(slot, held, 1).succeeded()) return false;
            state.wave = new FieldHarvest.Wave(at, held);
            state.ready = tick * 20 + 10L * tps;
            return true;
        }
        if (pick || axe) {
            state.ready = tick * 20 + (axe ? 8L : 5L) * tps;
            if (target != null) return eye.distanceSquared(ray.end()) <= melee * melee && FieldRay.hurt(world, ref, target, axe ? 12 : 7);
            if (at == null || eye.distanceSquared(ray.end()) > reach * reach) return false;
            if (!state.logs.isEmpty()) return false;
            var block = Blocks.type(world, at.x, at.y, at.z);
            if (block == null) return false;
            long pos = BlockPos.pack(at.x, at.y, at.z);
            BooleanSupplier authorized = () -> ref.equals(ChargeStations.live(world, player))
                && store.getComponent(ref, Player.getComponentType()) == user && user.getGameMode() == mode
                && store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == bar
                && bar.getActiveSlot() == slot && hand == bar.getInventory() && held.equals(hand.getItemStack(slot));
            if (axe || !area(held)) {
                var fixture = DrillFixture.inspect(world, pos, player.getUuid());
                if (fixture != null) {
                    var material = fixture.material();
                    boolean eligible = axe ? FieldHarvest.axeMaterial(material)
                        : EquipmentWork.head(material, "Tool_Pickaxe_Mithril") != null
                            || EquipmentWork.head(material, "Tool_Shovel_Cobalt") != null;
                    return eligible && fixture.recover(world, player, ref, bar, slot, mode, held, held);
                }
            }
            if (pick) return FieldHarvest.pick(world, ref, held, at, ray.face(), crouching, authorized);
            if (!TreeSurvey.trunk(block.getId())) return FieldHarvest.chop(world, ref, held, pos, block);
            var cuts = EquipmentWork.timber(world, pos, block, !crouching);
            if (cuts.isEmpty() && !crouching) cuts = EquipmentWork.timber(world, pos, block, false);
            if (cuts.isEmpty()) return false;
            var root = cuts.getFirst();
            if (cuts.size() == 1) return root.harvest(world, ref, store, held);
            // Keep the trunk standing during the queued cuts. Removing it now lets native
            // physics take the crown before its player-authorized leaf drops can run.
            var event = new BreakBlockEvent(world.getChunkStore(), held, new Vector3i(at), block);
            BlockBreaks.consult(ref, event);
            if (event.isCancelled() || event.getBlockType() != block || event.getChunkGrid() != world.getChunkStore()
                    || !at.equals(event.getTargetBlock()) || !held.equals(event.getItemInHand())
                    || !authorized.getAsBoolean()
                    || !root.standing(world)) return false;
            state.axeHeld = authorized;
            state.logs.addAll(cuts.subList(1, cuts.size()));
            state.logs.addLast(root);
            return true;
        }
        if (!rail && (target == null || eye.distanceSquared(ray.end()) > melee * melee || !strikeAllowed(world, ref, target, held)
                || !ref.equals(ChargeStations.live(world, player))
                || store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) != bar || bar.getActiveSlot() != slot
                || !held.equals(hand.getItemStack(slot)) || user.getGameMode() != mode)) return false;
        if (!rail) {
            // A listener may have moved the attacker or placed an obstruction after the first ray.
            var current = TargetUtil.getLook(ref, store);
            double limit = 4 + bonus + (bonus > 0 && Augmentations.active(player, Implant.LUNGE) ? 1.2 : 0);
            if (!EquipmentWork.validRay(current.getPosition(), current.getDirection())
                    || !target.equals(FieldRay.aim(world, ref, current.getPosition(), current.getDirection(), limit).target())) return false;
        }
        boolean power = cutting && at != null && PulseRailgun.receiver(world, at);
        long cost = power ? PulseRailgun.PULSE : rail ? PulseRailgun.operatingCost(held, beam)
            : Equipment.operatingCost(held, 2_048);
        long surge = rail ? 0 : Equipment.operatingCost(held, 16_384);
        long energy = Equipment.energy(held);
        boolean powered = creative || energy >= cost;
        boolean storm = !rail && state.lightning <= tick && (creative || energy >= cost + surge);
        if (rail && !powered) {
            player.sendMessage(Message.translation("circuitry.prospect.charge").param("cost", cost));
            state.ready = tick * 20 + 10L * tps;
            return false;
        }
        if (storm) cost += surge;
        var paid = !creative && powered ? Equipment.charged(held, energy - cost) : held;
        if (paid != held && (!Equipment.replace(hand, slot, held, paid) || !ref.equals(ChargeStations.live(world, player))
                || store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) != bar
                || user.getGameMode() != mode || bar.getActiveSlot() != slot || !paid.equals(hand.getItemStack(slot)))) return false;
        if (rail) {
            state.ready = beam ? Math.max(tick * 20 - 19, state.ready) + tps : tick * 20 + 24L * tps;
            FieldRay.flash(world, new Vector3d(eye).add(0, -.25, 0), ray.end(), beam ? .04f : .14f);
            if (!beam || state.sound <= tick) {
                ChargeStations.sound(world, "Transfer", eye.x, eye.y, eye.z, .9f, beam ? 1.5f : .65f);
                state.sound = tick + Math.max(1, tps / 3);
            }
            new PulseRailgun(world, player, ref, bar, slot, paid, ray, beam).hit(state.focus, cutting, power);
            return true;
        }
        float damage = powered ? smash(user.getCurrentFallDistance()) : 8;
        state.ready = tick * 20 + 12L * tps;
        if (!FieldRay.hurt(world, ref, target, damage)) {
            if (paid != held) Equipment.replace(hand, slot, paid, held);
            return false;
        }
        if (powered && damage > 8) user.setCurrentFallDistance(0);
        if (storm) {
            state.lightning = tick + 2L * tps;
            state.bolts.add(new Storm(target, paid, tick, Math.floor(damage / 2)));
            FieldRay.flash(world, new Vector3d(ray.end()).add(3, 7, -4), ray.end(), .11f);
        }
        return true;
    }

    public static boolean area(ItemStack held) {
        return PICK.equals(held.getItemId()) && !Boolean.FALSE.equals(held.getFromMetadataOrNull(AREA, Codec.BOOLEAN));
    }

    public static float smash(double drop) {
        if (!Double.isFinite(drop) || drop <= 1.5) return 8;
        return (float) (8 + (drop <= 3 ? 8 * drop : drop <= 8 ? 32 + 4 * (drop - 3) : 48 + drop - 8));
    }

    /** Each lightning strike follows its own victim. A later protection or move can veto the rest. */
    private static boolean strikeAllowed(World world, Ref<EntityStore> actor, Ref<EntityStore> target, ItemStack mace) {
        if (!actor.isValid() || !target.isValid() || target.getStore() != actor.getStore()) return false;
        if (!MachinePermissions.registered()) return true;
        var store = actor.getStore();
        var owner = store.getComponent(actor, PlayerRef.getComponentType());
        var body = store.getComponent(target, TransformComponent.getComponentType());
        if (owner == null || body == null || !body.getPosition().isFinite()) return false;
        var point = new Vector3d(body.getPosition());
        int x = (int) Math.floor(point.x), y = (int) Math.floor(point.y), z = (int) Math.floor(point.z);
        var type = Blocks.type(world, x, y, z);
        return type != null && MachinePermissions.check(new MachinePermissions.Contact(world, owner.getUuid(),
            x, y, z, Direction.DOWN, MachinePermissions.Kind.ATTACK, Equipment.MACE.id(), type, mace, ""))
            != MachinePermissions.Decision.DENY && actor.equals(ChargeStations.live(world, owner)) && target.isValid()
            && store.getComponent(target, TransformComponent.getComponentType()) == body && point.equals(body.getPosition());
    }

    public static final class Sessions implements Resource<EntityStore> {
        private final Map<UUID, Use> players = new HashMap<>();

        private void tick(World world) {
            players.values().removeIf(use -> use.done(world));
        }

        @Override public Sessions clone() { return new Sessions(); }
    }

    private static final class Use {
        final PlayerRef player;
        long ready, lightning, sound;
        final PulseRailgun.Focus focus = new PulseRailgun.Focus();
        final ArrayDeque<Storm> bolts = new ArrayDeque<>();
        final ArrayDeque<EquipmentWork.Cut> logs = new ArrayDeque<>();
        BooleanSupplier axeHeld;
        FieldHarvest.Wave wave;

        Use(PlayerRef player) { this.player = player; }

        boolean done(World world) {
            long tick = world.getTick();
            if (logs.isEmpty() && bolts.isEmpty() && wave == null) {
                return tick * 20 >= ready + 40L * world.getTps() && tick >= lightning;
            }
            var ref = ChargeStations.live(world, player);
            if (ref == null) return true;
            bolts.removeIf(storm -> storm.done(world, ref));
            if (wave != null && wave.advance(world, ref)) wave = null;
            if (!logs.isEmpty()) {
                var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                var axe = bar == null || bar.getActiveSlot() < 0 ? null : bar.getInventory().getItemStack(bar.getActiveSlot());
                if (ItemStack.isEmpty(axe) || !AXE.equals(axe.getItemId()) || !logs.getLast().standing(world)) logs.clear();
                for (int i = 0; i < 8 && !logs.isEmpty() && ref.isValid(); i++) {
                    if (axeHeld == null || !axeHeld.getAsBoolean()
                            || !logs.removeFirst().harvest(world, ref, ref.getStore(), axe)) logs.clear();
                }
                if (logs.isEmpty()) axeHeld = null;
            }
            return false;
        }
    }

    private static final class Storm {
        private final Ref<EntityStore> target;
        private final ItemStack mace;
        private final long start;
        private final float damage;
        private int count;

        Storm(Ref<EntityStore> target, ItemStack mace, long start, double damage) {
            this.target = target;
            this.mace = mace;
            this.start = start;
            this.damage = (float) damage;
        }

        boolean done(World world, Ref<EntityStore> player) {
            if (!target.isValid() || !player.isValid() || target.getStore() != player.getStore()) return true;
            if ((world.getTick() - start) * 2 < (count + 1L) * world.getTps()) return false;
            if (!strikeAllowed(world, player, target, mace)) return true;
            var body = target.getStore().getComponent(target, TransformComponent.getComponentType());
            if (body == null) return true;
            var at = new Vector3d(body.getPosition()).add(0, .8, 0);
            double angle = ++count * Math.PI * .8;
            FieldRay.flash(world, new Vector3d(at).add(7 * Math.cos(angle), 7, 7 * Math.sin(angle)), at, .09f);
            return !FieldRay.hurt(world, player, target, damage) || count >= 5;
        }
    }
}
