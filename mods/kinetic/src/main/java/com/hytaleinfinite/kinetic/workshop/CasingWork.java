package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.machine.TreeFelling;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import org.joml.Vector3i;

/** Wrap an existing stripped block. A hand and an owned Deployer both need break and place permission. */
public final class CasingWork {
    public static final Map<String, String> FINISHES = Map.of(
        "Kinetic_Plate_Bronze", "Kinetic_Riveted_Casing",
        "Kinetic_Plate_Copper", "Kinetic_Verdigris_Casing",
        "Kinetic_Plate_Iron", "Kinetic_Steel_Casing",
        "Kinetic_Plate_Gold", "Kinetic_Gilt_Casing",
        "Kinetic_Plate_Brass", "Kinetic_Lacquer_Casing",
        WorkshopKit.LENS, "Kinetic_Porcelain_Casing");

    private CasingWork() {}

    public static boolean ready(World world, int x, int y, int z) {
        if (!world.isInThread()) return false;
        var block = Blocks.type(world, x, y, z);
        if (block == null || !("Wood_Stripped_Deco".equals(block.getId())
                || TreeFelling.trunk(block) && "Stripped".equals(Blocks.state(world, x, y, z)))) return false;
        var pos = BlockPos.pack(x, y, z);
        var rules = world.getGameplayConfig().getWorldConfig();
        return rules.isBlockPlacementAllowed() && rules.isBlockGatheringAllowed() && rules.isBlockBreakingAllowed(block)
            && Blocks.base(world, x, y, z) == pos && Blocks.spaces(world, x, y, z).length == 1
            && Fluids.fluid(world, x, y, z) == null && !KineticNetworks.of(world).isSwept(x, y, z)
            && Bonds.group(world, pos).length == 1 && !BlockMotion.occupied(world, pos);
    }

    public static boolean permit(World world, Ref<EntityStore> ref, Vector3i at, ItemStack tool, BlockType before) {
        String casing = FINISHES.get(tool.getItemId());
        if (casing == null || !ref.isValid() || !ready(world, at.x, at.y, at.z)) return false;
        var store = ref.getStore();
        var rotation = Blocks.rotation(world, at.x, at.y, at.z);
        var removal = new BreakBlockEvent(world.getChunkStore(), tool, new Vector3i(at), before);
        store.invoke(ref, removal);
        if (!ref.isValid() || removal.isCancelled() || !at.equals(removal.getTargetBlock())
            || removal.getBlockType() != before || !tool.equals(removal.getItemInHand())) return false;
        var unit = new ItemStack(casing);
        var placement = new PlaceBlockEvent(world.getChunkStore(), unit, new Vector3i(at), rotation);
        LiveMirror.generated(ref, placement);
        return ref.isValid() && !placement.isCancelled() && at.equals(placement.getTargetBlock())
            && rotation.equals(placement.getRotation()) && unit.equals(placement.getItemInHand())
            && before == Blocks.type(world, at.x, at.y, at.z) && rotation.equals(Blocks.rotation(world, at.x, at.y, at.z));
    }

    public static boolean apply(World world, int x, int y, int z, String product) {
        return FINISHES.containsValue(product) && ready(world, x, y, z)
            && Blocks.place(world, x, y, z, product, Blocks.rotation(world, x, y, z));
    }

    static boolean use(WorkshopUse.Hand hand, Vector3i target) {
        var world = hand.world();
        var depot = Depots.at(world, target.x, target.y, target.z);
        if (depot != null) {
            var work = depot.held();
            if (ItemStack.isEmpty(work) || !work.getItemId().startsWith("Kinetic_Stripped_")
                || !work.isStackableWith(new ItemStack(work.getItemId()))) return hand.fail("strip");
            var result = List.of(new ItemStack(FINISHES.get(hand.item().getItemId())));
            if (!DepotTools.free(depot, work) || !depot.make(1, result, true)) return hand.fail("occupied");
            return exchange(hand, target, () -> {
                if (depot != Depots.at(world, target.x, target.y, target.z)
                    || !DepotTools.free(depot, work) || !depot.make(1, result, false)) return false;
                BlockEntities.markChanged(world, target.x, target.y, target.z);
                return true;
            });
        }
        var block = Blocks.type(world, target.x, target.y, target.z);
        if (!ready(world, target.x, target.y, target.z)) return hand.fail("strip");
        // Run protection callbacks outside the entity iteration and recheck the selected stack and ray.
        if (hand.context() != null) {
            var detached = hand.detached();
            world.execute(() -> wrap(detached, target, block));
            return true;
        }
        return wrap(hand, target, block);
    }

    private static boolean wrap(WorkshopUse.Hand hand, Vector3i target, BlockType before) {
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !hand.holding() || before != Blocks.type(world, target.x, target.y, target.z)
            || !target.equals(WorkshopAim.find(world, ref, 6)) || !permit(world, ref, target, hand.item(), before)
            || !hand.holding() || !target.equals(WorkshopAim.find(world, ref, 6))) return hand.fail("blocked");
        return exchange(hand, target, () -> before == Blocks.type(world, target.x, target.y, target.z)
            && apply(world, target.x, target.y, target.z, FINISHES.get(hand.item().getItemId())));
    }

    private static boolean exchange(WorkshopUse.Hand hand, Vector3i target, BooleanSupplier wrap) {
        var world = hand.world();
        int n = hand.item().getQuantity();
        if (!hand.creative() && !hand.replace(n == 1 ? ItemStack.EMPTY : hand.item().withQuantity(n - 1))) return false;
        if (!wrap.getAsBoolean()) {
            var unit = hand.item().withQuantity(1);
            if (!hand.creative() && ContainerPort.of(hand.bar()).insert(unit, false) == 0) DepotTools.drop(world, target, unit);
            return false;
        }
        hand.feedback(target, "Polish", "Polish", .8);
        return true;
    }
}
