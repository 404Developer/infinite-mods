package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Seven layers ripen into one application of the native fertilizer. The first layer always takes. */
public final class CompostBin implements Component<ChunkStore>, ItemPorts.Station {
    public static final String ID = "Circuitry_Compost_Bin";
    private static final int FULL = 7, READY = 8;
    private static final Set<String> CROPS = Set.of("Aubergine", "Carrot", "Cauliflower", "Chilli", "Corn",
        "Cotton", "Lettuce", "Onion", "Potato", "Pumpkin", "Rice", "Tomato", "Turnip", "Wheat");
    public static final BuilderCodec<CompostBin> CODEC = BuilderCodec.builder(CompostBin.class, CompostBin::new)
        .append(new KeyedCodec<>("Stage", Codec.INTEGER), (b, n) -> b.stage = n >= 0 && n <= READY ? n : 0, b -> b.stage)
        .documentation("Seven layers and a final stage for collection.").add()
        .append(new KeyedCodec<>("Seconds", Codec.DOUBLE), (b, n) -> b.seconds = Double.isFinite(n) ? Math.clamp(n, 0, 1) : 1,
            b -> b.seconds).documentation("Loaded time remaining until the seventh layer matures.").add()
        .afterDecode(b -> { if (b.stage != FULL) b.seconds = 0; }).build();

    private static ComponentType<ChunkStore, CompostBin> type;
    private int stage;
    private double seconds;
    private boolean edited, busy;

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(CompostBin.class, "CircuitryCompostBin", CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryCompostUse", Use.class, Use.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("CircuitryBiomassMeal", BiomassMeal.class, BiomassMeal.CODEC);
        CarriedComponent.register(ID, type);
        ItemLookup.registerComponent(type);
        Inspector.register(CompostBin::inspect);
        SignalReadings.register(ID, (w, x, y, z, kind) -> {
            var bin = at(w, x, y, z);
            return bin == null || kind != SignalReadings.Kind.AUTO && kind != SignalReadings.Kind.PROGRESS ? null
                : new SignalReadings.Reading(SignalReadings.Kind.PROGRESS, bin.stage, READY, bin.stage);
        });
    }

    public static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new JungleFruit());
        var tracker = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(type, CompostBin::contents, true) {});
        WorldTicks.register(world -> {
            for (long pos : tracker.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var bin = at(world, x, y, z);
                if (bin == null || !bin.edited && bin.stage != FULL) continue;
                var section = Blocks.sectionRef(world, x, y, z);
                if (section == null || section.getStore().getComponent(section, ChunkStore.REGISTRY.getNonTickingComponentType()) != null) continue;
                if (bin.stage == FULL && (bin.seconds -= 1.0 / world.getTps()) <= 1e-8) {
                    bin.stage = READY;
                    bin.seconds = 0;
                    bin.edited = true;
                }
                if (bin.edited) {
                    var state = bin.stage == 0 ? Blocks.DEFAULT_STATE : "Stage" + bin.stage;
                    if (!state.equals(Blocks.state(world, x, y, z))) Blocks.setState(world, x, y, z, state);
                    bin.edited = false;
                }
                BlockEntities.markChanged(world, x, y, z);
            }
        });
    }

    @Nullable public static CompostBin at(World world, int x, int y, int z) {
        return BlockEntities.get(type, world, x, y, z);
    }

    public boolean empty() { return stage == 0 && !busy; }
    public int stage() { return stage; }

    public static int chance(@Nullable ItemStack feed) {
        if (ItemStack.isEmpty(feed) || !feed.isValid() || feed.getMetadata() != null && !feed.getMetadata().isEmpty()) return 0;
        String id = feed.getItemId();
        if (id.startsWith("Plant_Seeds_") && CROPS.contains(id.substring("Plant_Seeds_".length()))) return 30;
        if (id.length() > 16 && id.startsWith("Plant_Crop_") && id.endsWith("_Item")
                && CROPS.contains(id.substring("Plant_Crop_".length(), id.length() - "_Item".length()))) return 65;
        return switch (id) {
            case "Circuitry_Packed_Wheat", "Circuitry_Biomass_Block" -> 100;
            case "Plant_Fruit_Mango", "Plant_Fruit_Apple", "Plant_Fruit_Azure", "Plant_Fruit_Berries_Red",
                "Plant_Fruit_Coconut", "Plant_Fruit_Pinkberry", "Plant_Fruit_Spiral", "Plant_Fruit_Windwillow" -> 65;
            case "Circuitry_Biomass" -> 30;
            default -> 0;
        };
    }

    private void add(int chance) {
        if (stage == 0 || ThreadLocalRandom.current().nextInt(100) < chance) {
            if (++stage == FULL) seconds = 1;
            edited = true;
        }
    }

    private static ItemStack dose() { return new ItemStack(FieldMachine.BOOST).withDurability(1); }
    private List<ItemStack> contents() { return stage == READY ? List.of(dose()) : List.of(); }

    @Override public ItemPort port(@Nullable Direction side) { return port(side, () -> true); }
    @Override public ItemPort port(World world, int x, int y, int z, @Nullable Direction side) {
        return port(side, () -> world.isInThread() && at(world, x, y, z) == this);
    }

    @Nullable private ItemPort port(@Nullable Direction side, BooleanSupplier present) {
        if (side != null && side != Direction.UP && side != Direction.DOWN) return null;
        return new ItemPort() {
            @Override public boolean canInsert() { return side != Direction.DOWN; }
            @Override public boolean canExtract() { return side != Direction.UP; }
            @Override public int insert(@Nonnull ItemStack stack, boolean simulate) {
                if (!canInsert() || busy || stage >= FULL || !present.getAsBoolean()) return 0;
                int odds = chance(stack);
                if (odds == 0) return 0;
                if (!simulate) add(odds);
                return 1;
            }
            @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
                if (!canExtract() || max < 1 || busy || stage != READY || !present.getAsBoolean()) return null;
                busy = true;
                try {
                    var product = dose();
                    if (!filter.test(product) || !present.getAsBoolean()) return null;
                    if (!simulate) {
                        stage = 0;
                        edited = true;
                    }
                    return product;
                } finally {
                    busy = false;
                }
            }
        };
    }

    private static void inspect(World world, int x, int y, int z, List<String> lines) {
        var bin = at(world, x, y, z);
        if (bin == null) return;
        lines.add(switch (bin.stage) {
            case READY -> "F with an empty hand or extract below for one dose of fertilizer";
            case FULL -> "Ripening · one second";
            default -> "Compost " + bin.stage + "/7 · F with a crop, seed, fruit, packed wheat or biomass";
        });
        lines.add("Feed above · each layer advances the progress signal · ready at 8");
    }

    public static boolean use(World world, ComponentAccessor<EntityStore> entities, Ref<EntityStore> actor, Vector3i pos) {
        if (!world.isInThread() || !actor.isValid() || actor.getStore().getExternalData().getWorld() != world) return false;
        int x = pos.x, y = pos.y, z = pos.z;
        var bin = at(world, x, y, z);
        var user = entities.getComponent(actor, Player.getComponentType());
        var ref = entities.getComponent(actor, PlayerRef.getComponentType());
        var body = entities.getComponent(actor, TransformComponent.getComponentType());
        var bar = entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        var block = Blocks.type(world, x, y, z);
        if (bin == null || bin.busy || user == null || ref == null || body == null || bar == null || block == null
                || !ID.equals(Blocks.withoutState(block).getId()) || bar.getActiveSlot() < 0
                || !(body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64)) return false;
        var mode = user.getGameMode();
        var hand = bar.getInventory();
        short slot = bar.getActiveSlot();
        var held = hand.getItemStack(slot);
        int odds = chance(held);
        boolean take = ItemStack.isEmpty(held);
        if (take ? bin.stage != READY : bin.stage >= FULL || odds == 0) return false;
        bin.busy = true;
        try {
            var contact = new MachinePermissions.Contact(world, ref.getUuid(), x, y, z, Direction.DOWN,
                MachinePermissions.Kind.USE, ID, block, take ? ItemStack.EMPTY : held, take ? FieldMachine.BOOST : ID);
            if (MachinePermissions.check(contact) == MachinePermissions.Decision.DENY || !actor.isValid()
                    || at(world, x, y, z) != bin || Blocks.type(world, x, y, z) != block
                    || entities.getComponent(actor, Player.getComponentType()) != user
                    || entities.getComponent(actor, PlayerRef.getComponentType()) != ref
                    || entities.getComponent(actor, InventoryComponent.Hotbar.getComponentType()) != bar
                    || bar.getActiveSlot() != slot || bar.getInventory() != hand || user.getGameMode() != mode
                    || entities.getComponent(actor, TransformComponent.getComponentType()) != body
                    || !(body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64)) return false;
            if (take) {
                if (!ItemStack.isEmpty(hand.getItemStack(slot))) return false;
                // A change listener may save or break the bin while this dose enters the hotbar.
                bin.stage = 0;
                if (!hand.setItemStackForSlot(slot, dose(), false).succeeded()) {
                    bin.stage = READY;
                    return false;
                }
                bin.edited = true;
            } else {
                if (!held.equals(hand.getItemStack(slot)) || mode != GameMode.Creative
                        && !hand.removeItemStackFromSlot(slot, held, 1).succeeded()) return false;
                bin.add(odds);
            }
            BlockEntities.markChanged(world, x, y, z);
            return true;
        } finally {
            bin.busy = false;
        }
    }

    public static final class Use extends BlockInteraction {
        public static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Add a layer or gather a single fertilizer dose.").build();
        @Override protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> buffer,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            var bar = buffer.getComponent(context.getEntity(), InventoryComponent.Hotbar.getComponentType());
            if (bar == null || bar.getActiveSlot() < 0 || !use(world, buffer, context.getEntity(), block)) return false;
            context.setHeldItem(bar.getInventory().getItemStack(bar.getActiveSlot()));
            return true;
        }
    }

    @Override public CompostBin clone() {
        var copy = new CompostBin();
        copy.stage = stage;
        copy.seconds = seconds;
        copy.edited = edited;
        return copy;
    }
}
