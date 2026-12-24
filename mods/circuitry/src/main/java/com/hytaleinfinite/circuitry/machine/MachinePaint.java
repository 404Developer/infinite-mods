package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** One cartridge colours the controller, its mounted modules and a complete attached work perimeter. */
public final class MachinePaint extends BlockInteraction {
    public static final String ID = "Circuitry_Paint";
    private static final BuilderCodec<MachinePaint> CODEC = BuilderCodec
        .builder(MachinePaint.class, MachinePaint::new, SimpleBlockInteraction.CODEC)
        .documentation("Apply one machine paint cartridge.").build();

    public static void setup(JavaPlugin plugin) {
        plugin.getCodecRegistry(Interaction.CODEC).register(ID, MachinePaint.class, CODEC);
        Blocks.registerJoining(id -> id.startsWith("Circuitry_") && (id.endsWith("_Pillar")
            || id.endsWith("_Girder") || id.endsWith("_Pane") || id.endsWith("_Window")));
    }

    @Override
    protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                               @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
        if (ItemStack.isEmpty(held) || !held.getItemId().startsWith(ID + "_")) return false;
        var actor = context.getEntity();
        var body = buffer.getComponent(actor, TransformComponent.getComponentType());
        var player = buffer.getComponent(actor, Player.getComponentType());
        var owner = buffer.getComponent(actor, PlayerRef.getComponentType());
        if (player == null || owner == null || body == null || body.getPosition().distanceSquared(block.x+.5, block.y+.5, block.z+.5) > 64)
            return false;
        long pos = Blocks.origin(world, block.x, block.y, block.z);
        return apply(world, pos, held.getItemId().substring(ID.length() + 1), owner.getUuid(), held, () -> {
            var hand = context.getHeldItemContainer();
            short slot = context.getHeldItemSlot();
            if (hand == null || slot < 0 || slot >= hand.getCapacity() || !held.equals(hand.getItemStack(slot))) return false;
            if (player.getGameMode() == GameMode.Creative) return true;
            if (!hand.removeItemStackFromSlot(slot, held, 1).succeeded()) return false;
            context.setHeldItem(hand.getItemStack(slot));
            return true;
        });
    }

    public static boolean apply(World world, long hit, String finish, BooleanSupplier consume) {
        return apply(world, hit, finish, null, new ItemStack(ID + "_" + finish), consume);
    }

    private static boolean apply(World world, long hit, String finish, @Nullable UUID actor, ItemStack held,
                                 BooleanSupplier consume) {
        if (!world.isInThread() || finish.isEmpty()) return false;
        long target = Assemblies.base(world, hit);
        if (!available(world, target, finish)) return false;
        int tx = BlockPos.x(target), ty = BlockPos.y(target), tz = BlockPos.z(target);
        String id = Blocks.withoutState(Blocks.type(world, tx, ty, tz)).getId();
        if (!permitted(world, target, id, actor)) return false;
        var paint = new LongLinkedOpenHashSet();
        var supports = new LongArrayList();
        paint.add(target);
        int start = switch (id) {
            case FieldMachines.BREAKER, FieldMachines.PLACER, FieldMachines.FERTILIZER -> 1;
            case MiningMachines.LASER -> 2;
            default -> 0;
        };
        if (start != 0) {
            var area = WorkArea.find(world, target, FieldMachines.front(world, tx, ty, tz), start, WorkArea.LIMIT);
            if (area.valid()) area.markers(paint::add);
        }
        supports.add(target);
        for (long part : Assemblies.parts(world, target)) supports.add(part);
        for (int i = 0; i < supports.size(); i++) {
            for (Direction face : Direction.ALL) {
                long pos = BlockPos.offset(supports.getLong(i), face);
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var block = Blocks.withoutState(Blocks.type(world, x, y, z));
                var kind = block == null ? null : MachineModule.kind(block.getId());
                if (kind == null || MachineModule.outward(world, x, y, z) != face || !available(world, pos, finish)
                        || !paint.add(pos)) continue;
                if (UpgradeRack.extendsRack(kind) && supports.size() < 128) supports.add(pos);
            }
        }
        // A veto on a remote corner or fitting cancels the whole application before spending paint.
        var before = new BlockType[paint.size()];
        int index = 0;
        for (long pos : paint) {
            before[index++] = Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        }
        index = 0;
        for (long pos : paint) {
            int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
            var block = before[index++];
            if (block == null || block != Blocks.type(world, x, y, z) || !available(world, pos, finish)
                    || MachinePermissions.check(new MachinePermissions.Contact(world, actor, x, y, z, Direction.DOWN,
                        MachinePermissions.Kind.USE, ID, block, held, finish)) == MachinePermissions.Decision.DENY) return false;
        }
        // A later claim hook can move a marker, replace the controller or change its owner.
        if (Assemblies.base(world, hit) != target || !permitted(world, target, id, actor)) return false;
        index = 0;
        for (long pos : paint) {
            if (Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)) != before[index++]) return false;
        }
        paint.removeIf((long pos) -> finish.equals(Blocks.finish(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))));
        if (paint.isEmpty() || !consume.getAsBoolean()) return false;
        for (long pos : paint) {
            if (!Blocks.setFinish(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), finish)) return false;
        }
        return true;
    }

    private static boolean permitted(World world, long target, String id, @Nullable UUID actor) {
        if (IndustrialDoors.DOOR.equals(id) && !IndustrialDoors.canPaint(world, target, actor)) return false;
        int x = BlockPos.x(target), y = BlockPos.y(target), z = BlockPos.z(target);
        var soul = SoulMachines.at(world, x, y, z);
        var arcane = ArcaneMachines.at(world, x, y, z);
        return (soul == null || !soul.owned() || soul.owner(actor)) && (arcane == null || !arcane.owned() || arcane.owner(actor));
    }

    private static boolean available(World world, long pos, String finish) {
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var type = Blocks.type(world, x, y, z);
        return type != null && type.getBlockForState(Blocks.finished(Blocks.state(world, x, y, z), finish)) != null;
    }
}
