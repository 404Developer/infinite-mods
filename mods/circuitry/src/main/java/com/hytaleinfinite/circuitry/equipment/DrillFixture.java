package com.hytaleinfinite.circuitry.equipment;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Kind;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.machine.FieldFixtures;
import java.util.UUID;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Only a direct tool stroke or a deliberate wrench action may recover an empty fixture. */
record DrillFixture(long contact, long origin, BlockType material, FieldFixtures.Fixture fixture, boolean wrench) {
    @Nullable
    static DrillFixture inspect(World world, long contact, @Nullable UUID builder) {
        return inspect(world, contact, builder, false);
    }

    @Nullable
    static DrillFixture inspect(World world, long contact, @Nullable UUID builder, boolean wrench) {
        long origin = Blocks.base(world, BlockPos.x(contact), BlockPos.y(contact), BlockPos.z(contact));
        var material = Blocks.type(world, BlockPos.x(origin), BlockPos.y(origin), BlockPos.z(origin));
        if (material == null || material.getBlockEntity() == null || BlockBreaking.hardness(material) < 0
                || !world.getGameplayConfig().getWorldConfig().isBlockGatheringAllowed()) return null;
        var fixture = wrench ? FieldFixtures.wrench(world, origin, material, builder)
            : FieldFixtures.player(world, origin, material, builder);
        if (fixture == null || !fixture.spaces().contains(contact)) return null;
        for (long pos : fixture.spaces()) if (!dry(world, pos)) return null;
        for (long pos : fixture.supports()) if (!dry(world, pos)) return null;
        return new DrillFixture(contact, origin, material, fixture, wrench);
    }

    static boolean dry(World world, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var section = Blocks.sectionRef(world, x, y, z);
        if (y < 1 || section == null || Fluids.fluid(world, x, y, z) != null) return false;
        var physics = world.getChunkStore().getStore().getComponent(section, BlockPhysics.getComponentType());
        int mask = ChunkUtil.SIZE_MASK;
        return physics == null || !physics.isDeco(x & mask, y & mask, z & mask);
    }

    private boolean same(World world, PlayerRef owner) {
        var current = inspect(world, contact, owner.getUuid(), wrench);
        return current != null && origin == current.origin && material == current.material && fixture.same(current.fixture);
    }

    static boolean inReach(Vector3d eye, double reach, long pos) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        return eye.distanceSquared(Math.clamp(eye.x, x, x + 1), Math.clamp(eye.y, y, y + 1),
            Math.clamp(eye.z, z, z + 1)) <= reach * reach;
    }

    private boolean allowed(World world, PlayerRef owner, ItemStack tool, long pos, Kind kind,
                            Direction direction, Vector3d eye, double reach) {
        if (!inReach(eye, reach, pos)) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        String action = Equipment.of(tool) == Equipment.DRILL ? Equipment.DRILL.id() : tool.getItemId();
        return type != null && MachinePermissions.check(new MachinePermissions.Contact(world, owner.getUuid(),
            x, y, z, direction, kind, action, type, tool, material.getId())) != MachinePermissions.Decision.DENY;
    }

    private boolean approved(World world, PlayerRef owner, Ref<EntityStore> ref, InventoryComponent.Hotbar bar,
                             short slot, GameMode mode, ItemStack tool) {
        if (!ref.equals(ChargeStations.live(world, owner))) return false;
        var store = ref.getStore();
        var look = TargetUtil.getLook(ref, store);
        var eye = look.getPosition();
        if (!EquipmentWork.validRay(eye, look.getDirection())) return false;
        double reach = EquipmentWork.reach(Augmentations.profile(owner)) + FieldTools.reachBonus(tool);
        var hit = FieldRay.aim(world, ref, eye, look.getDirection(), reach);
        var cell = hit.block();
        var face = Direction.of(hit.face());
        if (cell == null || face == null || BlockPos.pack(cell.x, cell.y, cell.z) != contact) return false;
        for (long pos : fixture.spaces()) if (!allowed(world, owner, tool, pos, Kind.BREAK, face.opposite(), eye, reach)) return false;
        for (long pos : fixture.supports()) if (!allowed(world, owner, tool, pos, Kind.USE, face.opposite(), eye, reach)) return false;
        if (!ref.equals(ChargeStations.live(world, owner))) return false;
        var player = store.getComponent(ref, Player.getComponentType());
        return player != null && player.getGameMode() == mode && store.getComponent(ref, InventoryComponent.Hotbar.getComponentType()) == bar
            && bar.getActiveSlot() == slot && tool.equals(bar.getInventory().getItemStack(slot))
            && (!wrench || WrenchPickup.aimed(world, ref, owner, cell)) && same(world, owner);
    }

    boolean recover(World world, PlayerRef owner, Ref<EntityStore> ref, InventoryComponent.Hotbar bar,
                    short slot, GameMode mode, ItemStack held, ItemStack reserved) {
        int x = BlockPos.x(origin), y = BlockPos.y(origin), z = BlockPos.z(origin);
        boolean committed = false;
        try {
            if (!approved(world, owner, ref, bar, slot, mode, reserved)) return false;
            var hit = new DamageBlockEvent(world.getChunkStore(), reserved, new Vector3i(x, y, z), material, 0, 100);
            ref.getStore().invoke(ref, hit);
            if (hit.isCancelled() || !Float.isFinite(hit.getDamage()) || hit.getDamage() < 1
                    || !reserved.equals(hit.getItemInHand()) || hit.getChunkGrid() != world.getChunkStore()
                    || !new Vector3i(x, y, z).equals(hit.getTargetBlock()) || hit.getBlockType() != material
                    || !ref.equals(ChargeStations.live(world, owner)) || !same(world, owner)
                    || !fixture.consult(world, owner, reserved)
                    || !approved(world, owner, ref, bar, slot, mode, reserved)) return false;
            // Exactly one native removal supplies the drop, including any pack-on-break observer.
            BlockBreaking.shatter(world, x, y, z);
            committed = Blocks.type(world, x, y, z) == BlockType.EMPTY;
            return committed;
        } finally {
            if (!committed && reserved != held) Equipment.replace(bar.getInventory(), slot, reserved, held);
        }
    }
}
