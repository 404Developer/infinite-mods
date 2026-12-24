package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import org.bson.BsonDocument;
import org.bson.BsonString;

/** The first visitor creates a persistent world. Never adopt or replace a server world of the same name. */
enum RiftRealm {
    THERMAL("Circuitry_Thermal", "Volcanic Reach", "Zone4_Volcanic1", "04d41f45-3df1-4743-ad21-249a9d5971e7"),
    ASTRAL("Circuitry_Astral", "Star Heights", "Zone1_Stonecrest", "6916d71f-7b81-46bf-93a8-6f68c6b5754c");

    final String title;
    final UUID id;
    private final String folder, structure;
    private CompletableFuture<World> loading;

    RiftRealm(String folder, String title, String structure, String uuid) {
        this.folder = folder;
        this.title = title;
        this.structure = structure;
        id = UUID.fromString(uuid);
    }

    static RiftRealm destination(boolean astral) { return astral ? ASTRAL : THERMAL; }

    /** Freight may use an existing, matching realm. It must never initiate a world load. */
    @Nullable World loaded() {
        var world = Universe.get().getWorld(id);
        return world != null && world.isAlive() && folder.equals(world.getName()) ? world : null;
    }

    @Nullable static RiftRealm here(World world) {
        var id = world.getWorldConfig().getUuid();
        return THERMAL.id.equals(id) ? THERMAL : ASTRAL.id.equals(id) ? ASTRAL : null;
    }

    synchronized CompletableFuture<World> enter(long seed) {
        if (loading != null) return loading;
        var request = resolve(id, folder, this, seed);
        loading = request;
        request.whenComplete((world, error) -> {
            synchronized (this) {
                if (loading == request) loading = null;
            }
        });
        return request;
    }

    static CompletableFuture<World> home(UUID id, String name) {
        return resolve(id, name, null, 0);
    }

    private static CompletableFuture<World> resolve(UUID id, String name, @Nullable RiftRealm create, long seed) {
        var universe = Universe.get();
        var active = universe.getWorld(id);
        if (active != null) return CompletableFuture.completedFuture(create == null || name.equals(active.getName()) ? active : null);
        return CompletableFuture.completedFuture(name).thenComposeAsync(folder -> {
            if (HytaleServer.get().isShuttingDown()) return CompletableFuture.completedFuture(null);
            var path = universe.validateWorldPath(folder);
            if (!path.getParent().equals(universe.getWorldsPath()) || Files.isSymbolicLink(path)
                    || universe.getWorld(folder) != null) return CompletableFuture.completedFuture(null);
            boolean fresh = Files.notExists(path, LinkOption.NOFOLLOW_LINKS);
            if (fresh ? create == null : !universe.isWorldLoadable(folder)) return CompletableFuture.completedFuture(null);
            return universe.getWorldConfigProvider().load(path, folder).thenCompose(config -> {
                if (HytaleServer.get().isShuttingDown()) return CompletableFuture.completedFuture(null);
                if (universe.getWorld(folder) != null) return CompletableFuture.completedFuture(universe.getWorld(id));
                if (!fresh) {
                    if (!id.equals(config.getUuid()) || config.isDeleteOnRemove() || config.isDeleteOnUniverseStart())
                        return CompletableFuture.completedFuture(null);
                    return universe.loadWorld(folder);
                }
                var generator = IWorldGenProvider.CODEC.decode(new BsonDocument("Type", new BsonString("HytaleGenerator"))
                    .append("WorldStructure", new BsonString(create.structure)), new ExtraInfo());
                if (generator == null) return CompletableFuture.completedFuture(null);
                config.setWorldGenProvider(generator);
                config.setUuid(id);
                config.setSeed(seed ^ id.getLeastSignificantBits());
                config.setDisplayName(create.title);
                config.setPvpEnabled(false);
                config.setGameMode(GameMode.Adventure);
                config.markChanged();
                return universe.makeWorld(folder, path, config);
            });
        }).thenApply(world -> world != null && id.equals(world.getWorldConfig().getUuid()) ? world : null);
    }
}
