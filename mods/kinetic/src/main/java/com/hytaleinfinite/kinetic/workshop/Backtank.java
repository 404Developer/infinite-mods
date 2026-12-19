package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A worn reservoir and the one on the compressor are the same item, down to its name and wear. */
public final class Backtank implements Component<ChunkStore> {
    public static final String COPPER = "Kinetic_Copper_Backtank";
    public static final String ADAMANTITE = "Kinetic_Adamantite_Backtank";
    public static final String RUNE = "Kinetic_Capacity_Rune";
    private static final String CAPACITY = "KineticCapacity";
    private static final String FRACTION = "KineticAirTenths";
    public static final short CHEST = (short) ItemArmorSlot.Chest.getValue();
    private static ComponentType<ChunkStore, Backtank> type;
    public static final BuilderCodec<Backtank> CODEC = BuilderCodec.builder(Backtank.class, Backtank::new)
        .documentation("A backtank connected to an overhead shaft.")
        .append(new KeyedCodec<>("Tank", ItemStack.CODEC), (b, v) -> {
            if (valid(v)) b.tank = v;
        }, b -> b.tank).documentation("The complete wearable reservoir with its air supply.").add().build();

    private ItemStack tank;
    private double progress;

    public static String mounted(String wearable) {
        return switch (wearable) {
            case COPPER -> "Kinetic_Mounted_Copper_Backtank";
            case ADAMANTITE -> "Kinetic_Mounted_Adamantite_Backtank";
            default -> throw new IllegalArgumentException(wearable);
        };
    }

    public static boolean valid(@Nullable ItemStack item) {
        return !ItemStack.isEmpty(item) && item.getQuantity() == 1
            && (COPPER.equals(item.getItemId()) || ADAMANTITE.equals(item.getItemId()));
    }

    /** Tool strokes are charged in tenths. Whole-second breathing and pumping preserve the fractional part. */
    public static int tenths(@Nullable ItemStack tank) {
        if (!valid(tank)) return 0;
        var part = tank.getFromMetadataOrNull(FRACTION, Codec.INTEGER);
        int seconds = Headgear.air(tank);
        return seconds * 10 + (seconds == Headgear.capacity(tank) || part == null ? 0 : Math.clamp(part, 0, 9));
    }

    /** Reserve a complete action or leave the tank alone so the tool can pay with durability. */
    @Nullable public static ItemStack spendFor(@Nullable ItemStack tank, String tool) {
        var settings = KineticSettings.current();
        int cost = switch (tool) {
            case WorkshopKit.GRIP -> settings.gripAirTenths();
            case PotatoCannon.ID -> settings.cannonAirTenths();
            default -> 0;
        };
        return spend(tank, cost);
    }

    @Nullable public static ItemStack spend(@Nullable ItemStack tank, int tenths) {
        if (tenths <= 0 || !valid(tank) || tank.isBroken()) return null;
        int left = tenths(tank) - tenths;
        if (left < 0) return null;
        return Headgear.charged(tank.withMetadata(FRACTION, Codec.INTEGER, left % 10), left / 10);
    }

    static ItemStack clampFraction(ItemStack tank) {
        return tank.getFromMetadataOrNull(FRACTION, Codec.INTEGER) == null
            ? tank : tank.withMetadata(FRACTION, Codec.INTEGER, 0);
    }

    public static int rank(@Nullable ItemStack tank) {
        if (!valid(tank)) return 0;
        var level = tank.getFromMetadataOrNull(CAPACITY, Codec.INTEGER);
        return level == null ? 0 : Math.clamp(level, 0, 3);
    }

    public static final class Use extends BlockInteraction {
        static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Read and edit a backtank and fit Capacity Runes.").build();

        @Override protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            var ref = context.getEntity();
            var player = ref == null ? null : entities.getComponent(ref, PlayerRef.getComponentType());
            if (player == null) return false;
            var target = new Vector3i(block);
            world.execute(() -> use(world, player, target));
            return true;
        }
    }

    public static boolean use(World world, PlayerRef player, Vector3i target) {
        var ref = world.isInThread() ? WorkshopKit.live(world, player) : null;
        if (ref == null || !WorkshopAim.visible(world, ref, target)) return false;
        var stand = at(world, target.x, target.y, target.z);
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (stand == null || stand.tank == null || bar == null || bar.getActiveSlot() < 0
            || bar.getActiveSlot() >= bar.getInventory().getCapacity()) return false;
        var items = bar.getInventory();
        short slot = bar.getActiveSlot();
        var held = items.getItemStack(slot);
        int level = rank(stand.tank);
        if (!ItemStack.isEmpty(held) && RUNE.equals(held.getItemId()) && level < 3) {
            var upgraded = stand.tank.withMetadata(CAPACITY, Codec.INTEGER, level + 1);
            upgraded = Headgear.charged(upgraded, Headgear.air(stand.tank));
            if (ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode() != GameMode.Creative
                && !items.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()) return false;
            stand.tank = upgraded;
            BlockEntities.markChanged(world, target.x, target.y, target.z);
            WorkshopKit.sound(world, "Air_Fill", target.x + .5, target.y + .5, target.z + .5);
        }
        player.sendMessage(Message.translation("kinetic.workshop.airLevel")
            .param("air", Headgear.air(stand.tank)).param("capacity", Headgear.capacity(stand.tank)));
        return true;
    }

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(Backtank.class, "KineticBacktank", CODEC);
        for (String id : List.of(COPPER, ADAMANTITE)) {
            SignalReadings.register(mounted(id), (world, x, y, z, kind) -> {
                var stand = at(world, x, y, z);
                if (kind != Kind.ACTIVITY || stand == null || stand.tank == null) return null;
                return new SignalReadings.Reading(kind, Headgear.air(stand.tank), Headgear.capacity(stand.tank));
            }, Kind.ACTIVITY);
        }
        Inspector.register((world, x, y, z, lines) -> {
            var stand = at(world, x, y, z);
            if (stand != null && stand.tank != null) {
                lines.add("Air · " + Headgear.air(stand.tank) + " / " + Headgear.capacity(stand.tank) + " s");
            }
        });
    }

    static void start(JavaPlugin plugin) {
        var tracker = new BlockTracker(type) {};
        var chunks = plugin.getChunkStoreRegistry();
        chunks.registerSystem(tracker);
        chunks.registerSystem(new ScatterOnBreak<>(type, Backtank::contents) {});
        WorldTicks.register(world -> {
            int rate = Math.max(1, world.getTps());
            int period = Math.max(1, rate / 4);
            if (world.getTick() % period != 0) return;
            for (long pos : tracker.positions(world)) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var stand = at(world, x, y, z);
                if (stand == null || stand.tank == null || Headgear.air(stand.tank) >= Headgear.capacity(stand.tank)) continue;
                if (Fluids.isWater(Fluids.fluid(world, x, y, z))) continue;
                var node = KineticNetworks.of(world).node(x, y, z);
                if (node == null || node.network().status() != KineticNetworks.Status.RUNNING) continue;
                stand.pump(world, x, y, z, node.speed(), (double) period / rate);
            }
        });
    }

    @Nullable public static Backtank at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Nullable public ItemStack item() { return tank; }
    private List<ItemStack> contents() { return tank == null ? List.of() : List.of(tank); }

    static boolean place(WorkshopUse.Hand hand, Vector3i wall) {
        if (!valid(hand.item())) return false;
        return MountedTool.place(hand, wall, mounted(hand.item().getItemId()), false, (world, x, y, z, item) -> {
            var stand = at(world, x, y, z);
            if (stand == null || stand.tank != null) return false;
            stand.tank = item;
            BlockEntities.markChanged(world, x, y, z);
            return true;
        });
    }

    /** Air seconds per real second, with the high-speed compressor coming into its own above 100 RPM. */
    public static double rate(float rpm) {
        if (!Float.isFinite(rpm)) return 0;
        double speed = Math.abs(rpm);
        return speed * (.2 + Math.max(0, speed - 100) * .00122) * (KineticSettings.current().compressorPercent() / 100.0);
    }

    private void pump(World world, int x, int y, int z, float rpm, double elapsed) {
        progress += rate(rpm) * elapsed;
        if (progress < 1) return;
        int seconds = (int) progress;
        progress -= seconds;
        tank = Headgear.charged(tank, Headgear.air(tank) + seconds);
        BlockEntities.markChanged(world, x, y, z);
        if (Headgear.air(tank) == Headgear.capacity(tank)) {
            WorkshopKit.sound(world, "Air_Fill", x + .5, y + .7, z + .5);
        }
    }

    @Override @Nonnull public Backtank clone() {
        var copy = new Backtank();
        copy.tank = tank;
        copy.progress = progress;
        return copy;
    }
}
