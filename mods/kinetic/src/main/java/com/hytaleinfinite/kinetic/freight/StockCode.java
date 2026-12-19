package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.kinetic.freight.ProgramNotice.Problem;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import javax.annotation.Nullable;

/** Line numbers are physical editor rows. A jump to a blank line continues at the next instruction. */
final class StockCode {
    static final int LINES = 12;
    static final int WIDTH = 112;
    private static final Set<String> OPERATORS = Set.of("=", "!=", "<", ">", "<=", ">=");
    private StockCode() {}

    sealed interface Instruction permits Simple, Branch, Count, Order, Machine {}
    enum Kind { STOP, SET, ADD, WAIT, READ, DO, TRIGGER, LEVEL, RPM, ANGLE, SHOW }
    record Simple(Kind kind, int number) implements Instruction {}
    record Branch(String operator, int number, int line) implements Instruction {
        boolean matches(int value) {
            return switch (operator) {
                case "always" -> true;
                case "=" -> value == number;
                case "!=" -> value != number;
                case "<" -> value < number;
                case ">" -> value > number;
                case "<=" -> value <= number;
                case ">=" -> value >= number;
                default -> false;
            };
        }
    }
    record Count(String id) implements Instruction {}
    record Order(String id, @Nullable Integer amount, String address) implements Instruction {}
    record Machine(Kind kind, int x, int y, int z, String argument, @Nullable Integer value) implements Instruction {}
    record Line(int row, Instruction instruction) {}

    static List<Line> compile(List<String> lines) {
        if (lines == null || lines.size() > LINES) throw new Problem(ProgramNotice.note("lines", LINES));
        var code = new ArrayList<Line>();
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            try {
                if (line == null || line.length() > WIDTH || line.chars().anyMatch(Character::isISOControl))
                    throw new Problem("shortLine");
                String input = line.strip();
                if (input.isEmpty() || input.startsWith("#")) continue;
                code.add(new Line(i + 1, parse(input)));
            } catch (IllegalArgumentException problem) {
                throw new Problem(ProgramNotice.reason(problem).at(i + 1));
            }
        }
        return List.copyOf(code);
    }

    private static Instruction parse(String input) {
        String[] words = input.split(" +", 5);
        String op = upper(words[0]);
        return switch (op) {
            case "STOP" -> {
                require(words.length == 1, "useStop");
                yield new Simple(Kind.STOP, 0);
            }
            case "SET", "ADD", "WAIT" -> {
                if (words.length != 2) throw new Problem("opNumber", op);
                int number = op.equals("WAIT") ? bounded(words[1], 1, 3600) : number(words[1]);
                yield new Simple(Kind.valueOf(op), number);
            }
            case "GOTO" -> {
                require(words.length == 2, "jump");
                yield new Branch("always", 0, bounded(words[1], 1, LINES));
            }
            case "IF" -> {
                require(words.length == 5 && OPERATORS.contains(words[1]) && "GOTO".equals(upper(words[3])),
                    "branch");
                yield new Branch(words[1], number(words[2]), bounded(words[4], 1, LINES));
            }
            case "COUNT" -> {
                require(words.length == 2, "count");
                yield new Count(item(words[1]));
            }
            case "ORDER" -> {
                var order = input.split(" +", 4);
                require(order.length == 4, "order");
                String to = Parcel.clean(order[3]);
                require(!to.isEmpty(), "address");
                Integer quantity = order[1].equals("$") ? null : bounded(order[1], 1, ShoppingListUse.ORDER_LIMIT);
                yield new Order(item(order[2]), quantity, to);
            }
            case "READ", "DO", "TRIGGER", "LEVEL", "RPM", "ANGLE", "SHOW" -> machine(Kind.valueOf(op), words);
            default -> throw new Problem("unknown");
        };
    }

    private static Machine machine(Kind kind, String[] words) {
        if (kind == Kind.TRIGGER) require(words.length == 4, "trigger");
        else if (words.length != 5 && !(words.length == 4 && kind == Kind.SHOW))
            throw new Problem("coordinates", kind.name());
        int x = bounded(words[1], -16, 16), y = bounded(words[2], -16, 16), z = bounded(words[3], -16, 16);
        require(x * x + y * y + z * z <= 256, "radius");
        String argument = words.length == 4 ? "" : words[4];
        Integer value = null;
        switch (kind) {
            case READ -> {
                argument = upper(argument);
                if (!Set.of("RPM", "INPUT", "STRESS", "CAPACITY", "SIZE").contains(argument))
                    require(known(WorkshopAccess.Metric.class, argument), "reading");
            }
            case DO -> {
                argument = upper(argument);
                require(known(WorkshopAccess.Action.class, argument), "action");
            }
            case RPM, ANGLE, LEVEL -> {
                if (!argument.equals("$")) value = number(argument);
            }
            default -> {}
        }
        return new Machine(kind, x, y, z, argument, value);
    }

    private static <E extends Enum<E>> boolean known(Class<E> type, String name) {
        try {
            Enum.valueOf(type, name);
            return true;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String item(String id) {
        Item item = Item.getAssetMap().getAsset(id);
        require(item != null && id.equals(item.getId()) && !item.isState(), "item");
        return id;
    }

    private static String upper(String word) { return word.toUpperCase(Locale.ROOT); }

    private static int number(String s) {
        try { return Integer.parseInt(s); }
        catch (NumberFormatException invalid) { throw new Problem("integer"); }
    }

    private static int bounded(String word, int low, int high) {
        int value = number(word);
        if (value < low || value > high) throw new Problem("range", low + "–" + high);
        return value;
    }

    private static void require(boolean condition, String reason) {
        if (!condition) throw new Problem(reason);
    }
}
