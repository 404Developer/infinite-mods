package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.power.ValveHandle;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The wrench adjusts the amount and direction of each turn separately. */
public final class ValvePage extends BlockScreen {
    private static final List<String> BUTTONS = List.of("Less", "Minus", "Plus", "More",
        "Eighth", "Quarter", "ThreeEighths", "Half", "Reverse");
    private final Ref<ChunkStore> block;

    private ValvePage(PlayerRef player, World world, Vector3i pos, Ref<ChunkStore> block) {
        super(player, world, pos, "Pages/Infinite/Kinetic_Valve_Handle.ui");
        this.block = block;
    }

    @Nullable
    public static ValvePage open(PlayerRef player, World world, Vector3i pos) {
        var block = BlockModule.getBlockEntity(world, pos.x, pos.y, pos.z);
        if (block == null || !block.isValid() || ValveHandle.at(world, pos.x, pos.y, pos.z) == null) {
            return null;
        }
        return new ValvePage(player, world, pos, block);
    }

    @Override protected boolean isThere() { return block.isValid() && ValveHandle.at(world, x, y, z) != null; }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }

    @Override
    protected void click(@Nonnull String button) {
        ValveHandle handle = ValveHandle.at(world, x, y, z);
        if (handle == null) {
            return;
        }
        int angle = handle.angle();
        int amount = Math.abs(angle);
        int degrees = switch (button) {
            case "Less" -> Math.max(1, amount - 15);
            case "Minus" -> Math.max(1, amount - 1);
            case "Plus" -> amount + 1;
            case "More" -> amount + 15;
            case "Eighth" -> 45;
            case "Quarter" -> 90;
            case "ThreeEighths" -> 135;
            case "Half" -> 180;
            case "Reverse" -> -amount;
            default -> amount;
        };
        ValveHandle.configure(world, x, y, z, Integer.signum(angle) * degrees);
    }

    @Override
    protected void show(@Nonnull View view) {
        ValveHandle handle = ValveHandle.at(world, x, y, z);
        if (handle == null) {
            return;
        }
        int value = handle.angle();
        view.text("#Angle", Math.abs(value) + "°");
        view.visible("#Clockwise", value < 0);
        view.visible("#Counterclockwise", value > 0);
        for (int i = 1; i <= 12; i++) {
            view.visible("#Segment" + i, Math.abs(value) > 15 * (i - 1));
        }
    }
}
