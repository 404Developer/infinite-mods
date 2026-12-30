package com.hytaleinfinite.stowage;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.TankExchange;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import org.joml.Vector3i;

/** One measured container per press. A drawer selection belongs to the viewer, never to a pipe. */
public final class CisternPage extends BlockScreen {
    private static final List<String> BUTTONS = List.of("Cell1", "Cell2", "Cell3", "Cell4", "Lock", "Pour", "Fill", "Rename", "PackColumn",
        "PausePorts", "ResumePorts", "PortFace", "PortCell");
    private final Cistern tank;
    private final long pos;
    private final RackControls rack;
    private final TankControls fittings = new TankControls();
    private int index, selected;
    private Direction face = Direction.WEST;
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
        if (tank.spec().drawer()) index = Fronts.aimed(viewer, block, world, tank.spec().cells());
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

    /** Ordinary Use of a measured container is a single transfer. Crouching always gives the controls. */
    public static CisternPage use(PlayerRef player, Ref<ChunkStore> ref) {
        var page = open(player,ref);
        if (page == null || page.tank.spec().drawer()) return page;
        var carry = Carry.of(page.world,player);
        if (carry == null || !ServiceState.adventure(carry) || carry.active() < 0
                || carry.active() >= carry.bar().getCapacity()) return page;
        var actor = player.getReference();
        var motion = actor.getStore().getComponent(actor,MovementStatesComponent.getComponentType());
        if (motion != null && motion.getMovementStates() != null && motion.getMovementStates().crouching) return page;
        var item = carry.hand().get();
        if (ItemStack.isEmpty(item) || Containers.hasAttachedInventory(item) || !page.isThere()) return page;
        page.capture(carry);
        boolean pour;
        try {
            var vessel = TankExchange.unpack(item);
            pour = vessel != null ? vessel.contents().amount() > 0 : LiquidMeasure.drain(item) != null;
            if (!pour && vessel == null && !LiquidMeasure.empty(item)) return page;
        } catch (RuntimeException unavailable) {
            return page;
        }
        if (!page.current() || carry.hand().get() != item) return page;
        page.message = "Tank changed. Check your hand.";
        page.transfer(carry,pour);
        player.sendMessage(Message.raw(page.message));
        return null;
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        if (carry == null || carry.at().distanceSquared(x + .5, y + .5, z + .5) > 36
                || Cistern.at(world, pos) != tank) return false;
        var body = tank.body(index);
        return body != null && body.permitted(playerRef.getUuid(), null);
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String name) {
        // A running pipe can continuously repaint the volume. The dedicated pause can only close ports.
        return !"PausePorts".equals(name);
    }
    @Override protected List<String> buttons() {
        return java.util.stream.Stream.concat(BUTTONS.stream(),
            (tank.spec().drawer() ? RackControls.ACTIONS : TankControls.ACTIONS).stream()).toList();
    }

    @Override protected List<String> textFields() { return List.of("Name"); }

    @Override protected void input(String field, String value) {
        if ("Name".equals(field)) draft = value.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").strip();
    }

    private void capture(Carry carry) {
        shown = tank.body(index);
        amount = shown.amount();
        liquid = shown.fluid();
        sample = tank.sample(index);
        locked = tank.locked(index);
        held = carry.hand().get();
    }

    @Override protected void show(View view) {
        if (!isThere()) return;
        var carry = Carry.of(world, playerRef);
        capture(carry);
        var spec = tank.spec();
        boolean reveal = NetworkTool.reveals(held);
        var labels = reveal ? StoreLinks.EMPTY : tank.links();
        if (draft == null) view.inputValue("#Name", original = draft = tank.name());
        view.visible("#PausePorts", !shown.paused());
        view.visible("#ResumePorts", shown.paused());
        boolean split = spec.cells() > 1;
        view.visible("#PortFace", split);
        view.visible("#PortCell", split);
        view.visible("#PortHint", !split);
        selected = tank.selector(face);
        if (split) {
            view.text("#PortFaceText", "Side  " + face + "  ›");
            view.text("#PortCellText", selected == 0 ? "All cells  ›" : "Only cell " + selected + "  ›");
        }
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
        view.visible("#TankBox", !spec.drawer());
        if (spec.drawer()) rack.show(view, tank.fittings(), 4, held, true);
        else fittings.show(view, carry, shown, held);
        view.text("#LockText", labels.hidden(4) ? "Toggle lock" : locked ? "Unlock type" : "Lock type");
        view.text("#Notice", !message.isEmpty() ? message : shown.paused() ? "Ports paused. Hand transfers and packing are still available."
            : "Pour or fill by hand. Pause ports before packing a moving supply.");
    }

    private boolean current() {
        return isThere() && shown == tank.body(index) && amount == shown.amount()
            && liquid.equals(shown.fluid()) && sample.equals(tank.sample(index)) && locked == tank.locked(index);
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !buttons().contains(button)) return;
        if (!button.equals("UtilityRun")) rack.cancelDiscard();
        if (!"PackColumn".equals(button)) offer = null;
        if (TankControls.ACTIONS.contains(button)) {
            if (current()) message = fittings.edit(Carry.of(world,playerRef), button);
            else {
                fittings.cancel();
                message = "The bank changed. Check the current levels.";
            }
            return;
        }
        fittings.cancel();
        if (button.equals("PausePorts") || button.equals("ResumePorts")) {
            boolean pause = button.equals("PausePorts");
            var carry = Carry.of(world, playerRef);
            message = carry != null && isThere() && shown == tank.body(index) && shown.pause(carry, pause)
                ? pause ? "Ports paused across this bank. Side settings kept." : "Ports resumed with your saved settings."
                : "Check access, loaded sections and port settings.";
            return;
        }
        if (button.equals("PortFace") || button.equals("PortCell")) {
            if (tank.spec().cells() < 2) return;
            if (button.equals("PortFace")) {
                face = Direction.ALL[(face.ordinal() + 1) % Direction.ALL.length];
                message = "Select which cells machines on this side can reach.";
                return;
            }
            var carry = Carry.of(world, playerRef);
            int next = (selected + 1) % (tank.spec().cells() + 1);
            message = carry != null && Linking.allowed(carry,pos) && current() && selected == tank.selector(face)
                && tank.select(face, next) ? face + (next == 0 ? " can reach all cells." : " can reach only cell " + next + ".")
                : "Check access and settings. Pause ports before editing a moving supply.";
            return;
        }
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
        if (button.equals("Pour") || button.equals("Fill")) transfer(carry, button.equals("Pour"));
    }

    private void transfer(Carry carry, boolean pour) {
        var hand = carry.hand();
        if (ItemStack.isEmpty(held) || hand.get() != held) {
            message = "Check the container in your hand.";
            return;
        }
        long policy = Containers.portableRevision();
        var move = quote(shown, held, pour);
        if (move == null) {
            message = "Check the liquid, available space and container type.";
            return;
        }
        if (!current() || hand.get() != held || policy != Containers.portableRevision()
                || !hand.container().removeItemStackFromSlot(hand.index(), held, 1, true, true).succeeded()) return;
        // A listener may remove a section when the held item is debited. Recheck before committing.
        if (!current() || policy != Containers.portableRevision() || !commit(shown, move, pour)) {
            carry.recover(held.withQuantity(1));
            return;
        }
        var result = move.result();
        if (!ItemStack.isEmpty(hand.get())
                || !hand.container().addItemStackToSlot(hand.index(), result, true, true).succeeded()) carry.recover(result);
        message = (pour ? "Poured " : "Collected ") + Format.number(move.amount()) + " mB.";
    }

    static LiquidMeasure quote(FluidPort body, ItemStack stack, boolean pour) {
        long policy = Containers.portableRevision();
        if (!Cargo.resolved(stack) || stack.getQuantity() > stack.getItem().getMaxStack()
                || Containers.hasAttachedInventory(stack)) return null;
        try {
            var move = measured(body,stack,pour);
            return move != null && !Containers.hasAttachedInventory(move.result())
                && policy == Containers.portableRevision() ? move : null;
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static LiquidMeasure measured(FluidPort body, ItemStack stack, boolean pour) {
        var container = TankExchange.unpack(stack);
        if (container == null) {
            // Fixed measures replace their item. Reject names, payloads and altered sample metadata.
            var plain = new ItemStack(stack.getItemId());
            if (stack.getItemId().equals(FluidContainers.SAMPLE))
                plain = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), FluidContainers.fluid(stack));
            if (!Cargo.same(plain, stack)) return null;
        }
        LiquidMeasure measure;
        if (pour) {
            measure = TankExchange.drain(stack, Math.max(0, body.capacity() - body.amount()));
        } else {
            if (container == null) measure = LiquidMeasure.fill(stack, body.fluid());
            else {
                if (body.amount() == 0 || !container.contents().canInsert()) return null;
                int n = container.contents().insert(body.fluid(), body.amount(), false);
                measure = n <= 0 ? null : new LiquidMeasure(body.fluid(), n, container.pack().get());
            }
        }
        if (measure == null || measure.amount() <= 0 || ItemStack.isEmpty(measure.result())
                || !Cargo.resolved(measure.result()) || measure.result().getQuantity() != 1) return null;
        if (container != null) {
            var packed = TankExchange.unpack(measure.result());
            if (packed == null) return null;
            var after = packed.contents();
            var before = TankExchange.unpack(stack).contents();
            if (before.capacity() != after.capacity()
                    || (long)before.amount() + (pour ? -measure.amount() : measure.amount()) != after.amount()
                    || before.amount() > 0 && !before.fluid().equals(measure.liquid())
                    || after.amount() > 0 && !after.fluid().equals(measure.liquid())) return null;
        }
        int fit = pour ? body.insert(measure.liquid(), measure.amount(), true)
            : body instanceof Cistern.Body tank ? tank.drain(measure.liquid(), measure.amount(), true)
            : body.extract(measure.liquid(), measure.amount(), true);
        return fit == measure.amount() ? measure : null;
    }

    private static boolean commit(Cistern.Body body, LiquidMeasure move, boolean pour) {
        int n = pour ? body.insert(move.liquid(), move.amount(), false) : body.drain(move.liquid(), move.amount(), false);
        return n == move.amount();
    }
}
