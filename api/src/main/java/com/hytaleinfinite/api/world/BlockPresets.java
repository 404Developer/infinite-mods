package com.hytaleinfinite.api.world;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import java.util.Map;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** An optional module can describe the user settings of an item-backed block. Never include
 * contents, live progress, authority, network identity or links to absolute positions. */
public final class BlockPresets {
    private BlockPresets() {}
    private static final Map<String, Profile> PROFILES = Registrations.table();

    public interface Profile {
        @Nullable String capture(World world, Vector3i at);
        boolean valid(String settings);
        default String orient(String settings, int turns, int reflection) { return settings; }
        boolean apply(World world, Vector3i at, String settings);
    }

    public static void register(String id, Profile profile) {
        PROFILES.put(id, profile);
        Registrations.undo(() -> PROFILES.remove(id, profile));
    }
    @Nullable public static Profile forItem(String id) { return PROFILES.get(id); }
}
