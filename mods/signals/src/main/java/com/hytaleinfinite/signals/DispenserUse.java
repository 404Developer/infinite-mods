package com.hytaleinfinite.signals;

import com.hypixel.hytale.builtin.adventure.farming.interactions.FertilizeSoilInteraction;
import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** What "Use supplied item" does with one item at the outlet. An item without a use here is dropped. */
final class DispenserUse {
    /** Why the item stays inside, or null once it has been used. */
    record Outcome(@Nullable String refusal) {}

    private static final Outcome DONE = new Outcome(null);
    private static final Outcome BLOCKED = new Outcome("Clear the outlet");
    private static final String FIRE = "Fire", OFF = "Off";
    /** The first lasts for many lights and the second for one. */
    private static final String IGNITER = "Circuitry_Igniter", EMBER = "Circuitry_Ember_Charge";

    private final World world;
    private final long pos;
    private final Direction front;
    private final ControlDevice device;
    private final short slot;
    private final ItemStack item;
    private final int x, y, z;

    private DispenserUse(World world, long pos, long dest, Direction front, ControlDevice device, short slot) {
        this.world = world;
        this.pos = pos;
        this.front = front;
        this.device = device;
        this.slot = slot;
        item = device.supply().getItemStack(slot);
        x = x(dest);
        y = y(dest);
        z = z(dest);
    }

    /** Null passes the item on to be planted or dropped. */
    @Nullable
    static Outcome apply(World world, long pos, long dest, Direction front, ControlDevice device, short slot) {
        var use = new DispenserUse(world, pos, dest, front, device, slot);
        if (use.item.getItem() == null) return null;
        var liquid = use.liquid();
        if (liquid != null) return liquid;
        if (IGNITER.equals(use.item.getItemId()) || EMBER.equals(use.item.getItemId())) return use.ignite();
        if (MachineUse.operation(use.item) instanceof FertilizeSoilInteraction) return use.fertilise();
        if (use.item.getItem().getArmor() != null) return use.dress();
        if (DispenserHost.vehicle(use.item)) {
            return DispenserHost.launch(world, dest, front, use.item) && use.spend() ? DONE : null;
        }
        var shot = DispenserHost.shot(use.item);
        if (shot == null) return null;
        if (!Blocks.isClear(use.type())) return BLOCKED;
        // Pay first. The shot runs the game's own effects, and those may reach this block.
        if (!use.spend()) return new Outcome("Check supplies");
        if (DispenserHost.shoot(world, pos, front, device, shot)) return DONE;
        use.put(use.item.withQuantity(1));
        return new Outcome("Outlet refused");
    }

    private BlockType type() { return Blocks.type(world, x, y, z); }

    private boolean spend() { return device.supply().removeItemStackFromSlot(slot, 1).succeeded(); }

    private void wear() {
        double left = item.getDurability() - 1;
        device.supply().setItemStackForSlot(slot, left > 0 ? item.withDurability(left) : ItemStack.EMPTY, false);
    }

    /** Back where it came from, so that one bucket can pour and scoop in turn. */
    private void put(ItemStack stack) {
        var supply = device.supply();
        if (ItemStack.isEmpty(supply.getItemStack(slot))) supply.setItemStackForSlot(slot, stack, false);
        else if (ContainerPort.of(supply).insert(stack, false) != 1 && ContainerPort.of(device.returns()).insert(stack, false) != 1) {
            DroppedItems.scatter(world, x, y, z, List.of(stack));
        }
    }

    // --- Liquids --------------------------------------------------------------------------------

    @Nullable
    private Outcome liquid() {
        // Another name or a note on the container would be lost with it.
        if (!item.isStackableWith(new ItemStack(item.getItemId(), 1))) return null;
        boolean canister = FluidContainers.empty(item) || !FluidContainers.fluid(item).isEmpty();
        var full = LiquidMeasure.drain(item);
        if (full != null) {
            if (full.amount() != FluidContainers.VOLUME || !WorldLiquids.hasSource(full.liquid())) return refuse(canister);
            return pour(full);
        }
        if (!LiquidMeasure.empty(item)) return null;
        var here = Fluids.fluid(world, x, y, z);
        var filled = Fluids.isSource(here) ? LiquidMeasure.fill(item.withQuantity(1), WorldLiquids.liquid(here)) : null;
        if (filled == null) return refuse(canister);
        if (!world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return BLOCKED;
        // A cup or a bottle leaves the source as it was.
        if (filled.amount() == FluidContainers.VOLUME && !set(null)) return BLOCKED;
        if (spend()) put(filled.result());
        return DONE;
    }

    /** A bucket with nothing to do is dropped like any other item. A canister waits for its tank. */
    @Nullable
    private static Outcome refuse(boolean canister) {
        return canister ? new Outcome("Face a suitable tank port or liquid") : null;
    }

    private Outcome pour(LiquidMeasure full) {
        var here = Fluids.fluid(world, x, y, z);
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || !WorldLiquids.permeable(type())
                || here != null && (Fluids.isSource(here) || !full.liquid().equals(WorldLiquids.liquid(here)))
                || !set(WorldLiquids.sourceId(full.liquid()))) return BLOCKED;
        if (spend()) put(full.result());
        return DONE;
    }

    /** The liquid around it has to notice, or it would neither flow out nor dry up. */
    private boolean set(@Nullable String fluid) {
        var asset = fluid == null ? null : Fluid.getAssetMap().getAsset(fluid);
        if (fluid != null && asset == null || !Fluids.set(world, x, y, z, fluid, asset == null ? 0 : asset.getMaxFluidLevel())) return false;
        stir(x, y, z);
        for (var d : Direction.ALL) stir(x + d.dx, y + d.dy, z + d.dz);
        return true;
    }

    private void stir(int x, int y, int z) {
        var section = Blocks.section(world, x, y, z);
        if (section != null) section.setTicking(x, y, z, true);
    }

    // --- Fire -----------------------------------------------------------------------------------

    private Outcome ignite() {
        if (!world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed() || !light()) {
            return new Outcome("Face something to light");
        }
        if (EMBER.equals(item.getItemId())) spend();
        else wear();
        return DONE;
    }

    private boolean light() {
        var type = type();
        if (type != BlockType.EMPTY) {
            if (GameFixtures.ignite(world, x, y, z)) return true;
            String next = OFF.equals(Blocks.state(world, x, y, z)) ? MachineControls.lightChange(type) : null;
            return next != null && Blocks.setState(world, x, y, z, next);
        }
        if (Fluids.fluid(world, x, y, z) != null) return false;
        for (var d : Direction.ALL) {
            // A flame needs something to stand on or climb, other than the dispenser.
            if (d != front.opposite() && !Blocks.isClear(Blocks.type(world, x + d.dx, y + d.dy, z + d.dz))) return set(FIRE);
        }
        return false;
    }

    // --- Farming and armour ---------------------------------------------------------------------

    /** The soil itself, or the soil under a crop. */
    private Outcome fertilise() {
        int ground = BlockEntities.get(FarmingBlock.getComponentType(), world, x, y, z) != null ? y - 1 : y;
        var soil = BlockEntities.get(TilledSoilBlock.getComponentType(), world, x, ground, z);
        var section = Blocks.section(world, x, ground, z);
        if (soil == null || soil.isFertilized() || section == null) return new Outcome("Face tilled soil that needs fertiliser");
        soil.setFertilized(true);
        section.setTicking(x, ground, z, true);
        BlockEntities.markChanged(world, x, ground, z);
        wear();
        return DONE;
    }

    /** Only into an empty place, so nobody loses what they wear. */
    @Nullable
    private Outcome dress() {
        var store = world.getEntityStore().getStore();
        short place = (short) item.getItem().getArmor().getArmorSlot().getValue();
        for (var ref : Creatures.touching(world, new Vector3d(x, y, z), new Vector3d(x + 1, y + 1, z + 1))) {
            var worn = store.getComponent(ref, Player.getComponentType()) == null ? null
                : store.getComponent(ref, InventoryComponent.Armor.getComponentType());
            if (worn == null || place >= worn.getInventory().getCapacity()
                    || !ItemStack.isEmpty(worn.getInventory().getItemStack(place))) continue;
            if (!worn.getInventory().setItemStackForSlot(place, item.withQuantity(1), true).succeeded()) continue;
            spend();
            return DONE;
        }
        return null;
    }
}
