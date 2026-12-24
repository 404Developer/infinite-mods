package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import com.hytaleinfinite.circuitry.equipment.EquipmentInteraction;
import com.hytaleinfinite.circuitry.equipment.EquipmentWork;
import com.hytaleinfinite.circuitry.equipment.ToolHold;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.equipment.Equipment.*;
import static com.hytaleinfinite.selftest.EquipmentTests.item;
import static com.hytaleinfinite.selftest.EquipmentTests.tooltip;

/** Exercise the tools on the visitor's active hand with the real world clock and eye ray. */
record HeldToolTests(SelfTest test, World world, PretendPlayer player, InventoryComponent.Hotbar bar,
                     short slot, Vector3i face) {
    private static final long SAW_FULL = 8_040; // First Full reading on the 12,000 E cell.

    private ItemStack hand() {
        return bar.getInventory().getItemStack(slot);
    }

    private void hold(ItemStack stack) {
        bar.getInventory().setItemStackForSlot(slot, stack, false);
    }

    private boolean stroke() {
        return EquipmentInteraction.activate(world, player.ref(), InteractionType.Primary);
    }

    private Vector3i target() {
        var ref = player.ref().getReference();
        var look = TargetUtil.getLook(ref, ref.getStore());
        return EquipmentWork.target(world, look.getPosition(), look.getDirection());
    }

    private long emptyWarnings() {
        return player.messages().stream().filter("circuitry.equipment.empty"::equals).count();
    }

    void use(Runnable restore) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var before = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var items = bar.getInventory();
        short other = (short) ((slot + 1) % items.getCapacity());
        var saved = items.getItemStack(other);
        long warnings = emptyWarnings();
        int drill = EquipmentInteraction.strokeTicks(world, DRILL);
        int saw = EquipmentInteraction.strokeTicks(world, FORESTRY);
        int cut = 6 * drill;
        int held = cut + 3 * saw + drill + 1;
        int creative = continuous(sustain(sustain(held, DRILL), FORESTRY), other);
        test.later(creative, () -> Player.setGameMode(ref, GameMode.Creative, store));
        int forestry = creativeHold(creative, DRILL, 2, "Rock_Stone");
        int empty = creativeHold(forestry, FORESTRY, 5, "Wood_Oak_Trunk");
        test.later(empty, this::creativeMotor);
        int live = empty + beat(DRILL, 2) + 2;
        test.later(live, this::liveMotor);
        int finish = live + beat(DRILL, 3) + 4;
        test.later(finish, () -> {
            if (before != GameMode.Creative) {
                Player.setGameMode(ref, before, store);
            }
            if (ItemStack.isEmpty(saved)) {
                items.removeItemStackFromSlot(other, false);
            } else {
                items.setItemStackForSlot(other, saved, false);
            }
            restore.run();
        });
        if (before != GameMode.Adventure) {
            Player.setGameMode(ref, GameMode.Adventure, store);
        }
        hold(Equipment.toggle(item(DRILL, 3_400)));
        test.expect(target() == null && stroke() && Equipment.energy(hand()) == 3_398
                && (DRILL.id() + "_Low").equals(hand().getItemId()) && tooltip(hand(), "seam"),
            "spinning in air pays 2 E, crosses a charge band and retains seam mode");
        var replacement = item(FORESTRY, 800);
        items.setItemStackForSlot(other, replacement, false);
        bar.setActiveSlot((byte) other, ref, store);
        test.expect(!stroke() && replacement.equals(items.getItemStack(other)) && Equipment.energy(hand()) == 3_398,
            "changing the active hand cannot bypass the current stroke or charge either tool again");
        bar.setActiveSlot((byte) slot, ref, store);
        items.setItemStackForSlot(other, new ItemStack(BANK.id()), false);
        test.later(drill, () -> test.expect(stroke() && !stroke() && Equipment.energy(hand()) == 3_396 && tooltip(hand(), "seam"),
            "a held drill resumes on the next stroke and ignores a duplicate in the same tick"));
        // No more native callbacks after release. Leave a whole stroke idle before pressing again.
        test.later(3 * drill, () -> {
            test.expect(Equipment.energy(hand()) == 3_396, "releasing the drill stops the drain");
            hold(item(DRILL, 1));
            test.expect(stroke() && Equipment.energy(hand()) == 0 && DRILL.id().equals(hand().getItemId()),
                "one last partial charge runs one stroke and returns to the empty model");
        });
        for (int i : new int[]{4, 5}) {
            test.later(i * drill, () -> test.expect(!stroke() && Equipment.energy(hand()) == 0,
                "holding an empty Adventure drill cannot run the motor"));
        }
        test.later(cut, () -> {
            test.expect(emptyWarnings() == warnings + 1, "an empty held tool gives one reminder across repeated attempts");
            hold(item(FORESTRY, SAW_FULL));
            test.expect((FORESTRY.id() + "_Full").equals(hand().getItemId())
                    && target() == null && stroke() && Equipment.energy(hand()) == SAW_FULL - 5
                    && (FORESTRY.id() + "_Half").equals(hand().getItemId()) && tooltip(hand(), "single"),
                "the forestry motor starts in air, spends 5 E and refreshes its lamp and description");
        });
        test.later(cut + saw, () -> test.expect(stroke() && Equipment.energy(hand()) == SAW_FULL - 10 && tooltip(hand(), "single"),
            "a second forestry stroke has its own cadence and cost"));
        test.later(cut + 2 * saw, this::wood);
        test.later(cut + 3 * saw, () -> {
            var bank = items.getItemStack(other);
            test.expect(Equipment.of(bank) == BANK && Equipment.energy(bank) == 0 && tooltip(bank, "on"),
                "a new bank in an inactive hotbar slot gains a description meter without visiting the charger");
            underfunded();
        });
    }

    /** Independent expected deadlines. A 30 TPS drill pays at ticks 0, 8, 15, 23, 30 ... */
    private int beat(Equipment kind, int count) {
        int ticks = count * world.getTps();
        return kind == DRILL ? Math.ceilDiv(ticks, 4) : Math.ceilDiv(3 * ticks, 5);
    }

    /** Keep the original paid press alive across several deadlines, including a lamp change. */
    private int sustain(int start, Equipment kind) {
        boolean drill = kind == DRILL;
        int first = beat(kind, 1);
        int stop = beat(kind, drill ? 5 : 3);
        test.later(start, () -> {
            hold(drill ? Equipment.toggle(item(kind, 3_402)) : item(kind, SAW_FULL + 5));
            var motor = ToolHold.press(world, player.ref());
            if (!test.expect(motor != null && ToolHold.periodTicks(world, kind) == first
                    && Equipment.energy(hand()) == (drill ? 3_400 : SAW_FULL)
                    && motor.update(world, player.ref(), true) && ToolHold.press(world, player.ref()) == null,
                    kind + " starts once, pays one air stroke and refuses a second press on the same tick")) {
                return;
            }
            for (int t = 1; t < stop; t++) {
                int tick = t;
                test.later(t, () -> runTick(motor, kind, tick));
            }
            test.later(stop, () -> {
                var before = hand();
                test.expect(!motor.update(world, player.ref(), false) && !motor.update(world, player.ref(), true)
                        && before.equals(hand()),
                    kind + " release wins on the next payment tick and the old input stays released");
            });
        });
        return start + stop + 1;
    }

    private void runTick(ToolHold motor, Equipment kind, int tick) {
        boolean drill = kind == DRILL;
        int refill = beat(kind, 1) + 1;
        if (drill && tick == refill) {
            // The same item can pass from Low to Full through a real portable charging write.
            hold(Equipment.charged(hand(), Equipment.energy(hand()) + 3_304));
        }
        int contact = beat(FORESTRY, 2);
        boolean wood = !drill && tick == contact;
        long expected;
        if (wood) {
            test.place(face.x, face.y, face.z, "Wood_Oak_Trunk", Direction.UP);
            var quote = EquipmentWork.preview(world, hand(), face);
            test.expect(face.equals(target()) && quote.blocks() == 1 && quote.cost() > 0,
                "the running forestry tool acquires newly placed timber without another press");
            expected = SAW_FULL - 5 - quote.cost();
        } else if (drill) {
            expected = 3_400 + (tick >= refill ? 3_304 : 0) - 2L * (4 * tick / world.getTps());
        } else {
            expected = tick < beat(kind, 1) ? SAW_FULL : tick < contact ? SAW_FULL - 5 : Equipment.energy(hand());
        }
        boolean running = motor.update(world, player.ref(), true) && motor.update(world, player.ref(), true);
        String band = expected * 100 >= 67 * kind.capacity() ? "_Full"
            : expected * 100 >= 34 * kind.capacity() ? "_Half" : "_Low";
        if (!running || Equipment.energy(hand()) != expected || !(kind.id() + band).equals(hand().getItemId())
                || !tooltip(hand(), drill ? "seam" : "single")) {
            test.fail(kind + " held tick " + tick + " expected " + expected + " E in " + band
                + ", got " + Equipment.energy(hand()) + " E, running " + running);
        }
        if (wood) {
            test.expect(Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY
                    && Equipment.energy(hand()) == expected,
                "timber contact replaces one idle payment with its exact harvest bill");
            if (Blocks.type(world, face.x, face.y, face.z) != BlockType.EMPTY) {
                test.place(face.x, face.y, face.z, "air", Direction.UP);
            }
        }
    }

    private int continuous(int start, short other) {
        int swapTime = beat(DRILL, 1) + 2;
        // The second debit, including a refused harvest, starts its own player cooldown.
        int twoStrokes = beat(DRILL, 1) + EquipmentInteraction.strokeTicks(world, DRILL) + 1;
        test.later(start, () -> swap(other));
        test.later(start + swapTime, () -> swap(slot));
        int last = start + 2 * swapTime;
        test.later(last, () -> lastStroke(false));
        test.later(last + twoStrokes, () -> lastStroke(true));
        int refill = last + 2 * twoStrokes;
        test.later(refill, this::emptyAtPress);
        int stalled = refill + swapTime;
        test.later(stalled, this::stalled);
        return stalled + beat(DRILL, 3) + beat(DRILL, 1) + 2;
    }

    private void swap(short destination) {
        var ref = player.ref().getReference();
        var items = bar.getInventory();
        hold(item(DRILL, 800));
        var motor = ToolHold.press(world, player.ref());
        if (!test.expect(motor != null, "a paid drill is running before a hand change")) {
            return;
        }
        var saved = items.getItemStack(destination);
        var replacement = item(DRILL, 999);
        items.setItemStackForSlot(destination, replacement, false);
        if (destination != slot) {
            bar.setActiveSlot((byte) destination, ref, ref.getStore());
        }
        test.expect(!motor.update(world, player.ref(), true) && replacement.equals(items.getItemStack(destination)),
            "a different drill in " + (destination == slot ? "the same slot" : "another slot") + " stops the original press");
        bar.setActiveSlot((byte) slot, ref, ref.getStore());
        items.setItemStackForSlot(destination, saved, false);
        test.later(beat(DRILL, 1), () -> test.expect(!motor.update(world, player.ref(), true) && Equipment.energy(hand()) == 798,
            "restoring the original hand cannot revive the cancelled motor"));
    }

    private void lastStroke(boolean obstructed) {
        hold(item(DRILL, 3));
        var motor = ToolHold.press(world, player.ref());
        if (!test.expect(motor != null && Equipment.energy(hand()) == 1, "the motor has one last unit to spend")) {
            return;
        }
        test.later(beat(DRILL, 1), () -> {
            if (obstructed) {
                test.place(face.x, face.y, face.z, "Rock_Stone", Direction.UP);
                test.expect(face.equals(target()) && EquipmentWork.preview(world, hand(), face).cost() > 1,
                    "the next job is more expensive than the remaining charge");
            }
            test.expect(!motor.update(world, player.ref(), true) && Equipment.energy(hand()) == (obstructed ? 1 : 0)
                    && tooltip(hand(), "single") && (Blocks.type(world, face.x, face.y, face.z) != BlockType.EMPTY) == obstructed,
                obstructed ? "an unaffordable cut stops without a debit or broken block"
                    : "the last partial air payment stops the Adventure loop on the same tick");
            if (obstructed) {
                test.place(face.x, face.y, face.z, "air", Direction.UP);
            }
            hold(Equipment.charged(hand(), 500));
            test.expect(!motor.update(world, player.ref(), true) && Equipment.energy(hand()) == 500,
                "recharging a stopped drill cannot restart it without another press");
        });
    }

    private void emptyAtPress() {
        hold(item(DRILL, 1));
        var motor = ToolHold.press(world, player.ref());
        if (test.expect(motor != null && Equipment.energy(hand()) == 0, "the first press may also use the very last unit")) {
            hold(Equipment.charged(hand(), 700));
            test.expect(!motor.update(world, player.ref(), true) && Equipment.energy(hand()) == 700,
                "a same-tick refill before the first update cannot revive an exhausted Adventure press");
        }
    }

    private void stalled() {
        hold(item(DRILL, 800));
        var motor = ToolHold.press(world, player.ref());
        if (!test.expect(motor != null, "a drill starts before a gap in callbacks")) {
            return;
        }
        int late = beat(DRILL, 3);
        test.later(late, () -> test.expect(motor.update(world, player.ref(), true) && Equipment.energy(hand()) == 796,
            "missing several ticks never bills several strokes at once"));
        test.later(late + 1, () -> {
            test.expect(motor.update(world, player.ref(), true) && Equipment.energy(hand()) == 796,
                "a delayed stroke is followed by a normal cooldown");
            motor.release();
        });
        test.later(late + beat(DRILL, 1), () -> test.expect(!motor.update(world, player.ref(), true) && Equipment.energy(hand()) == 796,
            "explicit cancellation leaves no work behind at the next deadline"));
    }

    /** Send one press through the loaded interaction and let the world driver run the motor. */
    private void liveMotor() {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        hold(item(DRILL, 3_402));
        var type = InteractionType.Primary;
        var root = HeldToolAssetTests.binding(hand(), type);
        var managers = InteractionModule.get().getInteractionManagerComponent();
        boolean[] started = {false};
        store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (chunk.getReferenceTo(i).equals(ref)) {
                    var manager = chunk.getComponent(i, managers);
                    var context = InteractionContext.forInteraction(manager, ref, type, buffer);
                    started[0] = manager.tryStartChain(ref, buffer, type, context, root);
                }
            }
        });
        test.expect(started[0], "the visitor can start the loaded drill interaction");
        test.later(beat(DRILL, 1) + 3, () -> {
            var manager = store.getComponent(ref, managers);
            var chain = manager.getChains().values().stream()
                .filter(c -> c.getType() == type && c.getInitialRootInteraction() == root).findFirst().orElse(null);
            test.expect(chain != null && Equipment.energy(hand()) == 3_398,
                "one native motor pays twice across a charge band, left " + Equipment.energy(hand()) + " E"
                    + (chain == null ? " without a live chain" : " at " + chain.getOperationCounter()
                        + " " + chain.getClientState() + "/" + chain.getServerState()));
            if (chain != null) {
                manager.cancelChains(chain);
            }
        });
        test.later(beat(DRILL, 3) + 1, () -> test.expect(Equipment.energy(hand()) == 3_398,
            "cancelling the native motor stops payments, left " + Equipment.energy(hand()) + " E"));
    }

    private void creativeMotor() {
        hold(item(DRILL, 1));
        var motor = ToolHold.press(world, player.ref());
        if (!test.expect(motor != null && Equipment.energy(hand()) == 0 && motor.update(world, player.ref(), true),
                "the same Creative hold survives crossing to the uncharged model")) {
            return;
        }
        test.later(beat(DRILL, 1), () -> {
            test.expect(motor.update(world, player.ref(), true) && Equipment.energy(hand()) == 0,
                "Creative keeps running at zero charge without creating energy");
            motor.release();
        });
    }

    /** A held tool spends charge in Creative air, but a real cut stays free, even on an empty cell. */
    private int creativeHold(int start, Equipment kind, int cost, String block) {
        int ticks = EquipmentInteraction.strokeTicks(world, kind);
        int remaining = 1_000 - 2 * cost;
        test.later(start, () -> {
            hold(item(kind, 1_000));
            creativeAir(kind, 1_000, 1_000 - cost);
        });
        test.later(start + ticks, () -> creativeAir(kind, 1_000 - cost, remaining));
        test.later(start + 3 * ticks, () -> {
            test.expect(Equipment.energy(hand()) == remaining && tooltip(hand(), "single"),
                "releasing the Creative " + kind + " leaves the displayed " + remaining + " E untouched");
            creativeCut(kind, block, remaining);
        });
        test.later(start + 4 * ticks, () -> {
            hold(item(kind, 1));
            creativeAir(kind, 1, 0);
        });
        test.later(start + 5 * ticks, () -> creativeAir(kind, 0, 0));
        test.later(start + 6 * ticks, () -> creativeCut(kind, block, 0));
        return start + 7 * ticks;
    }

    private void creativeAir(Equipment kind, int before, int expected) {
        test.expect(Equipment.energy(hand()) == before && target() == null && stroke() && Equipment.of(hand()) == kind
                && Equipment.energy(hand()) == expected && tooltip(hand(), "single"),
            "Creative " + kind + " in air updates the description from " + before + " to " + expected + " E");
    }

    private void creativeCut(Equipment kind, String block, int energy) {
        test.place(face.x, face.y, face.z, block, Direction.UP);
        test.expect(face.equals(target()) && EquipmentWork.preview(world, hand(), face).blocks() == 1
                && stroke() && Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY
                && Equipment.of(hand()) == kind && Equipment.energy(hand()) == energy && tooltip(hand(), "single"),
            "Creative " + kind + " harvests " + block + " while retaining " + energy + " E");
        if (Blocks.type(world, face.x, face.y, face.z) != BlockType.EMPTY) {
            test.place(face.x, face.y, face.z, "air", Direction.UP);
        }
    }

    private void wood() {
        test.place(face.x, face.y, face.z, "Wood_Oak_Trunk", Direction.UP);
        var job = EquipmentWork.preview(world, hand(), face);
        test.expect(face.equals(target()) && job.blocks() == 1 && job.cost() > 0 && stroke()
                && Blocks.type(world, face.x, face.y, face.z) == BlockType.EMPTY
                && Equipment.energy(hand()) == SAW_FULL - 10 - job.cost(),
            "a held forestry tool reaching timber pays exactly the live harvest quote without an air surcharge");
    }

    private void underfunded() {
        test.place(face.x, face.y, face.z, "Rock_Stone", Direction.UP);
        long cost = EquipmentWork.preview(world, item(DRILL, 1_000), face).cost();
        hold(item(DRILL, cost - 1));
        test.expect(face.equals(target()) && cost > 0 && !stroke() && Equipment.energy(hand()) == cost - 1
                && Blocks.type(world, face.x, face.y, face.z) != BlockType.EMPTY,
            "an unaffordable cut leaves the full block and the last charge untouched");
        test.place(face.x, face.y, face.z, "air", Direction.UP);
    }
}
