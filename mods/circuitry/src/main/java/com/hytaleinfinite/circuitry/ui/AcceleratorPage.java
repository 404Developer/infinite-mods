package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.circuitry.accelerator.Accelerator;
import com.hytaleinfinite.circuitry.accelerator.Accelerators;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The console also opens on an incomplete path to help locate the first alignment problem. */
public final class AcceleratorPage extends FieldProcessPage<Accelerator> {
    public static final String ID = Accelerators.ID;
    private boolean backwards;
    private boolean bore, repeating;
    private boolean power, injector;

    private AcceleratorPage(PlayerRef player, World world, Vector3i pos, Accelerator loop) {
        super(player, world, pos, ID, loop, Accelerators::at, List.of("Run", "Stop", "Next", "Reverse", "Repeat", "Readings"));
    }

    @Nullable
    public static AcceleratorPage placed(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return EnergyScreen.open(block, Accelerators::at, (world, pos) -> open(player, world, pos));
    }

    @Nullable
    public static AcceleratorPage open(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        Accelerator loop = Accelerators.at(world, pos.x, pos.y, pos.z);
        return loop == null ? null : new AcceleratorPage(player, world, pos, loop);
    }

    @Override
    protected void click(@Nonnull String button) {
        Accelerator loop = block();
        if ("Readings".equals(button)) {
            if (injector && loop.injector()) power = !power;
            return;
        }
        if ("Repeat".equals(button)) {
            if (!bore || !loop.bore() || repeating != loop.repeating() || backwards != loop.reversed()) {
                tell("panel.updated");
            } else if (!loop.repeat(playerRef.getUuid(), !repeating)) {
                tell("fieldLoop.stopToRepeat");
            } else {
                clearNotice();
                BlockEntities.markChanged(world, x, y, z);
            }
            return;
        }
        if (loop.inFlight() && ("Reverse".equals(button) || "Next".equals(button) && loop.enabled())) {
            tell("fieldLoop.pauseBeam");
            return;
        }
        if (!"Reverse".equals(button)) {
            boolean start = "Run".equals(button) && loop.injector() && !loop.enabled();
            super.click(button);
            if (start && loop.enabled()) loop.operator(playerRef.getUuid());
            return;
        }
        if (backwards != loop.reversed()) {
            tell("panel.updated");
        } else if (restart(button, loop.progressShare())) {
            loop.reverse();
            BlockEntities.markChanged(world, x, y, z);
        }
    }

    /** The marker follows this loop's paid distance, including the return when reversed. */
    @Override
    protected int frame(Accelerator loop) {
        int phase = (int) (loop.progressShare() * loop.goal() * TOP_FRAMES);
        return 1 + Math.floorMod(loop.reversed() ? -phase : phase, TOP_FRAMES);
    }

    @Override
    protected void showLive(@Nonnull View view) {
        Accelerator loop = block();
        if (backwards != loop.reversed()) cancelRestart();
        backwards = loop.reversed();
        bore = loop.bore();
        repeating = loop.repeating();
        view.visible("#Repeat", bore);
        view.visible("#CostLabel", !bore);
        view.visible("#Cost", !bore);
        view.text("#RepeatText", words(repeating ? "fieldLoop.repeatOn" : "fieldLoop.repeatOff"));
        process(view, loop, !loop.aligned(), loop.alignment());
        view.text("#Direction", words(backwards ? "fieldLoop.reverse" : "fieldLoop.forward"));
        view.text("#ReverseText", words(backwards ? "fieldLoop.forward" : "fieldLoop.reverse"));
        boolean beam = loop.injector();
        injector = beam;
        if (!beam) power = false;
        view.visible("#Readings", beam);
        view.visible("#FlightReport", beam && !power);
        if (beam) {
            view.text("#ReadingsText", words(power ? "fieldLoop.showFlight" : "fieldLoop.showPower"));
            if (!power) {
                var flight = loop.flight();
                var item = flight.item().isEmpty() ? null : Item.getAssetMap().getAsset(flight.item());
                view.text("#FlightItem", item == null ? loop.ingredients() : Format.name(item, playerRef.getLanguage()));
                view.text("#FlightSpeed", flight.speed() + " blocks/s");
                view.text("#FlightGap", flight.gap());
                view.text("#FlightTurn", flight.turn());
                view.text("#FlightEvent", flight.stage());
                view.text("#FlightPos", flight.position() == null ? "" : BlockPos.toString(flight.position()));
            }
        }
        int speed = loop.working() || beam && loop.speed() > 1 ? loop.speed() : 0;
        view.text("#Speed", speed + " blocks/s");
        meter(view, "#Pulse", 12, loop.pulseShare());
        view.text("#LapsLabel", words(beam ? "fieldLoop.impact" : "fieldLoop.laps"));
        view.text("#Laps", beam ? loop.threshold() + " blocks/s" : loop.laps() + " / " + loop.goal());
        if (beam) view.text("#Cost", words("fieldLoop.motor"));
        view.text("#Length", Integer.toString(loop.length()));
        view.text("#Detectors", Integer.toString(loop.detectors()));
    }
}
