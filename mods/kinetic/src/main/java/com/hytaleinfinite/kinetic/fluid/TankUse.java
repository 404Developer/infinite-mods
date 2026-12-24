package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A creative tank keeps the sample in hand. Every ordinary exchange spends exactly one measure. */
public final class TankUse extends BlockInteraction {
    public static final BuilderCodec<TankUse> CODEC = BuilderCodec
        .builder(TankUse.class, TankUse::new, SimpleBlockInteraction.CODEC)
        .documentation("Exchange a canister with a tank or set a creative supply.").build();

    static void register(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register("KineticTankUse", TankUse.class, CODEC);
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i at) {
        return use(world, entities, context.getEntity(), at, context);
    }

    public static boolean use(World world, Ref<EntityStore> entity, Vector3i at) {
        return use(world, entity.getStore(), entity, at, null);
    }

    static boolean use(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> entity,
                               Vector3i at, @Nullable InteractionContext context) {
        if (entity == null || !entity.isValid() || !world.isInThread()
                || entity.getStore().getExternalData().getWorld() != world) return false;
        var player = entities.getComponent(entity, PlayerRef.getComponentType());
        var transform = entities.getComponent(entity, TransformComponent.getComponentType());
        if (player == null || transform == null
                || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144) return false;
        var tank = KineticTank.at(world, at.x, at.y, at.z);
        var bar = entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        if (bar == null) return false;
        var drain = tank == null ? ItemDrain.at(world, at.x, at.y, at.z) : null;
        if (drain != null && drain.item() != null) return false;
        FluidPort storage = tank != null ? tank.volume : drain != null ? drain.tank : Spout.at(world, at.x, at.y, at.z);
        if (storage == null) {
            var pot = GardenVessel.at(world, at.x, at.y, at.z);
            if (pot != null) storage = pot.fluidPort(null);
        }
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        if (slot < 0 || slot >= items.getCapacity()) return false;
        var held = items.getItemStack(slot);
        if (ItemStack.isEmpty(held)) {
            return tank != null && tank.creative && (context == null || ItemStack.isEmpty(context.getHeldItem()))
                && BlockScreen.open(KineticTank.CREATIVE, entity, entity.getStore(), world, at);
        }
        if (context != null && (context.getHeldItemContainer() != items
                || context.getHeldItemSlot() != slot || !held.equals(context.getHeldItem()))) return false;
        if (storage instanceof Spout spout && spout.selectSoil(held.getItemId())) {
            BlockEntities.markChanged(world, at.x, at.y, at.z);
            player.sendMessage(Message.translation(spout.makesMud() ? "kinetic.spout.mud" : "kinetic.spout.grass"));
            return true;
        }
        if (storage == null && Handling.FILTER.equals(held.getItemId())) {
            if (!MechanicalPumps.sampleList(world, at.x, at.y, at.z, HandlingFilter.read(held))) {
                player.sendMessage(Message.translation("kinetic.pipe.needLiquids"));
                return false;
            }
            var pipe = FluidPipe.at(world, at.x, at.y, at.z);
            player.sendMessage(Message.translation("kinetic.pipe.sample").param("fluid", pipe.selected()));
            return true;
        }
        var measure = LiquidMeasure.drain(held);
        String sample = measure == null ? "" : measure.liquid();
        if (storage == null) {
            if (sample.isEmpty() || !MechanicalPumps.sample(world, at.x, at.y, at.z, sample)) return false;
            player.sendMessage(Message.translation("kinetic.pipe.sample").param("fluid", FluidContainers.name(sample)));
            return true;
        }
        if (tank != null && tank.creative) {
            // A loose reservoir supplies a sample only if its saved valve allows withdrawal.
            // Otherwise it may receive the current creative supply through its inlet.
            if (TankExchange.reservoir(held)) sample = TankExchange.supply(held);
            else if (sample.isEmpty() && !LiquidMeasure.empty(held)) return false;
            boolean fill = sample.isEmpty();
            String liquid = fill ? storage.fluid() : sample;
            if (!FluidContainers.supported(liquid) || tank.volume != storage
                    || !tank.volume.permits(player.getUuid(), liquid)
                    || !entity.isValid() || entity.getStore().getExternalData().getWorld() != world
                    || entities.getComponent(entity, PlayerRef.getComponentType()) != player
                    || entities.getComponent(entity, InventoryComponent.Hotbar.getComponentType()) != bar
                    || entities.getComponent(entity, TransformComponent.getComponentType()) != transform
                    || transform.getPosition().distanceSquared(at.x + .5, at.y + .5, at.z + .5) > 144
                    || bar.getInventory() != items || bar.getActiveSlot() != slot || !held.equals(items.getItemStack(slot))
                    || tank.volume != storage || KineticTank.at(world, at.x, at.y, at.z) != tank) return false;
            if (!fill) {
                if (!tank.volume.sample(liquid)) return false;
                player.sendMessage(Message.translation("kinetic.tank.sample").param("fluid", FluidContainers.name(liquid)));
                return true;
            }
        } else if (sample.isEmpty() && !LiquidMeasure.empty(held)) return false;
        var inventory = InventoryComponent.getCombined(entities, entity, InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        if (!FluidContainers.exchange(storage, items, slot, held, inventory)) {
            player.sendMessage(Message.translation("kinetic.tank.blocked"));
            return false;
        }
        BlockEntities.markChanged(world, at.x, at.y, at.z);
        if (context != null) context.setHeldItem(items.getItemStack(slot));
        return true;
    }
}
