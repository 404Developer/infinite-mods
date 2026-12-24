package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.transmission.Transmission;
import com.hytaleinfinite.circuitry.transmission.TransmissionPole;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Separate the reserve of this socket from the spendable reserve across the line. */
public final class TransmissionPage extends EnergyScreen<TransmissionPole> {
    private int selected;

    private TransmissionPage(PlayerRef player, World world, Vector3i pos) {
        super(player, world, pos, Transmission.POLE, 7, connected(world, pos, Transmission::poleAt));
    }

    @Nullable public static TransmissionPage terminal(PlayerRef player, @Nullable Ref<ChunkStore> block) {
        return open(block, Transmission::poleAt, (world, pos) -> new TransmissionPage(player, world, pos));
    }

    @Nullable public static TransmissionPage open(PlayerRef player, World world, Vector3i pos) {
        long origin = Blocks.base(world, pos.x, pos.y, pos.z);
        var page = new TransmissionPage(player, world, new Vector3i(BlockPos.x(origin), BlockPos.y(origin), BlockPos.z(origin)));
        return page.isThere() ? page : null;
    }

    @Override @Nonnull protected Collection<String> buttons() {
        var buttons = new ArrayList<>(super.buttons());
        buttons.addAll(List.of("Previous", "Next", "OpenHistory"));
        return buttons;
    }

    @Override protected void click(@Nonnull String button) {
        if (button.equals("OpenHistory")) {
            var at = new Vector3i(x, y, z);
            var pole = block();
            HistoryPage.open(playerRef, world, at, "line", pole::history, () -> isThere() && pole == block(),
                () -> open(playerRef, world, at));
        } else if (button.equals("Next") || button.equals("Previous")) {
            selected = Math.floorMod(selected + (button.equals("Next") ? 1 : -1), Math.max(1, block().links()));
        } else super.click(button);
    }

    @Override protected void showLive(@Nonnull View view) {
        super.showLive(view);
        var node = block();
        showTop(view, node.working() ? driveFrame() : 0);
        view.text("#Status", (node.terminal() ? words("line.terminal") : words("line.pole")) + " · " + node.status());
        view.text("#In", Format.number(node.networkSize()));
        view.text("#Used", Format.number(node.connected()) + " / " + Format.number(node.links()));
        view.text("#Total", Format.number(node.networkEnergy()) + " E");
        view.text("#Limit", "/ " + Format.number(node.networkCapacity()) + " E");
        view.text("#Sent", Format.number(node.delivered()) + " E/t");
        selected = Math.floorMod(selected, Math.max(1, node.links()));
        view.text("#Peer", node.links() == 0 ? words("line.free") : (selected + 1) + " / " + node.links()
            + "   ·   " + BlockPos.toString(node.peer(selected)));
    }
}
