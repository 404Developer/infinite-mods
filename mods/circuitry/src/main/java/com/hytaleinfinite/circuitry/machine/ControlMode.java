package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import java.util.List;

/** The first seven indices are the original save format and wrench sequence. */
public enum ControlMode {
    HIGH("High"), LOW("Low"), PULSE("Pulse"), CHARGE("Charge"), PROGRESS("Progress"), ACTIVE("Active"), STOCK("Stock"),
    INPUT_1("Input1", true, 0), INPUT_2("Input2", true, 1), INPUT_3("Input3", true, 2), INPUT_4("Input4", true, 3),
    OUTPUT_1("Output1", false, 0), OUTPUT_2("Output2", false, 1), OUTPUT_3("Output3", false, 2);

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
