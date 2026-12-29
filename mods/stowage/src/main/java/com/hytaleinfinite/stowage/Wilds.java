package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockEntities;
import java.io.IOException;

/** Wiring for optional wilderness equipment and per-player pack management. */
public final class Wilds {
    private Wilds() {}

    /** Read-only diagnosis. A sleeping host must match its mat and a carrier must decode its actual saved holder. */
    public static boolean intact(World world, int x, int y, int z, boolean deployed, String resident) {
        if (!world.isInThread()) return false;
        var placed = BlockEntities.get(PlacedPack.type, world, x, y, z);
        long p = com.hytaleinfinite.api.world.BlockPos.pack(x,y,z);
        if (placed == null || !placed.live(world, p, null, null)) return false;
        var bag = Pack.read(placed.slot().get());
        var roll = WildsMark.on(bag, Fitting.BEDROLL);
        if (bag == null || deployed != (roll != null)) return false;
        if (roll != null && !WildsCamp.attached(world, roll, p)) return false;
        var mark = WildsMark.on(bag, Fitting.CARRIER);
        if (mark == null) return resident == null;
        if (!mark.occupant().equals(resident) || !mark.world().equals(world.getWorldConfig().getUuid())
                || world.getEntityStore().getRefFromUUID(mark.serial()) != null) return false;
        try {
            var data = WildsArchive.read(mark.serial());
            return data != null && !data.containsKey("Claimed") && !data.containsKey("Released")
                && mark.token().equals(data.getString("Receipt").getValue())
                && WildsArchive.unpack(mark, data.getDocument("Entity")) != null;
        } catch (IOException | RuntimeException bad) { return false; }
    }

    static boolean operator(PlayerRef player) { return player.hasPermission("stowage.wilds.recover", false); }

    static void register(StowagePlugin plugin) {
        ItemMetadataValidation.registerCodec(WildsMark.DATA);
        WildsLoad.register(plugin);
        WildsLoot.register(plugin);
        WildsArchive.open(plugin.getDataDirectory().resolve("Carriers"));
        WildsPlans.type = plugin.getEntityStoreRegistry().registerComponent(WildsPlans.class, "StowagePlans", WildsPlans.CODEC);
        WildsCamp.type = plugin.getChunkStoreRegistry().registerComponent(WildsCamp.class, "StowageCamp", WildsCamp.CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register("StowageCampSleep", WildsCamp.Use.class, WildsCamp.Use.CODEC);
    }
}
