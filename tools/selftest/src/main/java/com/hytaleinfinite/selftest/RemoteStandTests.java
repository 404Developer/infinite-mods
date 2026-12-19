package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.instruments.RemoteStand;
import com.hytaleinfinite.signals.SignalPlacement;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

record RemoteStandTests(SelfTest test, World world, Vector3i stand) {
    void run(PretendPlayer player, ItemStack handset, Runnable then) {
        if (!"remote".equals(System.getProperty("infinite.test"))) {
            trial(player, handset, null, then);
            return;
        }
        var guest = new PretendPlayer(2);
        guest.join();
        test.when(guest::hasJoined, 45 * world.getTps(), () -> {
            if (!test.expect(guest.hasJoined(), "a second control operator joins")) {
                then.run();
                return;
            }
            guest.keepUp(true);
            guest.stand(stand.x + 1.5, stand.y, stand.z - 1.5);
            trial(player, handset, guest, then);
        });
    }

    private void trial(PretendPlayer visitor, ItemStack handset, PretendPlayer guest, Runnable then) {
        int x = stand.x, y = stand.y, z = stand.z;
        var ref = visitor.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var inventory = bar.getInventory();
        short slot = bar.getActiveSlot();
        test.place(x, y, z, Instruments.STAND, UP);
        test.place(x + 1, y - 1, z, "Rock_Stone", UP);
        test.expect(Blocks.place(world, x + 1, y, z, "Signals_Comparator", SignalPlacement.along(1, 0)),
            "put a comparator beside the stand");
        test.place(x + 2, y, z, "Signals_Display", UP);
        visitor.stand(x + .5, y, z - 1.5);
        test.later(6, () -> {
            test.expect(RemoteStand.use(world, ref, stand, false) != null && ItemStack.isEmpty(inventory.getItemStack(slot))
                && handset.equals(Instrument.at(world, x, y, z).displayItem()), "mount the one preset handset");
            var saved = Instrument.CODEC.decode(Instrument.CODEC.encode(Instrument.at(world, x, y, z)));
            test.expect(handset.equals(saved.displayItem()) && saved.output() == 0, "save a mounted handset without an operator");
            RemoteStand.use(world, ref, stand, false);
            visitor.input("Kinetic_Remote_A", InputActionTrigger.Started);
        });
        test.later(13, () -> {
            test.expect("On".equals(Blocks.state(world, x, y, z)) && SignalInputs.level(world, x + 2, y, z) == 15
                && Instrument.at(world, x, y, z - 4).output() == 15, "operator lights comparator and holds a remote key");
            if (guest != null) {
                var other = guest.ref().getReference();
                var hand = other.getStore().getComponent(other, InventoryComponent.Hotbar.getComponentType());
                if (hand.getActiveSlot() < 0) hand.setActiveSlot((byte) 0, other, other.getStore());
                test.expect("Stand in use".equals(RemoteStand.use(world, other, stand, false))
                    && "Stand in use".equals(RemoteStand.use(world, other, stand, true)), "a second operator cannot claim or retrieve an active handset");
            }
            visitor.stand(x + 8.5, y, z + .5);
        });
        test.later(20, () -> {
            test.expect(SignalInputs.level(world, x + 2, y, z) == 15 && Instrument.at(world, x, y, z).output() == 0
                && Instrument.at(world, x, y, z - 4).output() == 0,
                "walking away releases the operator and key while the comparator still sees the mounted handset");
            visitor.input("Kinetic_Remote_A", InputActionTrigger.Completed);
            visitor.stand(x + .5, y, z - 1.5);
            var next = guest == null ? ref : guest.ref().getReference();
            RemoteStand.use(world, next, stand, false);
            test.expect(Instrument.at(world, x, y, z).output() == 15, "a free console can be taken over");
            RemoteStand.use(world, next, stand, false);
            test.expect(Instrument.at(world, x, y, z).output() == 0, "another F releases the desk");
            RemoteStand.use(world, ref, stand, true);
            test.expect(handset.equals(inventory.getItemStack(slot)) && Instrument.at(world, x, y, z).displayItem() == null,
                "the owner can recover the remote with both key settings intact");
        });
        test.later(27, () -> {
            test.expect(SignalInputs.level(world, x + 2, y, z) == 0, "retrieving the remote clears the comparator");
            for (int dx = 0; dx <= 2; dx++) test.place(x + dx, y, z, "air", UP);
            test.place(x + 1, y - 1, z, "air", UP);
            new DisplayPlacementTests(test, world, stand).run(visitor, then);
        });
    }
}
