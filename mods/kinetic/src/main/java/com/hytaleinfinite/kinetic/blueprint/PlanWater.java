package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;
import org.joml.Vector3i;
import javax.annotation.Nullable;

/** A drawing carries a source asset, never a fluid level to multiply or inventory metadata. */
public final class PlanWater {
    static final String MATERIAL = LiquidMeasure.WATER;

    private PlanWater() {}

    public static boolean source(String id) {
        return "Water_Source".equals(id) || "Water_Source_NoRegen".equals(id);
    }

    public static boolean available(String id) {
        if (!source(id)) return false;
        var asset = Fluid.getAssetMap().getAsset(id);
        return Fluids.isSource(asset) && id.equals(asset.getId());
    }

    /** A saved print approval never overrides a live claim on the pour. */
    static boolean allowed(World world, UUID owner, Vector3i at) {
        if (!MachinePermissions.registered()) return true;
        var target = Blocks.type(world, at.x, at.y, at.z);
        return target != null && MachinePermissions.check(new MachinePermissions.Contact(world, owner, at.x, at.y, at.z,
            Direction.DOWN, MachinePermissions.Kind.USE, "POUR", target, new ItemStack(MATERIAL), "Water"))
            != MachinePermissions.Decision.DENY;
    }

    static boolean consult(World world, Ref<EntityStore> actor, Vector3i at, ItemStack bucket) {
        var player = actor.getStore().getComponent(actor, PlayerRef.getComponentType());
        var target = Blocks.type(world, at.x, at.y, at.z);
        return player != null && target != null && allowed(world, player.getUuid(), at)
            && MachineOwners.permitUse(world, player.getUuid(), at.x, at.y, at.z, target, bucket);
    }

    /** A full measure pays for one source. Partial drinks and decorated containers stay untouched. */
    @Nullable static ItemStack remainder(@Nullable ItemStack stack) {
        if (ItemStack.isEmpty(stack)) return null;
        String id = stack.getItemId();
        if (!MATERIAL.equals(id) && !FluidContainers.WATER.equals(id)
                && !"*Deco_Bucket_State_Filled_Water".equals(id)) return null;
        if (!BlueprintStation.plain(stack)) return null;
        var measure = LiquidMeasure.drain(stack);
        return measure != null && "Water".equals(measure.liquid()) && measure.amount() == FluidContainers.VOLUME
            ? measure.result() : null;
    }

    private static final Set<String> EMPTY = Set.of(LiquidMeasure.BUCKET, LiquidMeasure.WOODEN_BUCKET, FluidContainers.EMPTY);

    /** Empty buckets are also printable furnishings. Keep those in the tray whenever the drawing calls for them. */
    static Set<String> outputs(@Nullable BlueprintPlan layout) {
        if (layout == null || layout.cells().stream().noneMatch(BlueprintPlan.Cell::water)) return Set.of();
        var free = new HashSet<>(EMPTY);
        for (var cell : layout.cells()) free.remove(cell.material());
        return Set.copyOf(free);
    }

    static boolean returned(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && EMPTY.contains(stack.getItemId()) && BlueprintStation.plain(stack);
    }
}
