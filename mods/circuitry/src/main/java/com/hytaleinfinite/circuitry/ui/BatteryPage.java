package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.energy.Battery;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Both batteries use the same interaction. The screen shows the energy the battery holds,
 * how fast that goes in and out, and what each of its sides does.
 */
public final class BatteryPage extends BatterySocketPage {
    public static final String ID = "Circuitry_Battery";

    private final boolean portable;
    private boolean fine;

    private BatteryPage(PlayerRef player, World world, Vector3i block, Battery battery, boolean portable) {
        super(player, world, block, battery, portable ? Batteries.HIGH_CAPACITY : ID, portable ? 7 : 6);
        this.portable = portable;
    }

    /** The screen for the block a player used, or null (and nothing opens) if it's no battery. */
    @Nullable
    public static BatteryPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, Batteries::at, (world, pos) -> {
            var type = Blocks.withoutState(Blocks.type(world, pos.x, pos.y, pos.z));
            return new BatteryPage(player, world, pos, Batteries.at(world, pos.x, pos.y, pos.z),
                type != null && Batteries.HIGH_CAPACITY.equals(type.getId()));
        });
    }

    @Override boolean socketVisible() { return portable; }

    @Override @Nonnull
    protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.add("OpenHistory");
        if (portable) buttons.addAll(List.of("LimitDown", "LimitUp", "LimitMode", MODE));
        return buttons;
    }

    @Override
    protected void click(@Nonnull String button) {
        if ("OpenHistory".equals(button)) {
            var at = new Vector3i(x, y, z);
            HistoryPage.open(playerRef, world, at, "bank", block()::history, this::isThere, () -> {
                var page = new BatteryPage(playerRef, world, at, block(), portable);
                page.fine = fine;
                return page;
            });
        } else if (portable && MODE.equals(button)) {
            changeSocket();
        } else if (portable && "LimitMode".equals(button)) {
            fine = !fine;
        } else if (portable && ("LimitDown".equals(button) || "LimitUp".equals(button))) {
            if (ExportSteps.adjust(block(), fine, "LimitUp".equals(button))) BlockEntities.markChanged(world, x, y, z);
        } else super.click(button);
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
        if (portable) {
            boolean digits = battery.getAmount() < 10_000_000;
            view.visible("#Digits", digits);
            view.visible("#Exact", !digits);
            if (!digits) view.text("#Exact", Format.number(battery.getAmount()));
            view.text("#Capacity", "/ " + Format.number(battery.getCapacity()) + " E");
            view.text("#Limit", Format.number(battery.outputLimit()));
            view.text("#LimitLabel", words(fine ? "battery.fine" : "battery.quick"));
        }
        showLit(view, "#Cell", Batteries.CELLS, Batteries.cells(battery.getAmount(), battery.getCapacity()));
    }
}
