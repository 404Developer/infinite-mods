package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.PreventInventoryAccess;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.FieldRay;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Creative setup of a single plain spare. The original device never enters the inventory. */
public final class CreativeReserve extends SimpleInstantInteraction {
    public static final BuilderCodec<CreativeReserve> CODEC = BuilderCodec
        .builder(CreativeReserve.class, CreativeReserve::new, SimpleInstantInteraction.CODEC)
        .documentation("Crouch and press Ability 1 to match a placed device's reserve.").build();
    private static final ScopedValue<Boolean> CHECKING = ScopedValue.newInstance();

    @Override public WaitForDataFrom getWaitForDataFrom() { return WaitForDataFrom.Server; }

    @Override protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext context,
                                      @Nonnull CooldownHandler cooldown) {
        context.getState().state = InteractionState.Failed;
        var actor = context.getEntity();
        var commands = context.getCommandBuffer();
        var held = context.getHeldItem();
        int grid = context.getTargetChunkGridNetworkId();
        if (CHECKING.isBound() || type != InteractionType.Ability1 || actor == null || commands == null
                || ItemStack.isEmpty(held) || !held.isValid() || !held.equals(new ItemStack(held.getItemId()))
                || grid != InteractionContext.INVALID_TARGET_CHUNK_GRID && grid != ChunkGrid.MAIN_CHUNK_GRID_NETWORK_ID) return;
        var player = commands.getComponent(actor, PlayerRef.getComponentType());
        var bar = commands.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (player == null || bar == null || context.getHeldItemSlot() < 0) return;
        var world = commands.getExternalData().getWorld();
        var hand = new Hand(world, player, actor, bar, context.getHeldItemContainer(), context.getHeldItemSlot(), held);
        var sample = hand.read();
        if (sample == null) return;
        world.execute(() -> ScopedValue.where(CHECKING, true).run(() -> hand.apply(sample)));
        context.getState().state = InteractionState.Finished;
    }

    private record Hand(World world, PlayerRef player, Ref<EntityStore> actor, InventoryComponent.Hotbar bar,
                        ItemContainer items, short slot, ItemStack held) {
        /** The native SetCreativeItem gate plus a live local player and an entirely Creative world. */
        private boolean authorized() {
            if (!world.isInThread() || !actor.equals(ChargeStations.live(world, player))
                    || Universe.get().getPlayer(player.getUuid()) != player || !world.getPlayerRefs().contains(player)) return false;
            var store = actor.getStore();
            var motion = store.getComponent(actor, MovementStatesComponent.getComponentType());
            return !store.getArchetype(actor).contains(PreventInventoryAccess.getComponentType())
                && store.getComponent(actor, Player.getComponentType()).getGameMode() == GameMode.Creative
                && CreativePower.enabled(world) && motion != null && motion.getMovementStates() != null
                && motion.getMovementStates().crouching && store.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) == bar
                && bar.getInventory() == items && bar.getActiveSlot() == slot && items.getItemStack(slot) == held
                && held.equals(new ItemStack(held.getItemId()));
        }

        @Nullable private Sample read() {
            if (!authorized()) return null;
            var look = TargetUtil.getLook(actor, actor.getStore());
            var eye = look.getPosition();
            var dir = look.getDirection();
            if (!eye.isFinite() || !dir.isFinite() || dir.lengthSquared() < 1e-8) return null;
            double reach = EquipmentWork.reach(Augmentations.profile(player));
            var hit = FieldRay.interact(world, actor, eye, dir, reach);
            var p = hit.block();
            if (p == null || hit.face().lengthSquared() != 1 || hit.end().distanceSquared(eye) > reach * reach) return null;
            var block = Blocks.type(world, p.x, p.y, p.z);
            String id = held.getItemId();
            if (block == null || !id.equals(Blocks.withoutState(block).getId())) return null;
            var at = FieldWork.Cell.read(world, BlockPos.pack(p.x, p.y, p.z), block);
            if (at.source() == null || !at.source().isValid() || !at.ownerAllows(player.getUuid())) return null;
            var toward = Direction.of(hit.face()).opposite();
            if (id.equals(Equipment.BATTERY.id()) || id.equals(Batteries.HIGH_CAPACITY)) {
                var battery = Batteries.at(world, p.x, p.y, p.z);
                return battery == null || battery.getAmount() <= 0 ? null
                    : new Sample(at, toward, battery, "", battery.getAmount());
            }
            if (id.equals(FluidTank.BLOCK)) {
                var tank = FluidTank.at(world, p.x, p.y, p.z);
                if (tank == null) return null;
                var contents = tank.fluidPort(null);
                return contents.amount() <= 0 ? null : new Sample(at, toward, tank, contents.fluid(), contents.amount());
            }
            if (!id.equals(PortableTank.SMALL) && !id.equals(PortableTank.LARGE)) return null;
            var tank = PortableTank.at(world, p.x, p.y, p.z);
            return tank == null || tank.amount() <= 0 ? null : new Sample(at, toward, tank, tank.fluid(), tank.amount());
        }

        private boolean allowed(Sample sample) {
            var at = sample.at;
            return MachinePermissions.check(new MachinePermissions.Contact(world, player.getUuid(),
                at.x(), at.y(), at.z(), sample.toward, MachinePermissions.Kind.USE, held.getItemId(),
                at.block(), held, "MatchReserve")) != MachinePermissions.Decision.DENY;
        }

        private void apply(Sample sample) {
            if (!sample.same(read()) || !allowed(sample) || !sample.same(read())
                    || !MachineActor.use(world, actor, sample.at.pos(), InteractionType.Use, held)
                    || !sample.same(read()) || !allowed(sample) || !sample.same(read())) return;
            var result = sample.pack(held.getItemId());
            if (result != null && sample.same(read())) Equipment.replace(items, slot, held, result);
        }
    }

    private record Sample(FieldWork.Cell at, Direction toward, Component<ChunkStore> device, String liquid, long amount) {
        boolean same(@Nullable Sample other) {
            return other != null && device == other.device && at.equals(other.at) && toward == other.toward
                && liquid.equals(other.liquid) && amount == other.amount;
        }

        /** Construct fresh item data. Leave labels, sockets, trays, valves and owner information in place. */
        @Nullable ItemStack pack(String id) {
            var shell = new ItemStack(id);
            if (liquid.isEmpty()) return Equipment.charged(shell, amount);
            var tank = TankExchange.unpack(shell);
            if (tank == null || !FluidContainers.supported(liquid) || amount > tank.contents().capacity()
                    || tank.contents().insert(liquid, (int) amount, false) != amount) return null;
            return tank.pack().get();
        }
    }
}
