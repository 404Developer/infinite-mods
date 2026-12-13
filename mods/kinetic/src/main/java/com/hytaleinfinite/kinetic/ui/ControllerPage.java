package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.power.SpeedController;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Target RPM in the middle, with the shaft and the crosswise cog turning independently. */
public final class ControllerPage extends BlockScreen {
    public static final String ID = "Kinetic_Rotation_Speed_Controller";
    private static final Map<String, Integer> STEPS =
        Map.of("Minus32", -32, "Minus8", -8, "Minus1", -1, "Plus1", 1, "Plus8", 8, "Plus32", 32);

    private ControllerPage(@Nonnull PlayerRef player, @Nonnull World world, @Nonnull Vector3i block) {
        super(player, world, block, "Pages/Infinite/" + ID + ".ui");
    }

    @Nullable
    public static ControllerPage open(@Nonnull PlayerRef player, @Nullable Ref<ChunkStore> block) {
        if (block == null || !block.isValid()) {
            return null;
        }
        Store<ChunkStore> store = block.getStore();
        Vector3i pos = BlockEntities.position(block, store);
        World world = store.getExternalData().getWorld();
        return pos == null || SpeedController.get(world, pos.x, pos.y, pos.z) == null
            ? null : new ControllerPage(player, world, pos);
    }

    @Override
    protected boolean isThere() {
        return SpeedController.get(world, x, y, z) != null;
    }

    @Override
    @Nonnull
    protected Collection<String> buttons() {
        return List.of("Minus32", "Minus8", "Minus1", "Plus1", "Plus8", "Plus32", "Reverse", "Stop", "Reset");
    }

    @Override
    protected void click(@Nonnull String button) {
        int speed = SpeedController.get(world, x, y, z).target();
        int next = switch (button) {
            case "Reverse" -> -speed;
            case "Stop" -> 0;
            case "Reset" -> 16;
            default -> speed + STEPS.getOrDefault(button, 0);
        };
        SpeedController.set(world, x, y, z, next);
    }

    @Override
    protected void show(@Nonnull View view) {
        view.text("#Target", Integer.toString(SpeedController.get(world, x, y, z).target()));
    }

    @Override
    protected void showLive(@Nonnull View view) {
        KineticNetworks networks = KineticNetworks.of(world);
        KineticNetworks.Node node = networks.node(x, y, z);
        boolean installed = SpeedController.hasCog(world, x, y, z);
        float shaft = rpm(networks, y);
        float cog = installed ? rpm(networks, y + 1) : 0;
        gear(view, "Shaft", shaft);
        gear(view, "Cog", cog);
        String status;
        if (!installed) {
            status = "Fit a large cogwheel across the shaft on top";
        } else if (SpeedController.get(world, x, y, z).target() == 0) {
            status = "Disconnected   /   Set a speed to reconnect";
        } else if (node == null || node.network().status() == KineticNetworks.Status.IDLE) {
            status = "Drive the shaft or the large cogwheel";
        } else {
            status = switch (node.network().status()) {
                case OVERSTRESSED -> "Overloaded   /   Reduce speed or load";
                case JAMMED -> "Jammed   /   Check for a second drive";
                case TOO_FAST -> "Stopped   /   A gear would exceed 256 RPM";
                case TOO_LARGE -> "Stopped   /   Network too large";
                default -> "Connected   /   Speeds in RPM";
            };
        }
        view.text("#Status", status);
    }

    private float rpm(KineticNetworks networks, int height) {
        KineticBlock block = KineticBlock.of(Blocks.type(world, x, height, z));
        Direction front = block == null ? null : block.front(Blocks.rotation(world, x, height, z));
        return front == null ? 0 : networks.speed(x, height, z) * front.sign();
    }

    private void gear(View view, String side, float speed) {
        view.text("#" + side + "Speed", side + "   " + Format.number(speed));
        view.visible("#" + side + "Still", speed == 0);
        float rpm = Math.abs(speed);
        int band = rpm < 12 ? 0 : rpm < 48 ? 1 : rpm < 128 ? 2 : 3;
        for (int i = 0; i < 4; i++) {
            view.visible("#" + side + "Forward" + i, speed > 0 && i == band);
            view.visible("#" + side + "Reverse" + i, speed < 0 && i == band);
        }
    }
}
