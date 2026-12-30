package com.hytaleinfinite.api.energy;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.FluidPorts;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.side.BlockSides;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StorageTransfer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import org.bson.BsonDocument;

/** One machine detached from a world. Its block's plugin owns the component type and the recipe
 * logic. Its private slots never become part of the carrier's shared inventory. */
public final class CarriedPower {
    public interface Device extends Component<ChunkStore>, EnergyStorage {
        /** Called once per loaded tick. Only local connections and the passed signal are available. */
        boolean advance(float seconds, boolean powered);
        default List<ItemStack> contents() { return List.of(); }

        /** Empty the old buffers after a detached copy has been verified.
         * A device without this capability must remain completely unchanged. */
        default boolean releaseForTransfer() { return false; }
    }

    private record Definition<T extends Component<ChunkStore>>(ComponentType<ChunkStore, T> type, Codec<T> codec) {
        @SuppressWarnings("unchecked")
        private T typed(Component<ChunkStore> component) { return (T) component; }

        private BsonDocument save(Component<ChunkStore> component) {
            return codec.encode(typed(component), new ExtraInfo()).asDocument();
        }

        private boolean restore(World world, long pos, Component<ChunkStore> component) {
            return CarriedComponent.restore(world, pos, type, typed(component), RotationTuple.NONE, null);
        }
    }

    private static final Map<String, Definition<?>> TYPES = new HashMap<>();

    /** Register a machine for ordinary block motion and for detached travel. */
    public static <T extends Device> void register(String id, ComponentType<ChunkStore, T> type, Codec<T> codec) {
        bind(id, type, codec);
    }

    public static void registerCable(String id) {
        bind(id, EnergyCable.getComponentType(), EnergyCable.CODEC);
    }

    private static <T extends Component<ChunkStore>> void bind(String id, ComponentType<ChunkStore, T> type, Codec<T> codec) {
        CarriedComponent.register(id, type);
        TYPES.put(id, new Definition<>(type, codec));
    }

    public static boolean handles(String block) { return TYPES.containsKey(block); }

    public static final BuilderCodec<CarriedPower> CODEC = BuilderCodec.builder(CarriedPower.class, CarriedPower::new)
        .append(new KeyedCodec<>("Block", Codec.STRING), (p, id) -> p.id = id, p -> p.id)
        .documentation("Base block identifying the registered device.").add()
        .append(new KeyedCodec<>("Device", Codec.BSON_DOCUMENT), (p, v) -> p.saved = v, CarriedPower::save)
        .documentation("Device settings, working inventory, stored energy and progress.").add()
        .append(new KeyedCodec<>("Sides", BlockSides.CODEC), (p, v) -> p.sides = v, p -> p.sides)
        .documentation("Local port directions before turning the body.").add()
        .build();

    private String id = "";
    private BsonDocument saved;
    private Component<ChunkStore> component;
    @Nullable private BlockSides sides;

    private CarriedPower() {}

    @Nullable public static CarriedPower capture(World world, long pos, String id) {
        var definition = TYPES.get(id);
        if (definition == null || !world.isInThread()) return null;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var block = Blocks.withoutState(Blocks.type(world, x, y, z));
        if (block == null || !id.equals(block.getId()) || !Assemblies.isReady(world, x, y, z)) return null;
        var machine = BlockEntities.get(definition.type, world, x, y, z);
        if (machine == null) return null;
        var ports = BlockSides.getComponentType();
        var sides = BlockEntities.get(ports, world, x, y, z);
        if (sides == null && Blocks.template(block, ports) != null) return null;
        var power = new CarriedPower();
        power.id = id;
        power.component = machine.clone();
        power.sides = sides == null ? null : (BlockSides) sides.clone();
        return power;
    }

    private BsonDocument save() {
        return component == null ? saved : TYPES.get(id).save(component);
    }

    public boolean matches(String block) {
        if (!id.equals(block)) return false;
        if (component == null && saved != null && handles(id)) {
            component = TYPES.get(id).codec.decode(saved, new ExtraInfo());
            if (component != null) saved = null;
        }
        return component instanceof Device || component instanceof EnergyCable;
    }

    /** Bare cables or one self-contained machine with an optional port panel.
     * Do not detach a controller while leaving parts of its assembly behind. */
    public static boolean singleBlock(BlockType raw) {
        var base = Blocks.withoutState(raw);
        if (base == null) return false;
        var def = TYPES.get(base.getId());
        var holder = base.getBlockEntity();
        if (def == null || holder == null || holder.getComponent(def.type) == null) return false;
        int count = holder.getComponent(BlockSides.getComponentType()) == null ? 1 : 2;
        return holder.getArchetype().count() == count;
    }

    public boolean matchesSingle(BlockType raw) {
        var block = Blocks.withoutState(raw);
        return singleBlock(block) && matches(block.getId())
            && (sides != null) == (Blocks.template(block, BlockSides.getComponentType()) != null);
    }

    public List<ItemStack> contents() {
        var device = device();
        return device == null ? List.of() : device.contents();
    }

    /** A retained energy port or slot view must not be able to withdraw from
     * a detached device. Recheck the whole snapshot before touching anything. */
    public boolean lift(World world, long pos) {
        if (!world.isInThread() || !StorageTransfer.moving(world, pos)) return false;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        if (!matchesSingle(Blocks.type(world, x, y, z))) return false;
        var live = capture(world, pos, id);
        if (live == null || !CODEC.encode(live, new ExtraInfo()).equals(CODEC.encode(this, new ExtraInfo()))) return false;
        var installed = BlockEntities.get(TYPES.get(id).type, world, x, y, z);
        if (installed instanceof Device d) return d.releaseForTransfer();
        if (installed instanceof EnergyCable cable) {
            cable.hold(0);
            return true;
        }
        return false;
    }

    public CarriedPower copy() {
        var copy = new CarriedPower();
        copy.id = id;
        copy.saved = saved == null ? null : saved.clone();
        copy.component = component == null ? null : component.clone();
        copy.sides = sides == null ? null : (BlockSides) sides.clone();
        return copy;
    }

    public boolean restore(World world, long pos) {
        var base = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        if (base == null || !matches(base.getId()) || !TYPES.get(id).restore(world, pos, component)) return false;
        boolean installed = sides == null || CarriedComponent.restore(world, pos, BlockSides.getComponentType(), sides, RotationTuple.NONE, null);
        EnergyNetworks.of(world).restored(pos);
        return installed;
    }

    boolean sameCable(CarriedPower other) { return id.equals(other.id) && other.cable() != null; }

    @Nullable Device device() { return component instanceof Device value ? value : null; }
    @Nullable EnergyCable cable() { return component instanceof EnergyCable value ? value : null; }

    SideMode side(Direction local) { return sides == null ? SideMode.BOTH : sides.energy(local); }

    @Nullable public ItemPort items(Direction local) {
        return component instanceof ItemPorts item ? item.port(local) : null;
    }

    @Nullable public FluidPort fluid(Direction local) {
        return component instanceof FluidPorts liquid ? liquid.fluidPort(local) : null;
    }

    public void drops(ItemStack shell, List<ItemStack> into) {
        var device = device();
        if (device == null) into.add(shell);
        else {
            into.add(ItemEnergy.with(shell, device.getAmount(), device.getCapacity()));
            into.addAll(device.contents());
        }
    }
}
