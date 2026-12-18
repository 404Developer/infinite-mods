package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Surface changes keep the block, orientation, attachments and glue intact. */
public final class CopperWork {
    public static final String BLOCK = "Kinetic_Verdigris_Casing";
    public static final String WAX = "Kinetic_Sealing_Wax";
    private static final String ROOF = "Kinetic_Copperwork_";
    private static final List<String> METAL = List.of("Bright", "Dull", "Flecked", Blocks.DEFAULT_STATE);
    private static final List<String> SEALED = List.of("WaxedBright", "WaxedDull", "WaxedFlecked", "WaxedGreen");

    private CopperWork() {}

    public static boolean casing(@Nullable BlockType type) {
        var base = Blocks.withoutState(type);
        return base != null && BLOCK.equals(base.getId());
    }

    public static boolean surface(@Nullable BlockType type) {
        var base = Blocks.withoutState(type);
        return base != null && (BLOCK.equals(base.getId()) || base.getId().startsWith(ROOF));
    }

    public static boolean tool(@Nullable ItemStack held) {
        return !ItemStack.isEmpty(held) && (WAX.equals(held.getItemId()) || DepotTools.remaining(held) > 0);
    }

    @Nullable
    public static String next(World world, int x, int y, int z, String agent) {
        if (!world.isInThread()) return null;
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (!surface(block)) return null;
        var pos = BlockPos.pack(x, y, z);
        if (Blocks.base(world, x, y, z) != pos || BlockMotion.occupied(world, pos)
                || KineticNetworks.of(world).isSwept(x, y, z)) return null;
        if (block.getId().startsWith(ROOF)) return roof(block.getId(), agent);
        return transition(Blocks.state(world, x, y, z), agent);
    }

    @Nullable private static String transition(String state, String agent) {
        int sealed = SEALED.indexOf(state);
        if (sealed >= 0) return WorkshopKit.CLOTH.equals(agent) ? METAL.get(sealed) : null;
        int stage = METAL.indexOf(state);
        if (stage < 0) return null;
        return switch (agent) {
            case WorkshopKit.CLOTH -> stage > 0 ? METAL.get(stage - 1) : null;
            case WAX -> SEALED.get(stage);
            case "Water" -> stage + 1 < METAL.size() ? METAL.get(stage + 1) : null;
            default -> null;
        };
    }

    /** Roofing keeps a separate item for every finish so cut pieces can be packed and printed. */
    @Nullable public static String roof(String id, String agent) {
        if (!id.startsWith(ROOF)) return null;
        int split = id.indexOf('_', ROOF.length());
        if (split < 0) return null;
        String finish = id.substring(ROOF.length(), split);
        if ("Green".equals(finish)) finish = Blocks.DEFAULT_STATE;
        String next = transition(finish, agent);
        if (next == null) return null;
        String coat = Blocks.DEFAULT_STATE.equals(next) ? "Green" : next;
        return ROOF + coat + id.substring(split);
    }

    public static boolean apply(World world, int x, int y, int z, String agent, String expected) {
        if (expected == null || !expected.equals(next(world, x, y, z, agent))) return false;
        if (!expected.startsWith(ROOF)) return Blocks.setState(world, x, y, z, expected);
        var section = Blocks.sectionRef(world, x, y, z);
        var target = BlockType.getAssetMap().getAsset(expected);
        String state = Blocks.state(world, x, y, z);
        if (target != null && !Blocks.DEFAULT_STATE.equals(state)) target = target.getBlockForState(state);
        if (target == null || section == null || target.isUnknown() || !BlockMotion.buildingShape(target)) return false;
        int flags = SetBlockSettings.NO_DROP_ITEMS | SetBlockSettings.NO_FIRE_ON_BREAK
            | SetBlockSettings.NO_BREAK_FILLER | SetBlockSettings.NO_SET_FILLER
            | SetBlockSettings.NO_SEND_AUDIO | SetBlockSettings.NO_SEND_PARTICLES
            | SetBlockSettings.NO_UPDATE_NEIGHBOR_CONNECTIONS;
        if (!BlockOperations.setBlock(world.getChunkStore(), section, x, y, z,
                BlockType.getAssetMap().getIndex(target.getId()), target, Blocks.rotation(world, x, y, z).index(),
                FillerBlockUtil.NO_FILLER, flags)) return false;
        Bonds.rebind(world, BlockPos.pack(x, y, z));
        return true;
    }

    static boolean use(WorkshopUse.Hand hand, Vector3i at) {
        if (!tool(hand.item())) return hand.fail("spent");
        var before = Blocks.type(hand.world(), at.x, at.y, at.z);
        String target = next(hand.world(), at.x, at.y, at.z, hand.item().getItemId());
        if (target == null) return hand.fail("finish");
        if (hand.context() == null) return change(hand, at, before, target);
        var detached = hand.detached();
        hand.world().execute(() -> change(detached, at, before, target));
        return true;
    }

    private static boolean change(WorkshopUse.Hand hand, Vector3i at, BlockType before, String target) {
        var world = hand.world();
        var ref = WorkshopKit.live(world, hand.player());
        if (ref == null || !hand.holding() || before != Blocks.type(world, at.x, at.y, at.z)
            || !at.equals(WorkshopAim.find(world, ref, 6))
            || !MachineOwners.permitUse(world, hand.player().getUuid(), at.x, at.y, at.z, before)
            || !hand.holding() || !at.equals(WorkshopAim.find(world, ref, 6))) return hand.fail("blocked");
        String agent = hand.item().getItemId();
        if (WAX.equals(agent)) {
            return CasingWork.exchange(hand, at, () -> apply(world, at.x, at.y, at.z, agent, target));
        }
        var worn = DepotTools.worn(hand.item());
        if (!hand.creative() && !hand.replace(worn)) return false;
        if (!apply(world, at.x, at.y, at.z, agent, target)) {
            if (!hand.creative()) DepotTools.refund(hand, worn, at);
            return hand.fail("blocked");
        }
        hand.feedback(at, "Polish", "Polish", .85);
        return true;
    }
}
