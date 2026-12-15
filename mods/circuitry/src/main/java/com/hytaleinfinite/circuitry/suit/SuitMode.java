package com.hytaleinfinite.circuitry.suit;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import javax.annotation.Nullable;

/** A piece keeps its own setting through charging, storage, trading and world changes. */
public enum SuitMode {
    FLIGHT("flight"),
    PRECISION("precision"),
    LAMP("lamp"),
    FEED("feed"),
    LANDING("landing"),
    OFF("standby");

    private static final String MODE = "CircuitrySuitMode";
    private final String key;

    SuitMode(String key) {
        this.key = key;
    }

    public String key() {
        return key;
    }

    public static short slot(Equipment piece) {
        return (short) switch (piece) {
            case HELMET -> ItemArmorSlot.Head.getValue();
            case HARNESS -> ItemArmorSlot.Chest.getValue();
            case GLOVES -> ItemArmorSlot.Hands.getValue();
            case GREAVES -> ItemArmorSlot.Legs.getValue();
            default -> -1;
        };
    }

    private static SuitMode first(Equipment piece) {
        return switch (piece) {
            case HELMET -> LAMP;
            case HARNESS -> FLIGHT;
            case GLOVES -> FEED;
            case GREAVES -> LANDING;
            default -> OFF;
        };
    }

    public static SuitMode of(@Nullable ItemStack stack) {
        var piece = Equipment.of(stack);
        if (piece == null || !piece.suit()) {
            return OFF;
        }
        String value = stack.getFromMetadataOrNull(MODE, Codec.STRING);
        var normal = first(piece);
        if (value == null || normal.key.equals(value)) {
            return normal;
        }
        return piece == Equipment.HARNESS && PRECISION.key.equals(value) ? PRECISION : OFF;
    }

    public static ItemStack cycle(ItemStack stack) {
        var piece = Equipment.of(stack);
        if (piece == null || !piece.suit()) {
            return stack;
        }
        var next = switch (of(stack)) {
            case OFF -> first(piece);
            case FLIGHT -> PRECISION;
            default -> OFF;
        };
        return Equipment.charged(stack.withMetadata(MODE, Codec.STRING, next.key), Equipment.energy(stack));
    }
}
