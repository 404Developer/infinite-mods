package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** A pneumatic produce launcher. Every pellet uses the game's projectile simulation and collision events. */
public final class PotatoCannon extends SimpleInstantInteraction {
    public static final String ID = "Kinetic_Potato_Cannon";
    public static final BuilderCodec<PotatoCannon> CODEC = BuilderCodec
        .builder(PotatoCannon.class, PotatoCannon::new, SimpleInstantInteraction.CODEC)
        .documentation("Fire the next piece of produce from a Potato Cannon.").build();
    private static ComponentType<EntityStore, Shot> shots;

    static void setup(JavaPlugin plugin) {
        shots = plugin.getEntityStoreRegistry().registerComponent(Shot.class, Shot::new);
        var codec = plugin.getCodecRegistry(Interaction.CODEC);
        codec.register("KineticCannon", PotatoCannon.class, CODEC);
        codec.register("KineticProduceImpact", Impact.class, Impact.CODEC);
    }

    /** A transient pellet belongs to one shot and can resolve a collision only once. */
    public static final class Shot implements Component<EntityStore> {
        private Ref<EntityStore> owner;
        private Produce round;
        private boolean spent;

        private Shot() {}
        private Shot(Ref<EntityStore> owner, Produce round) { this.owner = owner; this.round = round; }
        @Override @Nonnull public Shot clone() {
            var copy = new Shot(owner, round);
            copy.spent = spent;
            return copy;
        }
        public static ComponentType<EntityStore, Shot> type() { return shots; }
        public Produce round() { return round; }
    }

    private record Load(ItemContainer items, short slot, ItemStack stack, Produce round) {
        static Load at(ItemContainer items, short slot) {
            var stack = items.getItemStack(slot);
            var round = Produce.of(stack);
            return round == null ? null : new Load(items, slot, stack, round);
        }

        boolean take() { return items.removeItemStackFromSlot(slot, stack, 1, true, true).succeeded(); }

        void refund(WorkshopUse.Hand hand, Vector3d position) {
            var one = stack.withQuantity(1);
            if (ContainerPort.of(items).insert(one, false) == 0) {
                DroppedItems.scatter(hand.world(), (int) Math.floor(position.x), (int) Math.floor(position.y),
                    (int) Math.floor(position.z), List.of(one));
            }
        }
    }

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                      @Nonnull CooldownHandler cooldown) {
        var buffer = context.getCommandBuffer();
        var actor = context.getEntity();
        boolean accepted = type == InteractionType.Primary && buffer != null && actor != null && actor.isValid()
            && fire(buffer, actor, context);
        context.getState().state = accepted ? InteractionState.Finished : InteractionState.Failed;
    }

    public static boolean fire(CommandBuffer<EntityStore> buffer, Ref<EntityStore> actor, @Nullable InteractionContext context) {
        var world = buffer.getExternalData().getWorld();
        var player = buffer.getComponent(actor, PlayerRef.getComponentType());
        var body = buffer.getComponent(actor, Player.getComponentType());
        var main = buffer.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (main == null || body == null || player == null || !actor.equals(WorkshopKit.live(world, player))) return false;
        var bar = main.getInventory();
        short slot = main.getActiveSlot();
        if (slot < 0 || slot >= bar.getCapacity()) return false;
        var cannon = bar.getItemStack(slot);
        if (ItemStack.isEmpty(cannon) || !ID.equals(cannon.getItemId()) || cannon.getQuantity() != 1
            || context != null && (context.getHeldItemSlot() != slot || context.getHeldItemContainer() != bar
                || !cannon.equals(context.getHeldItem()))) return false;
        var session = WorkshopKit.session(buffer, actor);
        if (session.nextShot > world.getTick()) return false;
        var hand = new WorkshopUse.Hand(world, player, bar, slot, cannon, body.getGameMode() == GameMode.Creative,
            WorkshopKit.crouching(buffer, actor), context);
        Load chosen = Load.at(bar, (short) ((slot + 1) % bar.getCapacity()));
        if (chosen == null) {
            var inventory = InventoryComponent.getCombined(buffer, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
            for (short i = 0; chosen == null && i < inventory.getCapacity(); i++) chosen = Load.at(inventory, i);
        }
        if (chosen == null) return hand.fail("noAmmo");
        var load = chosen;
        var config = load.round.projectile();
        var eye = BlockHit.eye(buffer, actor);
        var head = buffer.getComponent(actor, HeadRotation.getComponentType());
        if (config == null || head == null || eye == null || !eye.isFinite()) return false;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite()) return false;
        boolean fired = AirTools.run(hand, 45, paid -> {
            if (!paid.creative() && !load.take()) return false;
            int launched = 0;
            try {
                for (int i = 0; i < load.round.count(); i++) {
                    var aim = spread(look, i, load.round.count());
                    var projectile = ProjectileModule.get().spawnProjectile(actor, buffer, config, new Vector3d(eye), aim);
                    if (projectile == null) break;
                    buffer.addComponent(projectile, shots, new Shot(actor, load.round));
                    launched++;
                }
                return launched > 0;
            } finally {
                if (launched == 0 && !paid.creative()) load.refund(paid, eye);
            }
        });
        if (fired) {
            session.nextShot = world.getTick() + load.round.delay(world.getTps());
            WorkshopKit.sound(world, "Eject", eye.x, eye.y, eye.z);
            WorkshopKit.particles(world, "Air", new Vector3d(eye).fma(.8, look));
        }
        return fired;
    }

    private static Vector3d spread(Vector3d aim, int pellet, int total) {
        if (pellet == 0) return new Vector3d(aim);
        var right = Math.abs(aim.y) < .99 ? new Vector3d(aim.z, 0, -aim.x).normalize() : new Vector3d(1, 0, 0);
        var up = new Vector3d(aim).cross(right).normalize();
        double angle = Math.PI * 2 * (pellet - 1) / (total - 1);
        return new Vector3d(aim).fma(.085 * Math.cos(angle), right).fma(.085 * Math.sin(angle), up).normalize();
    }

    public static final class Impact extends SimpleInstantInteraction {
        public static final BuilderCodec<Impact> CODEC = BuilderCodec
            .builder(Impact.class, Impact::new, SimpleInstantInteraction.CODEC)
            .documentation("Resolve a single native produce projectile hit.").build();

        @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

        @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                          @Nonnull CooldownHandler cooldown) {
            var buffer = context.getCommandBuffer();
            var pellet = context.getEntity();
            if (buffer == null || pellet == null || !pellet.isValid()) return;
            var shot = buffer.getComponent(pellet, shots);
            if (shot == null || shot.spent || shot.owner == null || shot.round == null || !shot.owner.isValid()) return;
            shot.spent = true;
            var world = buffer.getExternalData().getWorld();
            var pose = buffer.getComponent(pellet, TransformComponent.getComponentType());
            if (pose != null) WorkshopKit.particles(world, "Mark", new Vector3d(pose.getPosition()));
            if (type == InteractionType.ProjectileMiss) {
                ProduceLanding.contact(buffer, pellet, shot.owner, shot.round);
                return;
            }
            var target = context.getTargetEntity();
            if (type != InteractionType.ProjectileHit || target == null || !target.isValid() || target.equals(shot.owner)) return;
            var player = buffer.getComponent(target, Player.getComponentType());
            if (player != null && (!world.getWorldConfig().isPvpEnabled() || player.getGameMode() == GameMode.Creative)) return;
            var cause = DamageCause.getAssetMap().getAsset("Projectile");
            if (cause == null) cause = DamageCause.getAssetMap().getAsset("Physical");
            if (cause == null) return;
            var hit = new Damage(new Damage.ProjectileSource(shot.owner, pellet), cause, shot.round.power());
            DamageSystems.executeDamage(target, buffer, hit);
            if (!hit.isCancelled() && hit.getAmount() > 0) ProduceEffects.hit(buffer, target, shot.owner, shot.round);
        }
    }
}
