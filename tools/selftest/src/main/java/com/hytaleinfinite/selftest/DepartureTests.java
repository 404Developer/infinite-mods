package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.instruments.Frequency;
import com.hytaleinfinite.kinetic.instruments.Instrument;
import com.hytaleinfinite.kinetic.instruments.InstrumentUse;
import com.hytaleinfinite.kinetic.instruments.Instruments;
import com.hytaleinfinite.kinetic.rail.CartWorks;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailDispatch;
import com.hytaleinfinite.kinetic.rail.RailOrders;
import com.hytaleinfinite.kinetic.rail.RailSchedule;
import com.hytaleinfinite.kinetic.rail.RailWait;
import com.hytaleinfinite.kinetic.rail.Railways;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.kinetic.rail.RailSchedule.Action.VISIT;
import static com.hytaleinfinite.kinetic.rail.RailWait.Comparison.AT_LEAST;
import static com.hytaleinfinite.kinetic.rail.RailWait.Kind.*;

/** Independent departures measured at the station and again at the destination. */
record DepartureTests(SelfTest test, World world, int x, int y, int z, int remote) {
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String COG = "Kinetic_Cogwheel";
    private static final Frequency RADIO = new Frequency(0, SHAFT, COG);
    // Earliest departure in seconds. A negative time means the station must keep the train.
    private static final int[] LEAVE = {-1, -1, 0, 8, 3, 10, 12, -1, 0, 8, -1, 3, -1, 0};

    int schedule() {
        int start = 18, rate = world.getTps();
        test.step(3, this::build);
        test.step(9, this::tune);
        test.step(start, this::dispatch);
        test.step(start + 3 * rate, () -> power(true));
        test.step(start + 4 * rate, () -> {
            test.expect(Instrument.at(world, x, y, z + 13).output() == 0,
                "the station network leaves an ordinary distant wireless receiver off");
            power(false);
        });
        test.step(start + 5 * rate, () -> reload(3, 9));
        test.step(start + 7 * rate, () -> pulse(true));
        test.step(start + 7 * rate + 10, () -> pulse(false));
        test.step(start + 8 * rate, () -> reload(5, 6, 12));
        boolean[] departed = new boolean[LEAVE.length];
        for (int n = 1; n <= 17 * rate; n++) {
            int elapsed = n;
            test.step(start + n, () -> {
                for (int line = 0; line < LEAVE.length; line++) {
                    if (departed[line]) continue;
                    Rail stop = Rail.at(world, px(line), y, pz(line));
                    if (stop != null && stop.occupied()) continue;
                    departed[line] = true;
                    int due = LEAVE[line] * rate;
                    test.expect(due >= 0 && elapsed >= due && elapsed < due + 2 * rate,
                        "departure " + line + " cleared after " + elapsed + " ticks, due " + due);
                }
            });
        }
        test.step(start + 17 * rate + 1, () -> {
            for (int i = 0; i < LEAVE.length; i++) {
                var from = Rail.at(world, px(i), y, pz(i));
                var to = Rail.at(world, px(i), y, pz(i) - 6);
                boolean go = LEAVE[i] >= 0;
                test.expect(departed[i] == go && from.occupied() != go && to.parked() == go,
                    "departure " + i + (go ? " reached the destination" : " stays at the origin"));
            }
        });
        test.step(start + 17 * rate + 4, this::clear);
        return start + 17 * rate + 5;
    }

    private int px(int i) { return x + 4 * (i % 7); }
    private int pz(int i) { return z + 8 + 15 * (i / 7); }

    private void build() {
        for (int i = 0; i < LEAVE.length; i++) {
            for (int j = 0; j <= 6; j++) {
                int kind = j == 0 || j == 6 ? Rail.STOP : Rail.STRAIGHT;
                test.expect(Blocks.place(world, px(i), y, pz(i) - j, Railways.TRACK.get(kind), RotationTuple.NONE),
                    "lay departure track " + i + " joint " + j);
            }
        }
        for (int off : new int[]{0, 4}) test.place(remote, y, z + off, Instruments.WIRELESS, EAST);
        test.place(x, y, z + 13, Instruments.WIRELESS, EAST);
    }

    private void tune() {
        test.expect(Instruments.tune(world, remote, y, z, RADIO)
            && Instruments.tune(world, remote, y, z + 4, Frequency.numbered(16))
            && Instruments.tune(world, x, y, z + 13, RADIO)
            && InstrumentUse.adjust(world, x, y, z + 13, false, null, false) != null
            && Instrument.at(world, x, y, z + 13).receiving(),
            "pair dispatch links and a local receiver more than a normal link range apart");
    }

    private void power(boolean high) {
        for (int off : new int[]{0, 4}) test.place(remote - 1, y, z + off, high ? "Signals_Constant" : "air", UP);
    }

    private void pulse(boolean high) {
        for (int line : new int[]{5, 6, 12}) test.place(px(line) - 1, y, pz(line), high ? "Signals_Constant" : "air", UP);
    }

    private void use(int line, ItemStack stack, RailOrders.Result expected) {
        var hand = new SimpleItemContainer((short) 1);
        short slot = 0;
        if (stack != null) hand.setItemStackForSlot(slot, stack);
        int tries = stack == null ? 1 : stack.getQuantity();
        do {
            var result = RailOrders.use(world, px(line), y, pz(line), hand, slot, expected == RailOrders.Result.PARKED);
            if (!test.expect(result == expected, "departure " + line + " " + expected + ", got " + result)) return;
        } while (--tries > 0 && expected == RailOrders.Result.LOADED && !ItemStack.isEmpty(hand.getItemStack(slot)));
        test.expect(ItemStack.isEmpty(hand.getItemStack(slot)), "departure " + line + " takes the entire stack");
    }

    private static RailWait waitFor(RailWait.Kind kind, int threshold) {
        return new RailWait(kind, AT_LEAST, threshold, "", false);
    }

    private void dispatch() {
        int max = new ItemStack(SHAFT).getItem().getMaxStack();
        var one = waitFor(STACKS, 1);
        var three = waitFor(DELAY, 3);
        var five = waitFor(DELAY, 5);
        var pulse = waitFor(PULSE, 0);
        for (int i = 0; i < LEAVE.length; i++) {
            long from = BlockPos.pack(px(i), y, pz(i));
            long to = BlockPos.pack(px(i), y, pz(i) - 6);
            test.expect(RailDispatch.name(world, from, "Source " + i)
                && RailDispatch.name(world, to, "Sink " + i), "name departure stations " + i);
            use(i, new ItemStack(CartWorks.CHEST), RailOrders.Result.PARKED);
            if (i <= 2 || i == 8 || i == 13) {
                use(i, new ItemStack(SHAFT, i == 2 ? max : i == 1 ? max - 1 : 1), RailOrders.Result.LOADED);
            } else if (i == 7) {
                for (int serial = 0; serial <= 1; serial++) {
                    use(i, new ItemStack(SHAFT, serial == 0 ? max / 2 : max - max / 2)
                        .withMetadata("Lot", Codec.INTEGER, serial), RailOrders.Result.LOADED);
                }
            }
            List<RailWait> rules = switch (i) {
                case 3 -> List.of(three, five);
                case 4 -> List.of(three, new RailWait(DELAY, AT_LEAST, 5, "", true));
                case 5 -> List.of(pulse, five, new RailWait(DELAY, AT_LEAST, 10, "", true));
                case 6 -> List.of(pulse);
                case 8 -> List.of(waitFor(ITEMS, 1));
                case 9 -> List.of(new RailWait(WIRELESS, AT_LEAST, 15, RADIO.code(), false), five);
                case 10 -> List.of(new RailWait(WIRELESS, AT_LEAST, 1, new Frequency(0, COG, SHAFT).code(), false));
                case 11 -> List.of(new RailWait(WIRELESS, AT_LEAST, 15, "16", false));
                case 12 -> List.of(pulse, pulse);
                case 13 -> List.of(waitFor(SLOTS, 1));
                default -> List.of(one);
            };
            String origin = i == 2 ? "{Source,Hub} ?" : "Source " + i;
            String target = i == 2 ? "Sink [1-3]" : "Sink " + i;
            var sheet = new RailSchedule(List.of(new RailSchedule.Visit(origin, VISIT, i == 6 ? 5 : 0, 100, rules),
                new RailSchedule.Visit(target, VISIT, 0)), false);
            var copy = RailSchedule.readCard(sheet.write(new ItemStack(RailDispatch.TIMETABLE)));
            test.expect(copy != null && copy.visits().equals(sheet.visits()) && RailDispatch.program(world, from, copy),
                "install departure rules from card " + i);
            use(i, null, RailOrders.Result.RELEASED);
        }
    }

    private void reload(int... lines) {
        var type = ChunkStore.REGISTRY.getData().getComponentType("KineticRail");
        for (int i : lines) {
            var rail = Rail.at(world, px(i), y, pz(i));
            var data = Rail.CODEC.encode(rail, new ExtraInfo());
            test.expect(rail.occupied() && data.equals(Rail.CODEC.encode(rail.clone(), new ExtraInfo()))
                && CabinGlueTests.reload(world, BlockPos.pack(px(i), y, pz(i)), type, null),
                "clone and reload the waiting train on line " + i);
        }
    }

    private void clear() {
        for (int i = 0; i < LEAVE.length; i++) for (int j = 0; j <= 6; j++)
            test.place(px(i), y, pz(i) - j, "air", UP);
        test.place(x, y, z + 13, "air", UP);
        for (int off : new int[]{0, 4}) test.place(remote, y, z + off, "air", UP);
    }
}
