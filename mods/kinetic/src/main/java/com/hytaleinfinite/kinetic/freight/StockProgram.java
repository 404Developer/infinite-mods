package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.WorldCache;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.freight.ProgramNotice.Problem;
import java.util.Arrays;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import javax.annotation.Nullable;

import static com.hytaleinfinite.kinetic.freight.ProgramNotice.note;

/** A builder's program belongs to the physical Stock Link. Persist progress with the next instruction,
 * so reopening the ledger or loading a chunk never starts an order over at line one. */
public final class StockProgram {
    private static final HytaleLogger LOG = HytaleLogger.forEnclosingClass();
    public static final int LINES = StockCode.LINES;
    public static final int WIDTH = StockCode.WIDTH;
    static final BuilderCodec<StockProgram> CODEC = BuilderCodec.builder(StockProgram.class, StockProgram::new)
        .append(new KeyedCodec<>("Lines", Codec.STRING_ARRAY), StockProgram::load, p -> p.lines.toArray(String[]::new))
        .documentation("One stock instruction per physical row.").add()
        .append(new KeyedCodec<>("Next", Codec.INTEGER), (p, v) -> p.row = Math.clamp(v, 1, LINES + 1), p -> p.row)
        .documentation("Next row, counting from one.").add()
        .append(new KeyedCodec<>("Value", Codec.INTEGER), (p, v) -> p.value = v, p -> p.value)
        .documentation("Saved counter or machine reading.").add()
        .append(new KeyedCodec<>("Registers", Codec.INT_ARRAY),
            (p, v) -> p.registers = Arrays.copyOf(v, StockCode.REGISTERS), p -> p.registers.clone())
        .documentation("Local integers A to Z retained alongside the counter across a reload.").add()
        .append(new KeyedCodec<>("Wait", Codec.INTEGER), (p, v) -> p.wait = Math.clamp(v, 0, 3600), p -> p.wait)
        .documentation("Remaining loaded seconds of a delay.").add()
        .append(new KeyedCodec<>("Running", Codec.BOOLEAN), (p, v) -> p.running = v, p -> p.running)
        .documentation("Resumes on the same link when enabled.").add()
        .build();

    public record State(List<String> lines, long revision, boolean running, int row, int value, String status) {}
    public record Edit(boolean saved, String message) {}

    private List<String> lines = List.of();
    @Nullable private List<StockCode.Line> code;
    private long revision = revision();
    private int row = 1, value, wait;
    private int[] registers = new int[StockCode.REGISTERS];
    private boolean running;
    @Nullable private ProgramNotice status;
    private long due;

    private StockProgram() {}

    private static final WorldCache<Long> LAST = new WorldCache<>();

    /** The tracker is sorted by position. Resume after the last serviced link so a tight loop at the
     * front of a busy world cannot monopolize the global budget. */
    static void run(World world, LongArrayList ready, int budget) {
        int count = ready.size();
        if (count == 0 || budget <= 0) return;
        Long last = LAST.get(world);
        int start = 0;
        if (last != null && count > budget) {
            int index = Arrays.binarySearch(ready.elements(), 0, count, last);
            start = index < 0 ? ~index : index + 1;
        }
        long pos = 0;
        for (int i = 0; i < Math.min(budget, count); i++) {
            pos = ready.getLong((start + i) % count);
            var link = FreightSystem.at(world, pos);
            if (link == null || link.program == null || !link.program.ready(world.getTick())) continue;
            link.program.advance(world, pos, link);
        }
        if (count > budget) LAST.put(world, pos);
    }

    private static long revision() { return ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE); }

    private void load(String[] source) {
        if (source.length > LINES || Arrays.stream(source).anyMatch(s -> s == null || s.length() > WIDTH)) return;
        lines = List.copyOf(Arrays.asList(source));
    }

    StockProgram copy() {
        var copy = new StockProgram();
        copy.lines = lines;
        copy.code = code;
        copy.row = row;
        copy.value = value;
        copy.registers = registers.clone();
        copy.wait = wait;
        copy.running = running;
        copy.status = status;
        return copy;
    }

    static void stop(Freight link, String reason) {
        if (link.program == null) return;
        var p = link.program;
        p.running = false;
        p.status = note(reason);
        p.revision = revision();
    }

    boolean current(World world, long pos, Freight link) {
        return running && link.program == this && FreightSystem.at(world, pos) == link
            && link.kind() == Freight.LINK && link.configurable(link.programmer())
            && !link.paused() && !link.reserving && KineticSettings.current().stockProgramBudget() > 0;
    }

    boolean ready(long tick) { return running && tick >= due; }

    void advance(World world, long pos, Freight link) {
        if (!ready(world.getTick()) || !current(world, pos, link)) return;
        int rate = Math.max(1, world.getTps());
        boolean resumed = due == 0 && wait > 0;
        due = world.getTick() + rate;
        if (resumed) return;
        try {
            if (wait > 0 && --wait > 0) return;
            if (code == null) code = StockCode.compile(lines);
            for (var line : code) {
                if (line.row() < row) continue;
                row = line.row();
                execute(world, pos, link, line.instruction(), rate);
                return;
            }
            finish(note("complete"));
        } catch (IllegalArgumentException problem) {
            finish(ProgramNotice.reason(problem).at(row));
        } catch (RuntimeException failure) {
            finish(note("deviceError").at(row));
            LOG.atWarning().withCause(failure).log("Stopped stock program at %d on line %d", pos, row);
        } finally {
            if (link.program == this && FreightSystem.at(world, pos) == link) FreightSystem.changed(world, pos);
        }
    }

    private void finish(ProgramNotice message) {
        running = false;
        wait = 0;
        status = message;
    }

    int resolve(StockCode.Operand operand) {
        return operand.get(value, registers);
    }

    /** Integer operations saturate at the counter limits, including MIN_VALUE divided by -1. */
    private void calculate(StockCode.Kind kind, int number) {
        long left = value;
        long result = switch (kind) {
            case SET -> number;
            case ADD -> left + number;
            case SUB -> left - number;
            case MUL -> left * number;
            case DIV -> left / number;
            case MOD -> left % number;
            case MIN -> Math.min(left, number);
            case MAX -> Math.max(left, number);
            default -> throw new Problem("unknown");
        };
        value = Math.clamp(result, Integer.MIN_VALUE, Integer.MAX_VALUE);
        status = note("counter", value);
    }

    private void execute(World world, long pos, Freight link, StockCode.Instruction command, int rate) {
        int next = row + 1;
        var user = link.programmer();
        due = world.getTick() + Math.max(1, (rate + 3) / 4);
        switch (command) {
            case StockCode.Simple step -> {
                int number = resolve(step.argument());
                StockCode.validate(step.kind(), number);
                switch (step.kind()) {
                    case STOP -> { finish(status == null ? note("stoppedAt", row) : status.after("stopped")); return; }
                    case WAIT -> {
                        wait = number;
                        due = world.getTick() + rate;
                    }
                    case STORE -> {
                        registers[number] = value;
                        status = ProgramNotice.raw((char) ('A' + number) + " = " + value);
                    }
                    default -> calculate(step.kind(), number);
                }
            }
            case StockCode.Branch jump -> {
                if (jump.matches(value, registers)) next = jump.line();
            }
            case StockCode.Count count -> {
                value = 0;
                for (var item : link.ledger(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos))) {
                    if (item.item().equals(count.id()))
                        value = Math.clamp((long) value + item.count(), 0, Integer.MAX_VALUE);
                }
                status = note("inStock", value);
            }
            case StockCode.Order order -> {
                int amount = resolve(order.amount());
                if (amount < 1 || amount > ShoppingListUse.ORDER_LIMIT) throw new Problem("orderSize");
                var access = FreightAccess.connect(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), user);
                if (access == null) throw new Problem("link");
                var shipment = access.order(order.address(), List.of(new ItemStack(order.id(), amount)), false);
                value = shipment.count();
                status = value > 0 ? note("packed", value) : shipment.problem() == null || shipment.problem().isBlank()
                    ? note("orderRefused") : ProgramNotice.raw(shipment.problem());
                due = world.getTick() + rate;
            }
            case StockCode.Machine machine -> {
                var reply = StockDevices.run(world, pos, link, this, user, machine, value);
                if (link.program != this || !running) return;
                status = reply.message();
                if (reply.waiting()) {
                    due = world.getTick() + rate;
                    return;
                }
                value = reply.value();
            }
        }
        row = next;
        if (wait == 0 && row > code.getLast().row()) finish(status == null ? note("complete") : status.after("done"));
    }

    @Nullable public static String check(List<String> lines) {
        return check(lines, KineticText.DEFAULT);
    }

    @Nullable public static String check(List<String> lines, KineticText labels) {
        try {
            StockCode.compile(lines);
            return null;
        } catch (IllegalArgumentException bad) {
            return ProgramNotice.reason(bad).show(labels);
        }
    }

    /** Read access uses the same builder check as the ledger. */
    @Nullable public static Integer variable(Freight link, UUID author, char name) {
        if (link.kind() != Freight.LINK || !link.configurable(author) || link.program == null) return null;
        int slot = Character.toUpperCase(name) - 'A';
        return slot < 0 || slot >= StockCode.REGISTERS ? null : link.program.registers[slot];
    }

    @Nullable public static State read(Freight link, UUID author) {
        return read(link, author, KineticText.DEFAULT);
    }

    @Nullable public static State read(Freight link, UUID author, KineticText labels) {
        if (link.kind() != Freight.LINK || !link.configurable(author)) return null;
        var p = link.program;
        if (p == null) return new State(List.of(), 0, false, 1, 0, labels.ui("program.none"));
        String status = KineticSettings.current().stockProgramBudget() == 0 ? labels.ui("program.disabled")
            : p.running && link.paused() ? labels.ui("common.pausedBySignal")
            : p.running && p.wait > 0 ? labels.ui("program.waiting", p.wait)
            : p.status != null ? p.status.show(labels) : labels.ui(p.running ? "program.running" : "program.stopped");
        return new State(p.lines, p.revision, p.running, p.row, p.value, status);
    }

    /** Save a checked draft, start a fresh run or stop the last saved version. Stopping ignores draft errors. */
    public enum Command { SAVE, RUN, STOP }

    public static Edit edit(World world, long pos, Freight link, UUID author, long expected,
                            List<String> source, Command command) {
        return edit(world, pos, link, author, expected, source, command, KineticText.DEFAULT);
    }

    public static Edit edit(World world, long pos, Freight link, UUID author, long expected,
                            List<String> source, Command command, KineticText labels) {
        if (!world.isInThread() || link == null || author == null || command == null
                || FreightSystem.at(world, pos) != link || link.kind() != Freight.LINK || !link.configurable(author))
            return new Edit(false, labels.ui("program.onlyBuilder"));
        long current = link.program == null ? 0 : link.program.revision;
        if (current != expected) return new Edit(false, labels.ui("program.changed"));
        String notice;
        if (command == Command.STOP) {
            stop(link, "byBuilder");
            notice = labels.ui("program.halted");
        } else {
            if (!KineticSettings.current().machineAccess()) return new Edit(false, labels.ui("program.machinesOff"));
            if (command == Command.RUN && KineticSettings.current().stockProgramBudget() == 0) return new Edit(false, labels.ui("program.disabled"));
            if (link.reserving) return new Edit(false, labels.ui("program.finishOrder"));
            var next = new StockProgram();
            try {
                next.code = StockCode.compile(source);
            } catch (IllegalArgumentException bad) {
                return new Edit(false, ProgramNotice.reason(bad).show(labels));
            }
            if (command == Command.RUN && next.code.isEmpty()) return new Edit(false, labels.ui("program.enter"));
            int end = source.size();
            while (end > 0 && source.get(end - 1).isBlank()) end--;
            next.lines = List.copyOf(source.subList(0, end));
            next.running = command == Command.RUN;
            link.installProgram(author, end == 0 ? null : next);
            notice = labels.ui(next.running ? "program.started" : end == 0 ? "program.removed" : "program.saved");
        }
        FreightSystem.changed(world, pos);
        return new Edit(true, notice);
    }
}
