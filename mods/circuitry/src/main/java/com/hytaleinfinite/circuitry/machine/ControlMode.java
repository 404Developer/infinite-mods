package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import java.util.List;

/** The first seven indices are the original save format and wrench sequence. */
public enum ControlMode {
    HIGH("High"), LOW("Low"), PULSE("Pulse"), CHARGE("Charge"), PROGRESS("Progress"), ACTIVE("Active"), STOCK("Stock"),
    INPUT_1("Input1", true, 0), INPUT_2("Input2", true, 1), INPUT_3("Input3", true, 2), INPUT_4("Input4", true, 3),
    OUTPUT_1("Output1", false, 0), OUTPUT_2("Output2", false, 1), OUTPUT_3("Output3", false, 2),
    // Append only. The first fourteen entries are already present in player saves.
    OUTPUT_4("Output4", false, 3),
    OUTPUT_5("Output5", false, 4),
    OUTPUT_6("Output6", false, 5),
    OUTPUT_7("Output7", false, 6),
    OUTPUT_8("Output8", false, 7),
    OUTPUT_9("Output9", false, 8),
    OUTPUT_10("Output10", false, 9),
    OUTPUT_11("Output11", false, 10),
    OUTPUT_12("Output12", false, 11),
    OUTPUT_13("Output13", false, 12),
    OUTPUT_14("Output14", false, 13),
    OUTPUT_15("Output15", false, 14),
    INPUT_5("Input5", true, 4),
    INPUT_6("Input6", true, 5),
    INPUT_7("Input7", true, 6),
    INPUT_8("Input8", true, 7),
    INPUT_9("Input9", true, 8),
    INPUT_10("Input10", true, 9),
    INPUT_11("Input11", true, 10),
    INPUT_12("Input12", true, 11),
    INPUT_13("Input13", true, 12),
    INPUT_14("Input14", true, 13),
    INPUT_15("Input15", true, 14);

    public static final List<ControlMode> MODES = List.of(values());
    private final String button;
    private final boolean input;
    private final short index;

    ControlMode(String button) {
        this(button, false, -1);
    }

    ControlMode(String button, boolean input, int index) {
        this.button = button;
        this.input = input;
        this.index = (short) index;
    }

    public String button() { return button; }
    public boolean meter() { return ordinal() >= CHARGE.ordinal(); }
    public boolean individual() { return index >= 0; }
    public boolean input() { return input; }
    public int index(MachineSlots host) { return individual() ? (input ? 0 : host.inputs()) + index : -1; }

    public boolean available(MachineSlots host) {
        if (this == PULSE) return host.acceptsPulse();
        return !individual() || index < (input ? host.inputs() : host.outputs());
    }

    public boolean available(PoweredMachine host) {
        return !individual() || index < (input ? host.inputSlots() : host.outputSlots());
    }

    /** Invalid or missing slots always read empty, even after replacing a host. */
    public ItemStack sample(PoweredMachine host) {
        if (!individual() || !available(host)) {
            return ItemStack.EMPTY;
        }
        var stack = (input ? host.input() : host.output()).getItemStack(index);
        return ItemStack.isEmpty(stack) ? ItemStack.EMPTY : stack;
    }

    public int level(PoweredMachine host) {
        return switch (this) {
            case HIGH, LOW, PULSE -> 0;
            case CHARGE -> new SignalReadings.Reading(SignalReadings.Kind.ENERGY, host.getAmount(), host.getCapacity()).level();
            case PROGRESS -> new SignalReadings.Reading(SignalReadings.Kind.ACTIVITY, host.progressShare(), 1).level();
            case ACTIVE -> host.status() == PoweredMachine.Status.WORKING ? SignalInputs.MAX : 0;
            case STOCK -> {
                double used = 0;
                for (short i = 0; i < host.outputSlots(); i++) {
                    used += fraction(host.output().getItemStack(i));
                }
                yield new SignalReadings.Reading(SignalReadings.Kind.ITEMS, used, host.outputSlots()).level();
            }
            default -> new SignalReadings.Reading(SignalReadings.Kind.ITEMS, fraction(sample(host)), 1).level();
        };
    }

    private static double fraction(ItemStack stack) {
        return ItemStack.isEmpty(stack) ? 0 : (double) stack.getQuantity() / Math.max(1, stack.getItem().getMaxStack());
    }

    String label() {
        return individual() ? (input ? "input " : "output ") + (index + 1)
            : button.toLowerCase(java.util.Locale.ROOT);
    }

    ControlMode next() {
        return ordinal() < STOCK.ordinal() ? MODES.get(ordinal() + 1) : HIGH;
    }
}
