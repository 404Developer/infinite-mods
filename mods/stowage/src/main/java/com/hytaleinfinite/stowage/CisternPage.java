package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.List;
import org.joml.Vector3i;

/** One measured container per press. A drawer selection belongs to the viewer, never to a pipe. */
public final class CisternPage extends BlockScreen {
    private static final List<String> BUTTONS = List.of("Cell1", "Cell2", "Cell3", "Cell4", "Lock", "Pour", "Fill", "Rename", "PackColumn");
    private final Cistern tank;
    private final long pos;
    private final RackControls rack;
    private int index;
    private Cistern.Body shown;
    private int amount;
    private ColumnOrder offer;
    private String draft, original;
    private String sample, liquid;
    private boolean locked;
    private ItemStack held;
    private String message = "";

    private CisternPage(PlayerRef viewer, World world, Vector3i block, Cistern tank) {
        super(viewer, world, block, "Pages/Infinite/Stowage_Cistern.ui");
        this.tank = tank;
        pos = BlockPos.pack(x, y, z);
        rack = new RackControls(pos);
    }

    public static CisternPage open(PlayerRef player, Ref<ChunkStore> ref) {
        if (ref == null || !ref.isValid()) return null;
        var at = BlockEntities.position(ref, ref.getStore());
        var tank = ref.getStore().getComponent(ref, Cistern.type);
        if (at == null || tank == null || !tank.intact()) return null;
        var page = new CisternPage(player, ref.getStore().getExternalData().getWorld(), at, tank);
        return page.isThere() ? page : null;
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        if (carry == null || carry.at().distanceSquared(x + .5, y + .5, z + .5) > 36
                || Cistern.at(world, pos) != tank) return false;
        var body = tank.body(index);
        return body != null && body.permitted(playerRef.getUuid(), null);
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) { return true; }
    @Override protected List<String> buttons() {
        return tank.spec().drawer() ? java.util.stream.Stream.concat(BUTTONS.stream(), RackControls.ACTIONS.stream()).toList() : BUTTONS;
    }

    @Override protected List<String> textFields() { return List.of("Name"); }

    @Override protected void input(String field, String value) {
        if ("Name".equals(field)) draft = value.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
    }

    @Override protected void show(View view) {
        if (!isThere()) return;
        var carry = Carry.of(world, playerRef);
        shown = tank.body(index);
        amount = shown.amount();
        liquid = shown.fluid();
        sample = tank.sample(index);
        locked = tank.locked(index);
        held = carry.hand().get();
        var spec = tank.spec();
        boolean reveal = NetworkTool.reveals(held);
        var labels = reveal ? StoreLinks.EMPTY : tank.links();
        if (draft == null) view.inputValue("#Name", original = draft = tank.name());
        view.text("#PackColumnText", offer == null ? spec.drawer() ? "Pack drawer" : "Pack column" : "Confirm packing");
        String title = !tank.name().isEmpty() ? tank.name() : spec.drawer() ? "Fluid Drawer" : labels.hidden(8) ? "Cistern"
            : tank.id().substring("Stowage_".length()).replace('_', ' ');
        view.text("#Title", title + (shown.members().size() == 1 ? "" : "    /    " + shown.members().size() + " sections"));
        view.text("#Hand", ItemStack.isEmpty(held) ? "Hold a container and reopen to transfer."
            : "Holding    " + Format.name(held.getItem(), playerRef.getLanguage()));
        for (int i = 0; i < 4; i++) {
            String id = "#Cell" + (i + 1);
            view.visible(id, i < spec.cells());
            if (i >= spec.cells()) continue;
            var body = tank.body(i);
            view.text(id + "Text", (index == i ? "Selected   " : "Select   ") + (i + 1) + "      "
                + Cisterns.summary(tank, i, body, reveal));
            for (int step = 1; step <= 10; step++) {
                view.visible(id + "Level" + step, !labels.hidden(32) && (long) body.amount() * 10 > (long) (step - 1) * body.capacity());
            }
        }
        view.visible("#Lock", spec.drawer());
        view.visible("#RackBox", spec.drawer());
        if (spec.drawer()) rack.show(view, tank.fittings(), 4, held);
        for (int i = 0; i < 3; i++) view.visible("#Tip" + i, !spec.drawer());
        view.text("#LockText", labels.hidden(4) ? "Toggle lock" : locked ? "Unlock type" : "Lock type");
        view.text("#Notice", message.isEmpty() ? "Pour into the selected tank or fill one held container." : message);
    }

    private boolean current() {
        return isThere() && shown == tank.body(index) && amount == shown.amount()
            && liquid.equals(shown.fluid()) && sample.equals(tank.sample(index)) && locked == tank.locked(index);
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !buttons().contains(button)) return;
        if (!"PackColumn".equals(button)) offer = null;
        if (RackControls.ACTIONS.contains(button)) {
            message = rack.edit(button, Carry.of(world, playerRef), null, tank, this::current);
            return;
        }
        if (button.startsWith("Cell")) {
            int next = BUTTONS.indexOf(button);
            if (next < tank.spec().cells()) index = next;
            message = "";
            return;
        }
        message = "The contents changed. Check the new level.";
        var order = offer;
        offer = null;
        if (!current()) return;
        var carry = Carry.of(world, playerRef);
        if (button.equals("PackColumn")) {
            if (carry.hand().get() != held) return;
            if (order == null) {
                var preview = ColumnOrder.pack(carry, pos, shown);
                message = preview.preview();
                if (preview.error.isEmpty()) offer = preview;
            } else if (order.commit(carry)) close();
            else message = order.error;
            return;
        }
        if (button.equals("Rename")) {
            if (original.equals(tank.name()) && Linking.allowed(carry, pos) && current()
                    && original.equals(tank.name()) && tank.rename(draft)) {
                original = draft;
                message = "Section label saved.";
            } else message = "Check permissions and the latest label. Reopen to refresh.";
            return;
        }
        if (button.equals("Lock")) {
            if (!Linking.allowed(carry, pos) || !current()) return;
            if (tank.toggle(index)) message = locked ? "Type released." : "Type remembered even when empty.";
            else message = "Fill this drawer before locking it.";
            return;
        }
        var hand = carry.hand();
        boolean pour = button.equals("Pour");
        if (ItemStack.isEmpty(held) || hand.get() != held) {
            message = "Check the container in your hand.";
            return;
        }
        var move = quote(shown, held, pour);
        if (move == null) {
            message = "Check the liquid, available space and container type.";
            return;
        }
        if (!current() || hand.get() != held
                || !hand.container().removeItemStackFromSlot(hand.index(), held, 1, true, true).succeeded()) return;
        // A listener may remove a section when the held item is debited. Recheck before committing.
        if (!current() || !commit(shown, move, pour)) {
            carry.recover(held.withQuantity(1));
            return;
        }
        var result = move.result();
        if (!ItemStack.isEmpty(hand.get())
                || !hand.container().addItemStackToSlot(hand.index(), result, true, true).succeeded()) carry.recover(result);
        message = (pour ? "Poured " : "Collected ") + Format.number(move.amount()) + " mB.";
    }

    static LiquidMeasure quote(FluidPort body, ItemStack stack, boolean pour) {
        if (ItemStack.isEmpty(stack)) return null;
        LiquidMeasure measure;
        if (pour) {
            measure = TankExchange.drain(stack, body.capacity() - body.amount());
        } else {
            var container = TankExchange.unpack(stack);
            if (container == null) measure = LiquidMeasure.fill(stack, body.fluid());
            else {
                int n = container.contents().insert(body.fluid(), body.amount(), false);
                measure = n <= 0 ? null : new LiquidMeasure(body.fluid(), n, container.pack().get());
            }
        }
        if (measure == null || measure.amount() <= 0 || ItemStack.isEmpty(measure.result())
                || !Cargo.resolved(measure.result()) || measure.result().getQuantity() != 1) return null;
        int fit = pour ? body.insert(measure.liquid(), measure.amount(), true)
            : body.extract(measure.liquid(), measure.amount(), true);
        return fit == measure.amount() ? measure : null;
    }

    private static boolean commit(FluidPort body, LiquidMeasure move, boolean pour) {
        int n = pour ? body.insert(move.liquid(), move.amount(), false) : body.extract(move.liquid(), move.amount(), false);
        return n == move.amount();
    }
}
