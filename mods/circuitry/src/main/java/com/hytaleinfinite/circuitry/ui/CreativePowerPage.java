package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.side.SideMode;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.CreativePower;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Creative controls use the same charging and history panel as an expandable battery. */
public final class CreativePowerPage extends EnergyScreen<EnergyStorage> {
    private final CreativePower source;
    private boolean fine, editing;
    private long shown;

    // The finder checks the live creative actor, world, permission and source together.
    @Override protected boolean permitInput() { return true; }

    private CreativePowerPage(PlayerRef player, World world, Vector3i at, CreativePower source) {
        super(player, world, at, Batteries.HIGH_CAPACITY, 7, (w, x, y, z) -> {
            var ref = ChargeStations.live(w, player);
            if (ref == null || !CreativePower.enabled(w)
                    || !CreativePower.allowed(w, x, y, z, Direction.DOWN, player.getUuid())
                    || CreativePower.at(w, x, y, z) != source || !ref.equals(ChargeStations.live(w, player))
                    || !CreativePower.enabled(w)) return null;
            var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
            return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 18 * 18
                ? EnergyLookup.find(w, x, y, z, null) : null;
        });
        this.source = source;
    }

    @Nullable public static CreativePowerPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, CreativePower::at, (world, at) -> {
            var page = new CreativePowerPage(player, world, at, CreativePower.at(world, at.x, at.y, at.z));
            return page.isThere() ? page : null;
        });
    }

    @Override @Nonnull protected List<Slot> slots() {
        return List.of(new Slot("Socket", source.socket(), (short) 0, source::accepts));
    }

    @Override @Nonnull protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.addAll(List.of("OpenHistory", "LimitDown", "LimitUp", "LimitMode", "SocketMode"));
        return buttons;
    }

    @Override protected void changeSide(Direction side) {
        source.nextSide(world, x, y, z, side, playerRef.getUuid());
    }

    @Override protected SideMode sideMode(Direction side) { return source.mode(side); }

    @Override protected boolean requiresCurrentView(@Nonnull String button) {
        return "SocketMode".equals(button) || super.requiresCurrentView(button);
    }

    @Override protected boolean sampleClick(@Nullable Slot slot, @Nullable ItemStack carried) {
        return editing || shown != source.socketVersion();
    }

    private void changeSocket() {
        long expected = shown;
        var ref = ChargeStations.live(world, playerRef);
        if (editing || ref == null || !stillViewing() || expected != source.socketVersion() || !source.socket().isEmpty()) return;
        editing = true;
        try {
            if (FieldImpact.use(world, BlockPos.pack(x, y, z), playerRef.getUuid(), CreativePower.BLOCK, "SocketMode")
                    && isThere() && stillViewing() && ref.equals(ChargeStations.live(world, playerRef))
                    && source.changeSocket(expected)) BlockEntities.markChanged(world, x, y, z);
        } finally {
            editing = false;
        }
    }

    @Override protected void click(@Nonnull String button) {
        if (!isThere()) return;
        switch (button) {
            case "OpenHistory" -> {
                var at = new Vector3i(x, y, z);
                HistoryPage.open(playerRef, world, at, "creative", source::history, this::isThere, () -> {
                    var page = new CreativePowerPage(playerRef, world, at, source);
                    page.fine = fine;
                    return page;
                });
            }
            case "SocketMode" -> changeSocket();
            case "LimitMode" -> fine = !fine;
            case "LimitDown", "LimitUp" -> {
                source.setOutputLimit(ExportSteps.next(source.outputLimit(), Long.MAX_VALUE, true, fine, "LimitUp".equals(button)));
                BlockEntities.markChanged(world, x, y, z);
            }
            default -> super.click(button);
        }
    }

    @Override protected void show(@Nonnull View view) {
        super.show(view);
        shown = source.socketVersion();
        view.visible("#SocketMode", true);
        view.text("#SocketMode #Caption", words(source.buffer() ? "battery.buffer" : "battery.service"));
        view.text("#PanelTitle", words("creative.title"));
        view.text("#SideHint", words("creative.sides"));
        view.visible("#Digits", false);
        view.visible("#Exact", true);
        view.text("#Exact", words("creative.infinite"));
        view.text("#Capacity", words("creative.noReserve"));
    }

    @Override protected void showLive(@Nonnull View view) {
        showRate(view, "#In", source.inPerTick());
        showRate(view, "#Out", source.outPerTick());
        view.text("#Limit", source.outputLimit() == Long.MAX_VALUE ? words("creative.infinite") : Format.number(source.outputLimit()));
        view.text("#LimitLabel", words(fine ? "battery.fine" : "battery.quick"));
        showLit(view, "#Cell", Batteries.CELLS, Batteries.CELLS);
    }
}
