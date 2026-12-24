package com.hytaleinfinite.api.fluid;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.fluid.FluidContainers.VOLUME;

/** Right-click the first source in view to collect it, or a solid face to pour a full canister. */
public final class CanisterUse extends SimpleInstantInteraction {
    public static final String ID = "Infinite_CanisterUse";
    public static final BuilderCodec<CanisterUse> CODEC = BuilderCodec
        .builder(CanisterUse.class, CanisterUse::new, SimpleInstantInteraction.CODEC)
        .documentation("Move one bucket between a canister and a visible source.").build();

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context, @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var entities = context.getCommandBuffer();
        int grid = context.getTargetChunkGridNetworkId();
        if (type != InteractionType.Secondary || entities == null
                || grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
        if (use(entities.getExternalData().getWorld(), entities, context.getEntity(), context)) {
            context.getState().state = InteractionState.Finished;
        }
    }

    public static boolean use(World world, Ref<EntityStore> actor) {
        if (actor == null || !actor.isValid() || !world.isInThread()) return false;
        return use(world, actor.getStore(), actor, null);
    }

    private static boolean use(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor,
                               @Nullable InteractionContext click) {
        if (actor == null || !actor.isValid() || !world.isInThread() || actor.getStore().getExternalData().getWorld() != world
                || entities.getComponent(actor, PlayerRef.getComponentType()) == null) return false;
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) return false;
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var held = items.getItemStack(slot);
        if (ItemStack.isEmpty(held) || click != null && (click.getHeldItemContainer() != items
                || click.getHeldItemSlot() != slot || !held.equals(click.getHeldItem()))) return false;
        boolean take = FluidContainers.empty(held);
        var rules = world.getGameplayConfig().getWorldConfig();
        if (take ? !rules.isBlockGatheringAllowed() : !rules.isBlockPlacementAllowed()) return false;
        String id = FluidContainers.fluid(held);
        if (!take && !WorldLiquids.hasSource(id)) return false;
        var cell = trace(world, entities, actor, take);
        if (cell == null) return false;
        int x = cell.x, y = cell.y, z = cell.z;
        var block = Blocks.type(world, x, y, z);
        var old = Fluids.fluid(world, x, y, z);
        int level = Fluids.level(world, x, y, z);
        if (take) id = WorldLiquids.liquid(old);
        var result = take ? FluidContainers.fill(held, id) : FluidContainers.drain(held);
        if (result == null || block == null) return false;
        if (MachinePermissions.registered()) {
            var hit = BlockHit.of(world, entities, actor, cell);
            var player = entities.getComponent(actor, PlayerRef.getComponentType());
            if (hit == null || MachinePermissions.check(new MachinePermissions.Contact(world, player.getUuid(),
                    x, y, z, hit.face().opposite(), take ? MachinePermissions.Kind.USE : MachinePermissions.Kind.PLACE,
                    ID, block, held, id)) == MachinePermissions.Decision.DENY) return false;
        }
        var context = click;
        if (context == null) {
            var manager = entities.getComponent(actor, InteractionModule.get().getInteractionManagerComponent());
            if (manager == null) return false;
            context = InteractionContext.forInteraction(manager, actor, InteractionType.Secondary, actor.getStore());
        }
        var check = new UseBlockEvent.Pre(world.getChunkStore(), InteractionType.Secondary, context, new Vector3i(cell), block);
        if (click == null) actor.getStore().invoke(actor, check);
        else click.getCommandBuffer().invoke(actor, check);
        if (check.isCancelled() || !cell.equals(check.getTargetBlock()) || check.getBlockType() != block
                || !actor.isValid() || actor.getStore().getExternalData().getWorld() != world
                || entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) != bar
                || bar.getActiveSlot() != slot || !held.equals(items.getItemStack(slot))
                || block != Blocks.type(world, x, y, z) || old != Fluids.fluid(world, x, y, z)
                || level != Fluids.level(world, x, y, z) || !cell.equals(trace(world, entities, actor, take))) return false;
        var inventory = InventoryComponent.getCombined(entities, actor, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        if (held.getQuantity() > 1 && ContainerPort.of(inventory).insert(result, true) != 1) return false;
        var measure = new FluidStore(VOLUME);
        if (take) measure.set(id, VOLUME);
        if (!Fluids.set(world, x, y, z, take ? null : WorldLiquids.sourceId(id), take ? 0 : 1)) return false;
        if (!FluidContainers.exchange(measure, items, slot, held, inventory)) {
            Fluids.set(world, x, y, z, old == null ? null : old.getId(), level);
            return false;
        }
        if (click != null) click.setHeldItem(items.getItemStack(slot));
        return true;
    }

    /** Walk voxel boundaries so a thin grazing hit cannot skip an intervening wall. */
    @Nullable
    private static Vector3i trace(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor, boolean take) {
        var eye = BlockHit.eye(entities, actor);
        var head = entities.getComponent(actor, HeadRotation.getComponentType());
        if (head == null || eye == null || !eye.isFinite()) return null;
        var look = new Vector3d(head.getDirection()).normalize();
        if (!look.isFinite()) return null;
        int x = (int) Math.floor(eye.x), y = (int) Math.floor(eye.y), z = (int) Math.floor(eye.z);
        double a = boundary(eye.x, look.x), b = boundary(eye.y, look.y), c = boundary(eye.z, look.z);
        Vector3i before = null;
        for (int i = 0; i < 16; i++) {
            if (y <= 0 || Blocks.sectionRef(world, x, y, z) == null || KineticNetworks.of(world).isSwept(x, y, z)) return null;
            var block = Blocks.type(world, x, y, z);
            if (block == null || block.isUnknown()) return null;
            if (!WorldLiquids.permeable(block)) return take ? null : before;
            var liquid = Fluids.fluid(world, x, y, z);
            if (take && WorldLiquids.source(liquid)) return new Vector3i(x, y, z);
            before = liquid == null ? new Vector3i(x, y, z) : null;
            double next = Math.min(a, Math.min(b, c));
            if (next > 6) break;
            if (a == next) { x += look.x > 0 ? 1 : -1; a += Math.abs(1 / look.x); }
            if (b == next) { y += look.y > 0 ? 1 : -1; b += Math.abs(1 / look.y); }
            if (c == next) { z += look.z > 0 ? 1 : -1; c += Math.abs(1 / look.z); }
        }
        return null;
    }

    private static double boundary(double at, double step) {
        if (step == 0) return Double.POSITIVE_INFINITY;
        return (Math.floor(at) + (step > 0 ? 1 : 0) - at) / step;
    }
}
