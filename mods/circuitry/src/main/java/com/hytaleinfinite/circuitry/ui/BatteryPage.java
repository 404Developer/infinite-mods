package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Both batteries use the same interaction. The screen shows the energy the battery holds,
 * how fast that goes in and out, and what each of its sides does.
 */
public final class BatteryPage extends EnergyScreen<Battery> {
    public static final String ID = "Circuitry_Battery";

    private BatteryPage(PlayerRef player, World world, Vector3i block, boolean large) {
        super(player, world, block, large ? Batteries.HIGH_CAPACITY : ID, large ? 7 : 6, Batteries::at);
    }

    /** The screen for the block a player used, or null (and nothing opens) if it's no battery. */
    @Nullable
    public static BatteryPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, Batteries::at, (world, pos) -> {
            var type = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
            return new BatteryPage(player, world, pos, type != null && Batteries.HIGH_CAPACITY.equals(type.getId()));
        });
    }

    @Override
    protected void show(@Nonnull View view) {
        super.show(view);
        showRate(view, "#In", block().inPerTick());
        showRate(view, "#Out", block().outPerTick());
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        Battery battery = block();
        showLit(view, "#Cell", Batteries.CELLS, Batteries.cells(battery.getAmount(), battery.getCapacity()));
    }
}
