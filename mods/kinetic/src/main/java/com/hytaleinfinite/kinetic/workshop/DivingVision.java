package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.protocol.NearFar;
import com.hypixel.hytale.protocol.UpdateType;
import com.hypixel.hytale.protocol.packets.assets.UpdateFluidFX;
import com.hypixel.hytale.server.core.asset.type.fluidfx.config.FluidFX;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Send a private copy to the wearer. The registered fog and movement settings remain the world's defaults. */
public final class DivingVision {
    private record Lens(UUID world, boolean reinforced, FluidFX water, FluidFX lava) {}

    // Follow the connection across world changes, including a helmet removed during travel.
    private static final Map<PlayerRef, Lens> ACTIVE = Collections.synchronizedMap(new WeakHashMap<>());

    private DivingVision() {}

    static void refresh(PlayerRef viewer, UUID world, String helmet) {
        var old = ACTIVE.get(viewer);
        boolean diving = DivingSuit.helmet(helmet);
        if (!diving && old == null) return;
        var assets = FluidFX.getAssetMap();
        var water = assets.getAsset("Water");
        var lava = assets.getAsset("Lava");
        boolean reinforced = DivingSuit.HELMET.equals(helmet);
        if (diving && old != null && old.world.equals(world) && old.reinforced == reinforced
                && old.water == water && old.lava == lava) return;
        var changes = new HashMap<Integer, com.hypixel.hytale.protocol.FluidFX>();
        add(changes, water, diving, false);
        if (reinforced || old != null && old.reinforced) add(changes, lava, reinforced, true);
        if (!changes.isEmpty()) viewer.getPacketHandler().writeNoCache(new UpdateFluidFX(UpdateType.AddOrUpdate, changes));
        if (diving) ACTIVE.put(viewer, new Lens(world, reinforced, water, lava));
        else ACTIVE.remove(viewer);
    }

    private static void add(Map<Integer, com.hypixel.hytale.protocol.FluidFX> changes,
                            FluidFX base, boolean worn, boolean lava) {
        if (base == null) return;
        int index = FluidFX.getAssetMap().getIndex(base.getId());
        if (index < 0) return;
        var packet = base.toPacket().clone();
        if (worn && packet.fogDistance != null) {
            var fog = packet.fogDistance;
            float far = lava ? Math.max(20, fog.far) : fog.far * 6.25f;
            if (Float.isFinite(far) && far > 0) packet.fogDistance = new NearFar(Math.max(0, fog.near), far);
            if (!lava && packet.fogDepthStart > 0) packet.fogDepthStart *= 6.25f;
        }
        changes.put(index, packet);
    }

    public static void shutdown() {
        List<PlayerRef> wearers;
        synchronized (ACTIVE) {
            wearers = List.copyOf(ACTIVE.keySet());
        }
        for (var viewer : wearers) {
            var ref = viewer.getReference();
            if (ref != null && ref.isValid()) refresh(viewer, null, "");
        }
        ACTIVE.clear();
    }
}
