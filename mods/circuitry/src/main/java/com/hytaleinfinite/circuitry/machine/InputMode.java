package com.hytaleinfinite.circuitry.machine;

import com.hytaleinfinite.api.world.Direction;
import javax.annotation.Nullable;

/** How automated deliveries fill a controller. Slot selectors on Inventory Modules stay explicit. */
public enum InputMode {
    AUTO("input.auto"), ORDERED("input.ordered"), EVEN("input.even"), SIDED("input.sided");

    public final String text;

    InputMode(String text) { this.text = text; }

    public static InputMode read(String saved, InputMode fallback) {
        for (var mode : values()) {
            if (mode.name().equals(saved) && (mode != AUTO || fallback == AUTO)) return mode;
        }
        return fallback;
    }

    public InputMode next(boolean automatic) {
        return switch (this) {
            case AUTO -> ORDERED;
            case ORDERED -> EVEN;
            case EVEN -> SIDED;
            case SIDED -> automatic ? AUTO : ORDERED;
        };
    }

    public boolean canInsert(@Nullable Direction side) {
        return side == null || (this == AUTO ? side == Direction.UP : this != SIDED || side != Direction.DOWN);
    }

    public boolean canExtract(@Nullable Direction side) {
        return side == null || (this == AUTO ? side == Direction.DOWN : this != SIDED || side != Direction.UP);
    }

    /** A fixed world direction targets one tray. A whole-controller lookup never invents a side. */
    public int target(@Nullable Direction side, int slots) {
        if (this != SIDED || side == null) return -1;
        return switch (side) {
            case NORTH -> 0;
            case EAST -> 1 % slots;
            case SOUTH -> 2 % slots;
            case WEST -> 3 % slots;
            default -> -1;
        };
    }

    public String hint(int slots) {
        return switch (this) {
            case AUTO -> "Auto · feed from above, collect below";
            case ORDERED -> "Ordered · fill compatible inputs from left to right";
            case EVEN -> "Even · fill the least stocked compatible inputs first";
            case SIDED -> "Sided · N 1 · E 2 · S " + (1 + target(Direction.SOUTH, slots))
                + " · W " + (1 + target(Direction.WEST, slots)) + " · feed above, collect below";
        };
    }

    /**
     * Allocate one incoming stack. Free spaces are zero for incompatible items, metadata or trays.
     * Work in whole levels so large deliveries take at most one pass per distinct starting height.
     */
    public int[] plan(@Nullable Direction side, int[] free, int amount) {
        int[] add = new int[free.length];
        if (!canInsert(side) || amount <= 0) return add;
        int index = target(side, free.length);
        if (index >= 0) {
            add[index] = Math.min(free[index], amount);
        } else if (this == ORDERED || this == SIDED) {
            for (int i = 0; i < free.length && amount > 0; i++) {
                add[i] = Math.min(free[i], amount);
                amount -= add[i];
            }
        } else {
            while (amount > 0) {
                int most = 0, second = 0, ties = 0;
                for (int i = 0; i < free.length; i++) {
                    int room = free[i] - add[i];
                    if (room > most) {
                        second = most;
                        most = room;
                        ties = 1;
                    } else if (room == most) ties++;
                    else second = Math.max(second, room);
                }
                if (most == 0) break;
                int each = Math.min(most - second, amount / ties);
                int extra = each == most - second ? 0 : amount % ties;
                for (int i = 0; i < free.length; i++) {
                    if (free[i] - add[i] != most) continue;
                    int count = each + (extra-- > 0 ? 1 : 0);
                    add[i] += count;
                    amount -= count;
                }
            }
        }
        return add;
    }
}
