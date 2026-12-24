package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The two expandable batteries share one physical slot and one saved routing choice. */
abstract class BatterySocketPage extends EnergyScreen<Battery> {
    static final String MODE = "SocketMode";
    private final String id;
    private long shown;
    private long[] parts;
    private boolean editing;

    BatterySocketPage(PlayerRef player, World world, Vector3i pos, Battery battery, String id, int digits) {
        super(player, world, pos, id, digits, (w, x, y, z) -> Batteries.at(w, x, y, z) == battery ? battery : null);
        this.id = id;
    }

    abstract boolean socketVisible();

    @Override @Nonnull protected List<Slot> slots() {
        return block().expandable() ? List.of(new Slot("Socket", block().socket(), (short) 0, block()::takes)) : List.of();
    }

    @Override protected boolean requiresCurrentView(@Nonnull String button) {
        return MODE.equals(button) || super.requiresCurrentView(button);
    }

    @Override protected void show(@Nonnull View view) {
        super.show(view);
        if (!block().expandable()) return;
        view.visible("#SocketMode", true);
        shown = block().socketVersion();
        parts = Assemblies.parts(world, BlockPos.pack(x, y, z));
        view.text("#SocketMode #Caption", words(block().buffer() ? "battery.buffer" : "battery.service"));
    }

    @Nullable private Ref<EntityStore> viewer() {
        if (!socketVisible() || !stillViewing() || !isThere() || shown != block().socketVersion()
                || parts != Assemblies.parts(world, BlockPos.pack(x, y, z))) return null;
        for (long pos : parts) {
            if (!Blocks.state(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)).startsWith(Assembly.BUILT)) return null;
        }
        var actor = ChargeStations.live(world, playerRef);
        var body = actor == null ? null : actor.getStore().getComponent(actor, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 18 * 18 ? actor : null;
    }

    @Override protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        return editing || viewer() == null;
    }

    final void changeSocket() {
        var actor = viewer();
        var battery = block();
        if (editing || actor == null || !battery.socket().isEmpty()) return;
        var revision = shown;
        var before = parts;
        editing = true;
        try {
            if (FieldImpact.use(world, BlockPos.pack(x, y, z), playerRef.getUuid(), id, MODE)
                    && actor.equals(viewer()) && before == parts && battery == block()
                    && battery.changeSocket(revision)) BlockEntities.markChanged(world, x, y, z);
        } finally {
            editing = false;
        }
    }
}
