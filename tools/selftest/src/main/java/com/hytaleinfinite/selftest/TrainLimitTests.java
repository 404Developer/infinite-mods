package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.Railways;
import com.hytaleinfinite.kinetic.rail.TimetablePage;
import java.util.Arrays;
import org.bson.BsonDocument;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** The rail span includes reserved gaps. Only paid frames count toward the separate bogie limit. */
record TrainLimitTests(SelfTest test, World world, int x, int y, int z) {
    private static final RotationTuple EASTBOUND = Arrays.stream(RotationTuple.VALUES)
        .filter(r -> Direction.of(Blocks.rotate(r, 0, 1, 0)) == UP && Direction.of(Blocks.rotate(r, 0, 0, -1)) == EAST)
        .findFirst().orElseThrow();

    private void settings(String json, int length, int frames) {
        var config = KineticSettings.CODEC.decode(BsonDocument.parse(json), new ExtraInfo());
        var copy = KineticSettings.CODEC.decode(KineticSettings.CODEC.encode(config, new ExtraInfo()), new ExtraInfo());
        test.expect(copy.maxTrainLength() == length && copy.maxTrainBogies() == frames,
            "train assembly settings round-trip as " + length + " rails and " + frames + " paid frames");
    }

    void schedule(boolean tuning) {
        test.step(1, () -> {
            settings("{}", 128, 20);
            settings("{MaxTrainLength:-1, MaxTrainBogies:0}", 5, 1);
            settings("{MaxTrainLength:153, MaxTrainBogies:21}", 153, 21);
            settings("{MaxTrainLength:1000, MaxTrainBogies:1000}", 512, 200);
            var config = KineticSettings.current();
            test.expect(config.maxTrainLength() == (tuning ? 512 : 128) && config.maxTrainBogies() == (tuning ? 200 : 20),
                "the running server reads both assembly settings");
        });
        int span = tuning ? 514 : 133;
        for (int begin = 0; begin < span; begin += 32) {
            int from = begin;
            test.step(90 + begin / 8, () -> {
                lay(0, from, Math.min(from + 32, span));
                if (tuning) {
                    if (from < 204) lay(5, from, Math.min(from + 32, 204));
                    lay(8, from, Math.min(from + 32, span));
                }
            });
        }
        if (tuning) {
            test.step(172, this::manyFrames);
            test.step(182, this::longTrain);
        } else test.step(124, this::olderTrain);
    }

    private void lay(int row, int from, int limit) {
        boolean placed = true;
        for (int i = from; i < limit; i++) {
            int xx = x + i, zz = z + row;
            Blocks.place(world, xx, y - 1, zz, "Rock_Stone", UP);
            int kind = row == 8 && i == 1 ? Rail.STOP : Rail.STRAIGHT;
            placed &= Blocks.place(world, xx, y, zz, Railways.STANDARD_TRACK.get(kind), EASTBOUND);
        }
        test.expect(placed, "lay the assembly line at " + row + " from rail " + from);
    }

    private long pos(int row, int i) { return BlockPos.pack(x + i, y, z + row); }
    private Rail rail(int row, int i) { return Rail.at(world, x + i, y, z + row); }

    private ItemStack frame(int lot, boolean large) {
        return new ItemStack(CartWorks.bogie(Rail.STANDARD, large)).withMetadata("AssemblyLot", Codec.INTEGER, lot);
    }

    private boolean use(int row, int i, ItemStack held, RailOrders.Result expected, ItemStack left) {
        var hand = new SimpleItemContainer((short) 1);
        if (held != null) hand.setItemStackForSlot((short) 0, held);
        var actual = RailOrders.use(world, x + i, y, z + row, hand, (short) 0, expected == PARKED || expected == RECOVERED);
        var remaining = hand.getItemStack((short) 0);
        return test.expect(expected == actual && (left == null ? ItemStack.isEmpty(remaining) : left.equals(remaining)),
            "assembly lane " + row + " at " + i + " expects " + expected + " and exact payment · " + actual);
    }

    private void manyFrames() {
        if (!use(5, 201, frame(0, false), PARKED, null)) return;
        for (int i = 1; i < 200; i++)
            if (!use(5, 202 - i, frame(i, false), COUPLED, null)) return;
        var spare = frame(200, false);
        use(5, 2, spare, FULL, spare);
        test.expect(!rail(5, 1).occupied() && rail(5, 2).length() == 200 && rail(5, 2).index() == 199,
            "two hundred short frames fit and the next remains in hand with track to spare");
        SavedTrain.reload(world, pos(5, 2));
        use(5, 2, null, RECOVERED, frame(199, false));
        test.expect(rail(5, 201).length() == 199, "withdraw the final saved bogie once");
    }

    private void longTrain() {
        // 170 long frames, with a short frame at each end, span exactly 512 rails.
        if (!use(0, 512, frame(0, false), PARKED, null)) return;
        int end = 512;
        for (int i = 1; i <= 170; i++) {
            if (!use(0, end, frame(i, true), COUPLED, null)) return;
            end -= i == 1 ? 2 : 3;
        }
        var extra = frame(171, true);
        use(0, end, extra, FULL, extra);
        test.expect(!rail(0, 0).occupied() && !rail(0, 1).occupied() && !rail(0, 2).occupied(),
            "a rejected 513th rail leaves no partial reservation");
        if (!use(0, end, frame(171, false), COUPLED, null)) return;
        for (int i : new int[]{512, 385, 256, 2, 1}) SavedTrain.reload(world, pos(0, i));
        test.expect(rail(0, 512).length() == 512 && rail(0, 1).index() == 511 && rail(0, 2).spacer()
            && frame(171, false).equals(rail(0, 1).frame()), "all 512 positions including the final gap survive a save");
        use(0, 1, null, RECOVERED, frame(171, false));
        test.expect(rail(0, 512).length() == 510 && !rail(0, 1).occupied() && !rail(0, 2).occupied(),
            "withdraw the long train's last frame and free precisely its reserved gap");
    }

    /** Mark through the station menu, walk to the other end and check both sides together. */
    void mark(PretendPlayer player, Runnable finish) {
        var ref = player.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var old = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, ref, ref.getStore());
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(RailDispatch.TIMETABLE), false);
        player.keepUp(true);
        var station = new Vector3i(x + 1, y, z + 8);
        Runnable open = () -> {
            player.stand(x + 1.5, y + 1, z + 8.5);
            var page = TimetablePage.open(player.ref(), world, station, true);
            if (test.expect(page != null, "open the custom-length assembly line")) player.open(page);
        };
        open.run();
        test.later(5, () -> player.click("Assembly"));
        test.later(10, () -> {
            player.dismiss();
            for (int i : new int[]{1, 0, 512, 513}) {
                player.stand(x + i + .5, y + 1, z + 8.5);
                var kit = new SimpleItemContainer((short) 1);
                kit.setItemStackForSlot((short) 0, new ItemStack(CartWorks.CASING));
                var result = RailOrders.use(world, x + i, y, z + 8, kit, (short) 0, false, player.ref());
                test.expect(result == (i == 513 ? NEED_STOP : PARKED) && kit.isEmpty() == (i != 513),
                    "the station marks at most 512 rails including the stop · " + i + " · " + result);
            }
        });
        test.later(15, open);
        test.later(20, () -> player.click("Assembly"));
        test.later(25, () -> {
            test.expect(player.text("Current").contains("3 marked"), "retain paid casings on both sides of the station");
            player.click("Whole");
        });
        test.later(30, () -> {
            test.expect(player.text("Notice").contains("512 rails") && rail(8, 0).length() == 1
                && rail(8, 1).length() == 1 && rail(8, 512).length() == 1 && !rail(8, 2).occupied(),
                "an overlong station project leaves all paid frames separate · " + player.text("Notice"));
            if (player.hasPage()) player.dismiss();
            bar.getInventory().setItemStackForSlot(slot, old, false);
            if (active < 0) bar.setActiveSlot(active, ref, ref.getStore());
            finish.run();
        });
    }

    private void olderTrain() {
        if (!use(0, 131, frame(0, false), PARKED, null) || !use(0, 1, frame(1, false), PARKED, null)) return;
        SavedTrain.spaced(world, pos(0, 131), EAST, 131);
        test.expect(rail(0, 131).length() == 131 && rail(0, 1).index() == 130 && rail(0, 2).spacer(),
            "a server with a 128-rail rule can still load a longer train");
        var extra = frame(2, false);
        use(0, 1, extra, FULL, extra);
        use(0, 1, null, RECOVERED, frame(1, false));
        test.expect(rail(0, 131).length() == 1 && !rail(0, 2).occupied() && !rail(0, 130).occupied(),
            "an older train may be shortened but cannot grow past the current assembly limit");
    }
}
