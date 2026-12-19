package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.blueprint.SymmetryCompass;
import java.util.List;
import java.util.stream.IntStream;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Pick a symmetry directly without moving its centre or changing whether breaks are mirrored. */
final class CompassWheel extends BlockScreen {
    private final KineticText labels = new KineticText(playerRef);
    private static final List<String> BUTTONS = IntStream.rangeClosed(1, SymmetryCompass.MODES.size())
        .mapToObj(i -> "Plane" + i).toList();
    private final WorkshopUse.Hand hand;
    private int hovered;
    private boolean released;
    private boolean clickOnly;
    private boolean done;

    private CompassWheel(WorkshopUse.Hand hand) {
        super(hand.player(), hand.world(), new Vector3i(), "Pages/Infinite/Kinetic_Compass_Wheel.ui");
        this.hand = hand;
    }

    static boolean shortcut(World world, PlayerRef player, Ref<EntityStore> actor, InputActionTrigger trigger) {
        if (!actor.equals(WorkshopKit.live(world, player))) return false;
        var store = actor.getStore();
        var body = store.getComponent(actor, Player.getComponentType());
        var pages = body.getPageManager();
        if (pages.getCustomPage() instanceof CompassWheel wheel) {
            if (trigger == InputActionTrigger.Completed) wheel.released = true;
            if (trigger == InputActionTrigger.Canceled) wheel.done = true;
            return true;
        }
        if (trigger != InputActionTrigger.Started || pages.getCustomPage() != null) return false;
        var bar = store.getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (bar == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) return false;
        var item = bar.getInventory().getItemStack(bar.getActiveSlot());
        if (ItemStack.isEmpty(item) || item.getQuantity() != 1 || !SymmetryCompass.ID.equals(item.getItemId())) return false;
        var hand = new WorkshopUse.Hand(world, player, bar.getInventory(), bar.getActiveSlot(), item,
            body.getGameMode() == GameMode.Creative, WorkshopKit.crouching(store, actor), null);
        pages.openCustomPage(actor, store, new CompassWheel(hand));
        return true;
    }

    @Override protected boolean isThere() { return !done && hand.holding(); }
    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected List<String> hoverButtons() { return BUTTONS; }

    @Override protected void hover(@Nonnull String button, boolean entered) {
        int mode = BUTTONS.indexOf(button) + 1;
        if (entered) hovered = mode;
        else if (hovered == mode) hovered = 0;
    }

    @Override protected void click(@Nonnull String button) {
        int mode = BUTTONS.indexOf(button) + 1;
        if (mode == 0 || !isThere()) return;
        var change = SymmetryCompass.choose(world, hand.item(), mode, labels);
        done = true;
        if (!hand.replace(change.item())) return;
        LiveMirror.handheld(world, hand.player());
        hand.player().sendMessage(Message.raw(change.message()));
    }

    @Override protected void show(@Nonnull View view) {
        view.text("#Location", SymmetryCompass.location(world, hand.item(), labels));
    }

    @Override protected void showLive(@Nonnull View view) {
        // Wait until both enter and exit events in this tick have been applied.
        if (released && !clickOnly && hovered != 0) {
            click(BUTTONS.get(hovered - 1));
            return;
        }
        if (released) clickOnly = true;
        int selected = hovered == 0 ? SymmetryCompass.mode(hand.item()) : hovered;
        view.text("#Status", labels.ui(hovered == 0 ? "compass.current" : "compass.select"));
        view.text("#Selected", labels.ui("compass.mode" + selected));
        view.text("#Hint", labels.ui(released ? "compass.click" : "compass.point"));
    }
}
