package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.circuitry.fluid.FluidAttachments;
import com.hytaleinfinite.circuitry.machine.PoweredMachine;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import java.util.ArrayList;
import java.util.Collection;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Each display shows a complete machine cycle over the course of the current recipe. */
public final class WorkshopPage extends MachinePage {
    public static final String GRINDER = "Circuitry_Grinder";
    public static final String ASSEMBLER = "Circuitry_Assembler";
    public static final String FOUNDRY = "Circuitry_Foundry";
    public static final String CENTRIFUGE = PoweredMachine.CENTRIFUGE;
    private static final int FRAMES = 16;
    private final boolean centrifuge;

    private WorkshopPage(PlayerRef player, World world, Vector3i pos, String layout, String texts) {
        super(player, world, pos, layout, texts, ASSEMBLER.equals(layout) || FOUNDRY.equals(layout));
        centrifuge = CENTRIFUGE.equals(layout);
    }

    @Nullable
    public static WorkshopPage grinder(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, GRINDER, "grinder");
    }

    @Nullable
    public static WorkshopPage assembler(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, ASSEMBLER, "assembler");
    }

    @Nullable
    public static WorkshopPage foundry(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, FOUNDRY, "foundry");
    }

    @Nullable
    public static WorkshopPage centrifuge(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i pos) {
        return PoweredMachines.at(world, pos.x, pos.y, pos.z) == null ? null : new WorkshopPage(player, world, pos, CENTRIFUGE, "centrifuge");
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        if (!centrifuge) {
            return super.buttons();
        }
        var buttons = new ArrayList<>(super.buttons());
        buttons.add("WashMode");
        return buttons;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (centrifuge && "WashMode".equals(button)) {
            block().toggleWashOnly();
            BlockEntities.markChanged(world, x, y, z);
        } else {
            super.click(button);
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        super.showLive(view);
        showOne(view, "#Pass", FRAMES, (int) Math.ceil(block().progressShare() * FRAMES));
        if (centrifuge) {
            var feed = FluidAttachments.find(world, x, y, z);
            view.text("#WashModeText", words(block().washOnly() ? "centrifuge.washOnly" : "centrifuge.auto"));
            view.text("#Water", feed == null ? words("centrifuge.noInlet")
                : words("centrifuge.water").replace("{amount}", Format.number(feed.inlet().amount())));
        }
    }
}
