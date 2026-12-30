package com.hytaleinfinite.selftest;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.protocol.PacketRegistry;
import com.hypixel.hytale.protocol.ToClientPacket;
import com.hypixel.hytale.protocol.packets.assets.UpdateBlockTypes;
import com.hypixel.hytale.protocol.packets.assets.UpdateItems;
import com.hypixel.hytale.protocol.packets.assets.UpdateRecipes;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.HytaleAssetStore;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.lang.foreign.Arena;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Exercise the server's actual asset encoders and decoders, including the packets skipped by PretendPlayer. */
public final class StowageLogin extends JavaPlugin {
    private boolean started;
    private volatile int simulationSteps;
    private final Set<String> items = new HashSet<>();
    private final AppearanceAssets colours = new AppearanceAssets();
    private int checks, packets, blocks, recipes;
    private long bytes;

    public StowageLogin(JavaPluginInit init) { super(init); }

    @Override protected void start() {
        WorldTicks.register(world -> {
            if (!world.getName().equals("default") || !HytaleServer.get().isBooted()) return;
            if (!world.isTicking()) simulationSteps++;
            if (started) return;
            started = true;
            // Root interactions may populate the asset registry lazily. The world tick holds
            // a read lock, so serialise on a separate thread as the login handler does.
            Thread.ofVirtual().name("Stowage login test").start(() -> verify(world));
        });
    }

    private void verify(World world) {
        try {
            var assets = BlockType.getAssetMap();
            BlockCatalogue.verify(assets.getAsset("Lattice_Glass_Cable") != null, this::check, this::log);
            for (var store : AssetRegistry.getStoreMap().values()) {
                if (store instanceof HytaleAssetStore<?, ?, ?> game) game.sendAssets(batch -> {
                    for (var packet : batch) roundTrip(packet);
                });
            }
            check(blocks == assets.getAssetMap().size(), "Block catalogue incomplete");
            check(items.size() == 216, "Missing Stowage items, got " + items.size());
            check(recipes > 0, "Missing recipes");
            colours.verify(this::check);
            log("Asset round trip: " + packets + " packets, " + bytes + " bytes, " + blocks
                + " blocks, " + items.size() + " Stowage items and " + recipes + " recipes in the full catalogue");
            new HubMenuTests(world, this::check).verify();
            check(simulationSteps == 0, "No automation steps in a non-ticking hub");
            log("Creative hub sent updated counts, rejected stale input and opened and closed Fittings without a simulation tick");
            log("DONE: all " + checks + " checks passed");
        } catch (Throwable failure) {
            getLogger().atSevere().withCause(failure).log("[SelfTest] Login or Creative hub trial failed");
            log("DONE: checks failed after " + checks);
        } finally {
            HytaleServer.get().shutdownServer();
        }
    }

    private void roundTrip(ToClientPacket packet) {
        var info = PacketRegistry.getToClientPacketById(packet.getId());
        int size = packet.computeSize();
        check(size >= info.fixedBlockSize() && size <= info.maxSize(),
            info.name() + " requires " + size + " bytes, limit " + info.maxSize());
        if (size >= 1_000_000) log(info.name() + " " + size + " of " + info.maxSize() + " bytes");
        // One exact-sized buffer at a time. The engine supplies every size, data type and field.
        try (var arena = Arena.ofConfined()) {
            var buffer = arena.allocate(size);
            check(packet.serialize(buffer, 0) == size, "Encoded size changed for " + info.name());
            var read = info.toObject().deserialize(buffer, 0);
            check(read.getId() == packet.getId() && read.computeSize() == size,
                "Decoded size changed for " + info.name());
            switch (read) {
                case UpdateBlockTypes decoded -> {
                    var source = ((UpdateBlockTypes) packet).blockTypes;
                    check(source.keySet().equals(decoded.blockTypes.keySet()), "Block IDs changed during login");
                    for (var entry : decoded.blockTypes.entrySet()) {
                        var original = source.get(entry.getKey());
                        var block = entry.getValue();
                        colours.block(entry.getKey(), block);
                        if (!Objects.equals(original.name, block.name) || !Objects.equals(original.item, block.item)
                                || !Objects.equals(original.states, block.states))
                            throw new AssertionError("Invalid block appearance " + original.name);
                    }
                    blocks += source.size();
                }
                case UpdateItems decoded -> {
                    check(((UpdateItems) packet).items.keySet().equals(decoded.items.keySet()), "Item IDs changed");
                    decoded.items.forEach(colours::item);
                    for (var id : decoded.items.keySet()) if (id.startsWith("Stowage_")) items.add(id);
                }
                case UpdateRecipes decoded -> {
                    check(((UpdateRecipes) packet).recipes.keySet().equals(decoded.recipes.keySet()), "Recipe IDs changed");
                    decoded.recipes.values().forEach(colours::recipe);
                    recipes += decoded.recipes.size();
                }
                default -> { }
            }
        } catch (RuntimeException error) {
            throw new IllegalStateException("Reading " + info.name(), error);
        }
        packets++;
        bytes += size;
    }

    private void check(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
        checks++;
    }

    private void log(String message) { getLogger().atInfo().log("[SelfTest] %s", message); }
}
