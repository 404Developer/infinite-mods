package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.kinetic.freight.ProgramNotice.Problem;
import com.hytaleinfinite.kinetic.workshop.WorkshopAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Line numbers are physical editor rows. A jump to a blank line continues at the next instruction. */
final class StockCode {
    static final int LINES = 48;
    static final int REGISTERS = 26;
    static final int WIDTH = 112;
    private static final Set<String> OPERATORS = Set.of("=", "!=", "<", ">", "<=", ">=");
    private StockCode() {}

    sealed interface Instruction permits Simple, Branch, Count, Order, Machine {}
    enum Kind { STOP, SET, ADD, SUB, MUL, DIV, MOD, MIN, MAX, STORE, WAIT, READ, DO, TRIGGER, LEVEL, RPM, ANGLE, SHOW, CALL }
    /** $ is the current result. $A through $Z refer to local saved registers. */
    record Operand(int literal, int register) {
        static final Operand CURRENT = new Operand(0, REGISTERS);
        static Operand constant(int value) { return new Operand(value, -1); }

        int get(int value, int[] registers) {
            return register < 0 ? literal : register == REGISTERS ? value : registers[register];
        }
    }

    record Simple(Kind kind, Operand argument) implements Instruction {}
    record Branch(String operator, Operand operand, int line) implements Instruction {
        boolean matches(int value, int[] registers) {
            int number = operand.get(value, registers);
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
    record Order(String id, Operand amount, String address) implements Instruction {}
    record Machine(Kind kind, int x, int y, int z, String argument, Operand value,
                   List<Operand> parameters) implements Instruction {}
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
                yield new Simple(Kind.STOP, Operand.CURRENT);
            }
            case "STORE" -> {
                require(words.length == 2, "register");
                yield new Simple(Kind.STORE, Operand.constant(register(words[1])));
            }
            case "SET", "ADD", "SUB", "MUL", "DIV", "MOD", "MIN", "MAX", "WAIT" -> {
                if (words.length != 2) throw new Problem("opNumber", op);
                var amount = operand(words[1]);
                if (amount.register() < 0) validate(Kind.valueOf(op), amount.literal());
                yield new Simple(Kind.valueOf(op), amount);
            }
            case "GOTO" -> {
                require(words.length == 2, "jump");
                yield new Branch("always", Operand.CURRENT, bounded(words[1], 1, LINES));
            }
            case "IF" -> {
                require(words.length == 5 && OPERATORS.contains(words[1]) && "GOTO".equals(upper(words[3])),
                    "branch");
                yield new Branch(words[1], operand(words[2]), bounded(words[4], 1, LINES));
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
                var quantity = operand(order[1]);
                if (quantity.register() < 0) bounded(order[1], 1, ShoppingListUse.ORDER_LIMIT);
                yield new Order(item(order[2]), quantity, to);
            }
            case "READ", "DO", "TRIGGER", "LEVEL", "RPM", "ANGLE", "SHOW", "CALL" -> machine(Kind.valueOf(op), words);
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
        Operand value = Operand.CURRENT;
        List<Operand> parameters = List.of();
        switch (kind) {
            case CALL -> {
                String[] args = argument.split(" +");
                require(args.length <= StockPeripherals.MAX_ARGS + 1, "arguments");
                argument = StockPeripherals.name(args[0]);
                var values = new ArrayList<Operand>();
                for (int i = 1; i < args.length; i++) values.add(operand(args[i]));
                parameters = List.copyOf(values);
            }
            case READ -> {
                argument = upper(argument);
                if (!Set.of("RPM", "INPUT", "STRESS", "CAPACITY", "SIZE").contains(argument))
                    require(known(WorkshopAccess.Metric.class, argument), "reading");
            }
            case DO -> {
                argument = upper(argument);
                require(known(WorkshopAccess.Action.class, argument), "action");
            }
            case RPM, ANGLE, LEVEL -> value = operand(argument);
            default -> {}
        }
        return new Machine(kind, x, y, z, argument, value, parameters);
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

    static void validate(Kind kind, int value) {
        if (kind == Kind.WAIT && (value < 1 || value > 3600)) throw new Problem("range", "1–3600");
        if ((kind == Kind.DIV || kind == Kind.MOD) && value == 0) throw new Problem("zero");
    }

    static int register(String name) {
        if (name.length() == 1) {
            char c = Character.toUpperCase(name.charAt(0));
            if (c >= 'A' && c <= 'Z') return c - 'A';
        }
        throw new Problem("register");
    }

    private static Operand operand(String token) {
        if (token.equals("$")) return Operand.CURRENT;
        if (token.startsWith("$")) return new Operand(0, register(token.substring(1)));
        return Operand.constant(number(token));
    }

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
