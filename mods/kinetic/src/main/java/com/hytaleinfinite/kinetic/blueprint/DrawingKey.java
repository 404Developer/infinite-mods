package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A name change is harmless. A different world, site, orientation, pairing or drawing invalidates a saved job. */
final class DrawingKey {
    private DrawingKey() {}

    @Nullable
    static String of(World world, Vector3i at, int turns, int mirror, BlueprintPlan source) {
        var dimension = world.getWorldConfig().getUuid();
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update(ByteBuffer.allocate(32).putLong(dimension.getMostSignificantBits())
                .putLong(dimension.getLeastSignificantBits()).putLong(BlockPos.pack(at.x, at.y, at.z))
                .putInt(turns).putInt(mirror).array());
            return HexFormat.of().formatHex(digest.digest(BlueprintArchive.identity(source.drawing())));
        } catch (IOException | NoSuchAlgorithmException invalid) {
            return null;
        }
    }
}
