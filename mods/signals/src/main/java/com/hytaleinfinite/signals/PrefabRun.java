package com.hytaleinfinite.signals;

import com.hypixel.hytale.builtin.buildertools.prefabeditor.saving.PrefabSaver;
import com.hypixel.hytale.builtin.buildertools.prefabeditor.saving.PrefabSaverSettings;
import com.hypixel.hytale.math.Axis;
import com.hypixel.hytale.server.core.console.ConsoleSender;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.prefab.selection.standard.BlockSelection;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Saves or loads one build with the game's own prefab files, in the server's prefab folder. */
final class PrefabRun {
    /** Folders are fine. Dots aren't, so a name can't lead out of the folder. */
    static final Pattern NAME = Pattern.compile("[A-Za-z0-9_-]{1,40}(/[A-Za-z0-9_-]{1,40}){0,4}");

    private PrefabRun() {}

    static Path file(String name) { return PrefabStore.get().getServerPrefabsPath().resolve(name + ".prefab.json"); }

    static void start(World world, long pos, SignalOperator op, CommandRun.Done done) {
        if (!NAME.matcher(op.text).matches()) {
            done.done(false, "No name set");
            return;
        }
        var low = new Vector3i(x(pos) + op.offset[0], y(pos) + op.offset[1], z(pos) + op.offset[2]);
        var file = file(op.text);
        try {
            if (op.load) load(world, pos, op, low, file, done);
            else save(world, pos, op, low, file, done);
        } catch (RuntimeException | LinkageError failure) {
            // Without the game's builder tools there is nothing to save with.
            done.done(false, "The game can't do that now");
        }
    }

    private static void save(World world, long pos, SignalOperator op, Vector3i low, Path file, CommandRun.Done done) {
        var high = new Vector3i(low).add(op.size[0] - 1, op.size[1] - 1, op.size[2] - 1);
        String problem = problem(world, pos, low, high);
        if (problem != null) {
            done.done(false, problem);
            return;
        }
        var settings = new PrefabSaverSettings();
        settings.setRelativize(true);
        settings.setOverwriteExisting(true);
        settings.setBlocks(true);
        // Air too, so that loading it clears whatever has been built there since.
        settings.setEmpty(true);
        settings.setEntities(false);
        PrefabSaver.savePrefab(ConsoleSender.INSTANCE, world, file, new Vector3i(low), new Vector3i(low), high, new Vector3i(low), new Vector3i(), settings)
            .whenComplete((path, failure) -> world.execute(() ->
                done.done(failure == null && path != null, failure == null && path != null ? "Saved " + op.text : "Couldn't save " + op.text)));
    }

    private static void load(World world, long pos, SignalOperator op, Vector3i low, Path file, CommandRun.Done done) {
        String name = op.text;
        int turn = op.turn;
        CompletableFuture.supplyAsync(() -> {
            if (!Files.isRegularFile(file)) return null;
            var build = PrefabStore.get().getPrefab(file);
            return turn == 0 ? build.cloneSelection() : build.rotate(Axis.Y, 90 * turn);
        }).whenComplete((build, failure) -> world.execute(() -> {
            if (failure != null || build == null) {
                done.done(false, failure == null ? "No build called " + name : "Couldn't read " + name);
                return;
            }
            var ends = ends(build);
            if (ends == null) {
                done.done(false, name + " is empty");
                return;
            }
            var high = new Vector3i(low).add(ends[1]).sub(ends[0]);
            String problem = high.x - low.x >= SignalOperator.SIZE || high.y - low.y >= SignalOperator.SIZE || high.z - low.z >= SignalOperator.SIZE
                ? name + " is too big" : problem(world, pos, low, high);
            if (problem != null) {
                done.done(false, problem);
                return;
            }
            // Whatever way it's turned, its lowest corner goes to the place that was set.
            build.relativizeInPlace(ends[0].x, ends[0].y, ends[0].z);
            build.placeNoReturn(world, low, world.getEntityStore().getStore());
            done.done(true, "Loaded " + name);
        }));
    }

    private static Vector3i[] ends(BlockSelection build) {
        var low = new Vector3i(Integer.MAX_VALUE);
        var high = new Vector3i(Integer.MIN_VALUE);
        build.forEachBlock((x, y, z, block) -> {
            low.min(new Vector3i(x, y, z));
            high.max(new Vector3i(x, y, z));
        });
        return low.x > high.x ? null : new Vector3i[] {low, high};
    }

    private static String problem(World world, long pos, Vector3i low, Vector3i high) {
        if (x(pos) >= low.x && x(pos) <= high.x && y(pos) >= low.y && y(pos) <= high.y && z(pos) >= low.z && z(pos) <= high.z) {
            return "The relay is inside its own area";
        }
        for (int x = low.x; ; x = Math.min(high.x, x + 32)) {
            for (int y = low.y; ; y = Math.min(high.y, y + 32)) {
                for (int z = low.z; ; z = Math.min(high.z, z + 32)) {
                    if (Blocks.sectionRef(world, x, y, z) == null) return "Part of the area isn't loaded";
                    if (z == high.z) break;
                }
                if (y == high.y) break;
            }
            if (x == high.x) break;
        }
        return null;
    }
}
