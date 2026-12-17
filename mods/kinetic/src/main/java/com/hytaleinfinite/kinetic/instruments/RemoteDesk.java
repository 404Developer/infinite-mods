package com.hytaleinfinite.kinetic.instruments;

import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

import static com.hytaleinfinite.kinetic.instruments.RemoteControl.*;

/** A handset is the screen's anchor. Moving it out of the active slot invalidates every binding. */
final class RemoteDesk extends BlockScreen {
    private static final List<String> BUTTONS = keys();
    private final SimpleItemContainer samples = new SimpleItemContainer((short) 2);
    private final List<Slot> pair = List.of(Slot.output("Sample0", samples, 0), Slot.output("Sample1", samples, 1));
    private int side;
    private final short slot;
    private ItemStack expected;
    private String draft = "";
    private final long[] litUntil = new long[KEYS];
    private long lastClick = -1;
    private long noticeUntil;
    private int lastKey = -1;
    private int sends;
    private String notice = "";

    private RemoteDesk(PlayerRef player, World world, Vector3i pos, short slot, ItemStack stack) {
        super(player, world, pos, "Pages/Infinite/Kinetic_Remote_Desk.ui");
        this.slot = slot;
        expected = stack;
    }

    private static List<String> keys() {
        var buttons = new ArrayList<String>();
        for (int i = 0; i < KEYS; i++) {
            buttons.add("Key" + i);
            buttons.add("Send" + i);
        }
        for (int i = 1; i <= Instrument.CHANNELS; i++) {
            buttons.add("Ch" + i);
        }
        buttons.add("Rename");
        buttons.add("First");
        buttons.add("Second");
        return List.copyOf(buttons);
    }

    @Nullable
    private static InventoryComponent.Hotbar hotbar(PlayerRef player, World world) {
        var ref = player.getReference();
        if (ref == null || !ref.isValid() || ref.getStore().getExternalData().getWorld() != world) {
            return null;
        }
        return ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    @Nullable
    static RemoteDesk open(PlayerRef player, World world, Vector3i pos) {
        var bar = hotbar(player, world);
        if (bar == null || bar.getActiveSlot() < 0 || bar.getActiveSlot() >= bar.getInventory().getCapacity()) {
            return null;
        }
        short slot = bar.getActiveSlot();
        var held = bar.getInventory().getItemStack(slot);
        return isHandset(held) ? new RemoteDesk(player, world, pos, slot, held) : null;
    }

    @Override
    protected boolean isThere() {
        var bar = hotbar(playerRef, world);
        return bar != null && slot == bar.getActiveSlot() && expected.equals(bar.getInventory().getItemStack(slot));
    }

    @Override @Nonnull
    protected List<String> buttons() { return BUTTONS; }

    @Override
    protected boolean locksInterface(@Nonnull String button) {
        // Send keys have fixed identities. More taps may arrive while feedback is in flight.
        return !button.startsWith("Send");
    }

    @Override @Nonnull
    protected List<String> textFields() { return List.of("NameField"); }

    @Override
    protected void input(@Nonnull String field, @Nonnull String value) {
        draft = value.substring(0, Math.min(12, value.length()));
    }

    @Override @Nonnull protected List<Slot> slots() { return pair; }

    // Both slots are examples. Consume every click, including empty and stale clicks.
    @Override
    protected boolean sampleClick(@Nullable Slot sample, @Nullable ItemStack carried) {
        int key = active(expected);
        var current = frequency(expected, key);
        if (sample != null) {
            side = sample.slot();
            if (!current.paired()) return true;
            String first = side == 0 ? "" : current.first();
            String second = side == 1 ? "" : current.second();
            replace(tuned(expected, first.isEmpty() && second.isEmpty()
                ? Frequency.numbered(channel(expected, key)) : new Frequency(0, first, second)));
        } else if (!ItemStack.isEmpty(carried)) {
            var next = current.sample(carried.getItemId(), side == 1);
            if (next != null && (next.equals(current) || replace(tuned(expected, next)))) side = 1 - side;
        }
        return true;
    }

    @Override
    protected void click(@Nonnull String button) {
        if (button.equals("First") || button.equals("Second")) {
            side = button.equals("First") ? 0 : 1;
            return;
        }
        int index = BUTTONS.indexOf(button);
        if (index < 0) {
            return;
        }
        if (index < KEYS * 2 && index % 2 == 1) {
            send(index / 2);
            return;
        }
        ItemStack next = index < KEYS * 2 ? select(expected, index / 2)
            : button.equals("Rename") ? named(expected, draft)
            : tuned(expected, index - KEYS * 2 + 1);
        if (replace(next) && !button.equals("Rename")) side = 0;
    }

    private boolean replace(ItemStack next) {
        var bar = hotbar(playerRef, world);
        if (bar != null && slot == bar.getActiveSlot() && !next.equals(expected)
            && bar.getInventory().replaceItemStackInSlot(slot, expected, next).succeeded()) {
            expected = next;
            noticeUntil = 0;
            return true;
        }
        return false;
    }

    private void send(int key) {
        var ref = playerRef.getReference();
        if (ref == null || !ref.isValid()) {
            return;
        }
        var body = ref.getStore().getComponent(ref, TransformComponent.getComponentType());
        if (body == null) {
            return;
        }
        var pos = body.getPosition();
        int px = (int) Math.floor(pos.x()), py = (int) Math.floor(pos.y()), pz = (int) Math.floor(pos.z());
        long now = world.getTick();
        if (RemoteControl.send(world, BlockPos.pack(px, py, pz), playerRef.getUuid(), expected, key)) {
            // The lamp and click are feedback only. Neither gates a new command.
            if (lastClick != now) {
                InstrumentUse.click(world, px, py, pz);
                lastClick = now;
            }
            litUntil[key] = now + Math.max(1, world.getTps() / 5);
            sends = key == lastKey && now < noticeUntil ? sends + 1 : 1;
            lastKey = key;
            notice = "Sent " + keyName(key) + " ×" + sends + "   /   " + currentLabel(key);
        } else {
            notice = "Key " + keyName(key) + " busy · Tap slower";
        }
        noticeUntil = now + world.getTps();
    }

    private String currentLabel(int key) {
        var tuning = frequency(expected, key);
        return tuning.paired() ? "Item pair" : tuning.label();
    }

    private void preview(short index, String id) {
        if (id.isEmpty()) samples.removeItemStackFromSlot(index, false);
        else samples.setItemStackForSlot(index, new ItemStack(id), false);
    }

    @Override
    protected void show(@Nonnull View view) {
        int selected = active(expected);
        var tuning = frequency(expected, selected);
        preview((short) 0, tuning.first());
        preview((short) 1, tuning.second());
        view.visible("#FirstActive", side == 0);
        view.visible("#SecondActive", side == 1);
        view.text("#FirstName", Frequency.name(tuning.first()));
        view.text("#SecondName", Frequency.name(tuning.second()));
        for (int i = 0; i < KEYS; i++) {
            String name = label(expected, i);
            view.text("#KeyText" + i, keyName(i) + (name.isEmpty() ? "" : "   " + name));
            view.text("#Frequency" + i, frequency(expected, i).paired() ? "••" : Reading.two(channel(expected, i)));
            view.visible("#Chosen" + i, i == selected);
        }
        for (int i = 1; i <= Instrument.CHANNELS; i++) {
            view.visible("#Tuned" + i, frequency(expected, selected).number() == i);
        }
    }

    @Override
    protected void showLive(@Nonnull View view) {
        view.text("#Active", world.getTick() < noticeUntil ? notice
            : "Key " + keyName(active(expected)) + "   /   " + currentLabel(active(expected)));
        for (int i = 0; i < KEYS; i++) {
            view.visible("#Sending" + i, world.getTick() < litUntil[i]);
        }
    }
}
