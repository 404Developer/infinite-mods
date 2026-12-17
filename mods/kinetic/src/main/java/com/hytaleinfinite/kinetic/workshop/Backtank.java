package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.signal.SignalReadings.Kind;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A worn reservoir and the one on the compressor are the same item, down to its name and wear. */
public final class Backtank implements Component<ChunkStore> {
    public static final String COPPER = "Kinetic_Copper_Backtank";
    public static final String ADAMANTITE = "Kinetic_Adamantite_Backtank";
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
        return speed * (.2 + Math.max(0, speed - 100) * .00122);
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
