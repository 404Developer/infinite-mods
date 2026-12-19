package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.PostOffice;
import com.hytaleinfinite.kinetic.freight.StockMarket;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import java.util.List;

/** A real chunk removal at the edge of the stock test area, outside the pinned sections. */
record FreightStreamingTests(SelfTest test, World world, int x, int y, int z) {
    private void load(Runnable ready, Runnable done) {
        var future = world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x, y, z);
        test.when(future::isDone, 20 * world.getTps(), () -> {
            if (!test.expect(future.isDone() && !future.isCompletedExceptionally() && future.join() != null
                    && future.join().isValid(), "load the far Postbox section")) {
                done.run();
                return;
            }
            var ref = future.join();
            var store = world.getChunkStore().getStore();
            var section = store.getComponent(ref, ChunkSection.getComponentType());
            section.resetActiveTimer();
            var nonTicking = ChunkStore.REGISTRY.getNonTickingComponentType();
            if (store.getComponent(ref, nonTicking) != null) store.tryRemoveComponent(ref, nonTicking);
            test.later(2, ready);
        });
    }

    private long pos() { return BlockPos.pack(x, y, z); }

    private void build() {
        test.place(x, y, z, "Kinetic_Postbox", Direction.UP);
        Freight.at(world, x, y, z).address("Last stop");
    }

    private void supplier() {
        Blocks.place(world, x + 4, y, z, "Kinetic_Packager", RotationTuple.NONE);
        Blocks.place(world, x + 4, y, z + 1, ItemVault.BLOCK, RotationTuple.NONE);
        Blocks.place(world, x + 4, y + 1, z, "Kinetic_Stock_Link", RotationTuple.NONE);
    }

    private void connect() {
        test.expect(Freight.at(world, x + 4, y + 1, z).pair(new java.util.UUID(92, 1)),
            "connect the new supply to the numbered network");
        com.hytaleinfinite.api.world.BlockEntities.markChanged(world, x + 4, y + 1, z);
    }

    private StockMarket gauge() { return StockMarket.at(world, x + 4, y, z - 2); }

    private String action(String name) {
        var hand = new SimpleItemContainer((short) 1);
        hand.setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick"));
        return gauge().act(world, x + 4, y, z - 2, hand, (short) 0, new java.util.UUID(92, 1), name, 0);
    }

    void run(Runnable done) {
        load(() -> {
            build();
            test.place(x, y, z - 2, "Kinetic_Delivery_Port", Direction.UP);
            supplier();
            test.place(x + 4, y, z - 2, "Kinetic_Factory_Gauge", Direction.UP);
            test.later(4, () -> {
                ItemVault.at(world, x + 4, y, z + 1).insert(new ItemStack("Ingredient_Stick", 5), false);
                connect();
                var owner = new java.util.UUID(92, 1);
                test.expect(gauge().leaveGroup(owner),
                    "connect the gauge to the numbered network");
                action("Sample");
                action("Scope");
                action("Enable");
            });
            test.later(36, () -> {
                test.expect(gauge().current() == 5 && !gauge().incomplete(), "read the complete supplier network at a section boundary");
                unload(done);
            });
        }, done);
    }

    private void unload(Runnable done) {
        var ref = Blocks.sectionRef(world, x, y, z);
        var section = ref == null ? null : world.getChunkStore().getStore().getComponent(ref, ChunkSection.getComponentType());
        if (!test.expect(section != null && !section.shouldKeepLoaded(), "the mail section is free to unload")) {
            done.run();
            return;
        }
        var parcel = Parcel.seal(List.of(new ItemStack("Ingredient_Stick")), "Hub 2");
        test.expect(ItemLookup.find(world, x, y, z, Direction.UP).insert(parcel, false) == 1,
            "put a sealed letter in the outgoing tray before the mail section sleeps");
        world.getChunkStore().removeSection(ref, RemoveReason.UNLOAD);
        var letter = Parcel.seal(List.of(new ItemStack("Ingredient_Stick", 2)), "Last stop");
        test.expect("Last stop".equals(PostOffice.offlineAddress(world, pos()))
            && PostOffice.receive(world, pos(), letter, true) && PostOffice.of(world).waiting(pos()) == 0
            && !PostOffice.receive(world, pos(), Parcel.seal(List.of(new ItemStack("Ingredient_Stick")), "Elsewhere"), false),
            "the offline route still checks addresses and a simulation reserves nothing");
        test.expect("Network unloaded".equals(action("Request")) && gauge().incomplete() && gauge().pending() == 0,
            "a sleeping supplier cannot trigger a replacement order or a false zero count");
        action("NextNetwork");
        test.expect("Monitoring network".equals(action("Request")) && !gauge().incomplete(),
            "a different network is not held by an unrelated missing warehouse");
        action("PrevNetwork");
        var port = ItemLookup.find(world, x, y, z - 2, null);
        test.expect(port != null && port.insert(letter, false) == 1, "a delivery port can send into the offline section");
        test.later(50, () -> verify(putAway(), letter, done));
    }

    private boolean putAway() {
        return PostOffice.of(world).waiting(pos()) == 1 && Freight.at(world, x, y, z - 2).contents().isEmpty();
    }

    private void verify(boolean delivered, ItemStack letter, Runnable done) {
        test.expect(gauge().incomplete() && gauge().status().equals("Network unloaded"), "the gauge stays unknown without loading remote storage");
        test.expect(delivered, "one flight transferred ownership to the saved tray without a chunk ticket");
        for (int i = 1; i < Freight.MAIL_SLOTS; i++) PostOffice.receive(world, pos(), letter, false);
        var encoded = PostOffice.CODEC.encode(PostOffice.of(world).clone(), new ExtraInfo());
        var saved = PostOffice.CODEC.decode(encoded, new ExtraInfo());
        test.expect(saved.outgoing(pos(), "Hub *") && !saved.outgoing(pos(), "Dock *"),
            "a sleeping Postbox advertises only its outgoing destination hints to trains");
        test.expect(saved.waiting(pos()) == Freight.MAIL_SLOTS && !PostOffice.receive(world, pos(), letter, false)
            && Blocks.sectionRef(world, x, y, z) == null, "save and restore eighteen mail items without loading the Postbox");
        load(() -> {
            // A forced section removal in the scratch world discards its unsaved block data.
            if (Freight.at(world, x, y, z) == null) build();
            boolean rebuilt = Freight.at(world, x + 4, y + 1, z) == null;
            if (rebuilt) supplier();
            test.later(4, () -> {
                if (rebuilt) connect();
                var vault = ItemVault.at(world, x + 4, y, z + 1);
                vault.extract(5, s -> true, false);
                vault.insert(new ItemStack("Ingredient_Stick", 7), false);
            });
            test.later(38, () -> {
                var link = Freight.at(world, x + 4, y + 1, z);
                test.expect(link.stockGroup() == null && link.network() == 1,
                    "preserve an explicit public network across unload · " + link.networkLabel() + " · rebuilt " + rebuilt);
                test.expect(!gauge().incomplete() && gauge().current() == 7, "a returning network automatically measures live stock again · "
                    + gauge().status() + " · " + gauge().current() + " · " + gauge().networkLabel() + " · " + link.ledger(world, x + 4, y + 1, z));
                ItemVault.at(world, x + 4, y, z + 1).extract(7, s -> true, false);
                for (var offset : new int[][] {{1, 0}, {0, 0}, {0, 1}, {0, -2}})
                    test.place(x + 4, y + offset[0], z + offset[1], "air", Direction.UP);
                var incoming = ItemLookup.find(world, x, y, z, null);
                boolean exact = PostOffice.of(world).waiting(pos()) == 0 && incoming != null;
                if (incoming != null) for (int i = 0; i < Freight.MAIL_SLOTS; i++)
                    exact &= letter.equals(incoming.extract(1, Parcel::box, false));
                test.expect(exact && incoming.extract(1, Parcel::box, false) == null, "reloading the Postbox releases every letter exactly once");
                test.place(x, y, z - 2, "air", Direction.UP);
                test.place(x, y, z, "air", Direction.UP);
                done.run();
            });
        }, done);
    }
}
