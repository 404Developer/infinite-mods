package com.hytaleinfinite.kinetic.fluid;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.BlockDrops;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.WorldCache;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.function.BooleanSupplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.fluid.KineticTank.CREATIVE;

/** A loose section has a physical reserve. Creative placement copies its liquid
 * selection only. Breaking a source cannot mint a filled container. */
final class CreativeVessel extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
    private static final int CAPACITY = 256_000;
    private static final KeyedCodec<FluidStore> CONTENTS = new KeyedCodec<>("CreativeTankContents", FluidStore.CODEC);
    private static final ScopedValue<Boolean> CHECKING = ScopedValue.newInstance();
    private static final WorldCache<Long2ObjectOpenHashMap<Request>> pending = new WorldCache<>();

    private CreativeVessel() { super(PlaceBlockEvent.class); }

    static void register(JavaPlugin plugin) {
        ItemMetadataValidation.registerCodec(CONTENTS);
        TankExchange.registerReservoir(CREATIVE, CreativeVessel::unpack);
        plugin.getEntityStoreRegistry().registerSystem(new CreativeVessel());
        WorldTicks.register(pending::remove);
    }

    @SuppressWarnings("deprecation")
    @Nullable private static TankExchange.Reservoir unpack(ItemStack shell) {
        if (shell.getQuantity() != 1 || !CREATIVE.equals(shell.getItemId())) return null;
        var data = shell.getMetadata();
        if (data != null && (data.containsKey("KineticTankSection") || data.containsKey("InfiniteFluid"))) return null;
        var saved = shell.getFromMetadataOrNull(CONTENTS);
        if (saved == null && data != null && data.containsKey("CreativeTankContents")) return null;
        var liquid = saved == null ? new FluidStore(CAPACITY) : saved.copy();
        if (liquid.capacity() != CAPACITY || liquid.amount() > 0 && !FluidContainers.supported(liquid.fluid())) return null;
        return new TankExchange.Reservoir(liquid, () -> {
            var display = shell.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            var name = display == null || display.getName() == null ? shell.getItem().getTranslationMessage() : display.getName();
            String text = (liquid.amount() > 0 ? FluidContainers.name(liquid.fluid()) + " · " : "")
                + Format.number(liquid.amount()) + " / " + Format.number(CAPACITY) + " mB";
            return shell.withMetadata(CONTENTS, liquid.copy())
                .withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(name, Message.raw(text)));
        });
    }

    private record Request(PlayerRef actor, short slot, ItemStack stack, String liquid, long tick,
                           long position, PlaceBlockEvent event, BooleanSupplier paid) {
        boolean live(World world) {
            var at = event.getTargetBlock();
            if (tick != world.getTick() || at == null || position != BlockPos.pack(at.x, at.y, at.z)
                    || !stack.equals(event.getItemInHand()) || !paid.getAsBoolean()) return false;
            var ref = actor.getReference();
            if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) return false;
            var user = ref.getStore().getComponent(ref, Player.getComponentType());
            var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
            return user != null && user.getGameMode() == GameMode.Creative
                && bar != null && bar.getActiveSlot() == slot && stack.equals(bar.getActiveItem());
        }
    }

    /** Joining a volume adopts its bottom section. A loaded item needs an isolated
     * destination so that its sample never overwrites a neighbor in either direction. */
    private static boolean isolated(World world, int x, int y, int z) {
        for (var face : Direction.ALL) {
            var type = Blocks.withoutState(Blocks.type(world, x + face.dx, y + face.dy, z + face.dz));
            if (type == null || CREATIVE.equals(type.getId())) return false;
        }
        return true;
    }

    @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }

    @Override
    public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                       @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
        var stack = event.getItemInHand();
        var target = event.getTargetBlock();
        if (event.isCancelled() || target == null || ItemStack.isEmpty(stack) || !CREATIVE.equals(stack.getBlockKey())) return;
        var world = store.getExternalData().getWorld();
        int x = target.x, y = target.y, z = target.z;
        long pos = BlockPos.pack(x, y, z);
        var entries = pending.get(world);
        if (entries != null) entries.remove(pos);
        var user = chunk.getComponent(i, Player.getComponentType());
        var item = unpack(stack.withQuantity(1));
        if (user != null && user.getGameMode() == GameMode.Creative && item != null && !CHECKING.isBound()) {
            if (item.contents().amount() == 0) return;
            var actor = chunk.getComponent(i, PlayerRef.getComponentType());
            var bar = chunk.getComponent(i, InventoryComponent.Hotbar.getComponentType());
            var type = Blocks.type(world, x, y, z);
            if (event.getChunkGrid().isMainChunkGrid() && type == BlockType.EMPTY && isolated(world, x, y, z)
                    && actor != null && bar != null && bar.getActiveSlot() >= 0 && stack.getQuantity() == 1) {
                var request = new Request(actor, bar.getActiveSlot(), stack, item.contents().fluid(),
                    world.getTick(), pos, event, BlockDrops.payment(world, event, actor));
                var contact = new MachinePermissions.Contact(world, actor.getUuid(), x, y, z, Direction.UP,
                    MachinePermissions.Kind.PLACE, CREATIVE, type, stack, request.liquid);
                if (request.live(world) && ScopedValue.where(CHECKING, true).call(() -> MachinePermissions.check(contact))
                        != MachinePermissions.Decision.DENY && request.live(world)
                        && Blocks.type(world, x, y, z) == type && isolated(world, x, y, z)) {
                    pending.computeIfAbsent(world, w -> new Long2ObjectOpenHashMap<>()).put(pos, request);
                    return;
                }
            }
        }
        event.setCancelled(true);
        if (event.getChunkGrid().isMainChunkGrid()) Blocks.resend(world, x, y, z);
    }

    static boolean restore(World world, KineticTank tank, AddReason reason) {
        var entries = pending.get(world);
        var request = entries == null ? null : entries.remove(tank.position);
        if (request == null || reason != AddReason.SPAWN || StorageTransfer.moving(world, tank.position)
                || !request.live(world) || !tank.sample.isEmpty() || tank.selection != 0) return false;
        int x = BlockPos.x(tank.position), y = BlockPos.y(tank.position), z = BlockPos.z(tank.position);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null || !CREATIVE.equals(block.getId()) || !isolated(world, x, y, z)) return false;
        tank.sample = request.liquid;
        return true;
    }
}
