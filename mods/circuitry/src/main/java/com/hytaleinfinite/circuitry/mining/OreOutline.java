package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;

/** A private silhouette on the eye ray, readable even when rock covers the target. */
public final class OreOutline {
    private OreOutline() {}

    public static void draw(PlayerRef player, Vector3d eye, int left, int right, int y, int z, float seconds) {
        var delta = new Vector3d((left + right + 1) * .5, y + .5, z + .5).sub(eye);
        float distance = (float) delta.length();
        float scale = .34f / Math.max(distance, .34f);
        var center = delta.mul(scale).add(eye);
        var matrix = new Matrix4f().translation((float) center.x, (float) center.y, (float) center.z)
            .scale(scale * (right - left + 1), scale, scale).get(new float[16]);
        player.getPacketHandler().writeNoCache(new DisplayDebug(DebugShape.Cube, matrix,
            new Vector3f(.08f, .96f, 1f), seconds, (byte) DebugUtils.FLAG_NO_SOLID, null, 1f, null));
    }
}
