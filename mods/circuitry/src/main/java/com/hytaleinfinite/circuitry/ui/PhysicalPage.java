package com.hytaleinfinite.circuitry.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.accelerator.FieldImpact;
import com.hytaleinfinite.circuitry.equipment.ChargeStations;
import com.hytaleinfinite.circuitry.transport.ItemFaces;
import java.util.Objects;
import java.util.function.Supplier;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** A screen bound to an actual world block. Keep player-only panels independent of terrain claims. */
public abstract class PhysicalPage extends BlockScreen {
    private ItemFaces displayedFaces;
    private long[] displayedParts;
    private boolean editingFaces;
    private GaugeTransfer.Offer offered;
    private long[] fitting;
    private boolean exchanging;

    protected PhysicalPage(PlayerRef player, World world, Vector3i at, String layout) {
        super(player, world, at, layout);
    }

    /** Use the installed block as the action even when multiple devices share the same layout. */
    protected static boolean permitted(PlayerRef player, World world, int x, int y, int z) {
        if (!MachinePermissions.registered()) return true;
        if (!world.isInThread()) return false;
        var target = Blocks.type(world, x, y, z);
        var host = Blocks.withoutState(target);
        return host != null && !host.isUnknown() && MachinePermissions.check(new MachinePermissions.Contact(
            world, player.getUuid(), x, y, z, Direction.DOWN, MachinePermissions.Kind.USE,
            host.getId(), target, ItemStack.EMPTY, "")) != MachinePermissions.Decision.DENY;
    }

    @Override protected boolean requiresCurrentView(@Nonnull String button) {
        return "ItemFaces".equals(button) || offered != null && button.startsWith("Collect")
            || super.requiresCurrentView(button);
    }

    /** Snapshot the active offer when the feed gauge is drawn. A late hand change cannot turn a fill into a pour. */
    protected final boolean showGauge() {
        offered = GaugeTransfer.offer(playerRef);
        fitting = offered == null ? null : Assemblies.parts(world, BlockPos.pack(x, y, z));
        return offered != null;
    }

    private boolean sameGauge(GaugeTransfer.Offer shown) {
        if (shown != offered || !world.isInThread() || !stillViewing() || !isThere()
                || !Assemblies.isReady(world, x, y, z)
                || fitting != Assemblies.parts(world, BlockPos.pack(x, y, z))) return false;
        for (long frame : fitting) {
            if (!Blocks.state(world, BlockPos.x(frame), BlockPos.y(frame), BlockPos.z(frame)).startsWith(Assembly.BUILT)) return false;
        }
        var ref = ChargeStations.live(world, playerRef);
        var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64
            && shown.equals(GaugeTransfer.offer(playerRef));
    }

    /** Resolve the current feed after protection callbacks. The returned port must not invoke further policy code. */
    protected final boolean exchangeGauge(String button, @Nullable FluidPort outlet, Supplier<FluidPort> inlet) {
        var shown = offered;
        if (exchanging) return false;
        if (shown == null) return GaugeTransfer.collect(playerRef, outlet);
        if (!sameGauge(shown)) return false;
        exchanging = true;
        try {
            var type = Blocks.withoutState(Blocks.type(world, x, y, z));
            if (type == null || type.isUnknown()
                    || !FieldImpact.use(world, BlockPos.pack(x, y, z), playerRef.getUuid(), type.getId(), button)
                    || !sameGauge(shown)) return false;
            var feed = inlet.get();
            return feed != null && sameGauge(shown) && shown.pay(playerRef, feed);
        } finally {
            exchanging = false;
        }
    }

    protected final void showItemFaces(View view, ItemFaces.Controller machine) {
        displayedFaces = machine.itemFaces();
        displayedParts = Assemblies.parts(world, BlockPos.pack(x, y, z));
        String key = displayedFaces.all() ? "all" : "split";
        var text = I18nModule.get().getMessage(playerRef.getLanguage(), "circuitry.customUI.itemFaces." + key);
        view.text("#ItemFaces #Caption", Objects.requireNonNullElse(text, key));
    }

    private boolean facingController(ItemFaces.Controller machine) {
        if (!world.isInThread() || !stillViewing() || !isThere() || !machine.installed(world, x, y, z)
                || displayedFaces != machine.itemFaces()
                || displayedParts != Assemblies.parts(world, BlockPos.pack(x, y, z))) return false;
        var ref = ChargeStations.live(world, playerRef);
        var body = ref == null ? null : ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        return body != null && body.getPosition().distanceSquared(x + .5, y + .5, z + .5) <= 64;
    }

    /** The click authorizes later transfers. Recheck the actual assembly and editor after the use event. */
    protected final void changeItemFaces(ItemFaces.Controller machine) {
        if (editingFaces || !facingController(machine)) return;
        long pos = BlockPos.pack(x, y, z);
        var type = Blocks.withoutState(Blocks.type(world, x, y, z));
        var seen = displayedFaces;
        var parts = displayedParts;
        editingFaces = true;
        try {
            if (type != null && !type.isUnknown() && FieldImpact.use(world, pos, playerRef.getUuid(), type.getId(), "ItemFaces")
                    && seen == displayedFaces && parts == displayedParts && facingController(machine)
                    && machine.changeFaces(seen, playerRef.getUuid())) BlockEntities.markChanged(world, x, y, z);
        } finally {
            editingFaces = false;
        }
    }

    @Override protected boolean permitInput() {
        return permitted(playerRef, world, x, y, z);
    }
}
