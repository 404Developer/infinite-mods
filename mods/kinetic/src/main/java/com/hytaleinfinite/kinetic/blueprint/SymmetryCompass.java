package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticText;
import java.util.List;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The centre and symmetry travel with the compass. Read the actual hotbar again before each edit. */
public final class SymmetryCompass {
    public static final String ID = "Kinetic_Symmetry_Compass";
    private static final String BREAKING = "MirrorBreaking";
    private static final String CENTRE = "CompassCentre", WORLD = "CompassWorld", SETTING = "CompassMode";
    public static final List<String> MODES = List.of("X", "Z", "Cross XZ", "Spin 90°", "X + Y + Z", "Y", "X + Y", "Z + Y",
        "Diagonal /", "Diagonal \\", "Diagonal cross", "Diagonal cross + Y", "Eightfold XZ");
    static final int EIGHTFOLD = 13;

    private SymmetryCompass() {}

    record Mark(Vector3i pivot, int mode, boolean breaking) {
        boolean diagonal() { return mode >= 9 && mode <= 12; }
        boolean horizontal() { return mode >= 5 && mode <= 8 || mode == 12; }
        int planes() {
            return switch (mode) {
                case 5, 11, 12 -> 3;
                case 6 -> 0;
                case 7, 9 -> 1;
                case 8, 10 -> 2;
                default -> mode;
            };
        }
    }

    public record Setting(ItemStack item, String message) {}

    private static boolean breaking(ItemStack stack) {
        try {
            return Boolean.TRUE.equals(stack.getFromMetadataOrNull(BREAKING, Codec.BOOLEAN));
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    public static int mode(ItemStack stack) {
        try {
            Integer value = stack.getFromMetadataOrNull(SETTING, Codec.INTEGER);
            if (value != null && value >= 1 && value <= MODES.size()) return value;
        } catch (RuntimeException ignored) {
            // A damaged selector can be reset with the tool.
        }
        return 1;
    }

    @Nullable
    static Mark read(World world, ItemStack stack) {
        if (ItemStack.isEmpty(stack) || stack.getQuantity() != 1 || !ID.equals(stack.getItemId())) return null;
        try {
            var centre = stack.getFromMetadataOrNull(CENTRE, Codec.LONG);
            if (centre == null || !world.getWorldConfig().getUuid().toString().equals(stack.getFromMetadataOrNull(WORLD, Codec.STRING))) {
                return null;
            }
            return new Mark(new Vector3i(BlockPos.x(centre), BlockPos.y(centre), BlockPos.z(centre)), mode(stack), breaking(stack));
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    @Nullable
    static Mark find(World world, PlayerRef player) {
        var actor = BlueprintPreview.owner(world, player);
        var bar = actor == null ? null : actor.getStore().getComponent(actor, InventoryComponent.Hotbar.getComponentType());
        if (bar == null) return null;
        var slots = bar.getInventory();
        for (short i = 0; i < slots.getCapacity(); i++) {
            var mark = read(world, slots.getItemStack(i));
            if (mark == null) continue;
            var p = mark.pivot;
            if (BlueprintPreview.nearby(world, player, p.x, p.y, p.z, LiveMirror.range()) != null
                && BlueprintPlan.loaded(world, p.x, p.y, p.z)) return mark;
        }
        return null;
    }

    public static Setting adjust(World world, ItemStack held, @Nullable Vector3i aim, boolean primary, boolean crouch) {
        return adjust(world, held, aim, primary, crouch, KineticText.DEFAULT);
    }

    public static Setting adjust(World world, ItemStack held, @Nullable Vector3i aim, boolean primary, boolean crouch,
                                 KineticText labels) {
        int mode = mode(held);
        if (primary && crouch) {
            held = held.withMetadata(BREAKING, Codec.BOOLEAN, !breaking(held));
        } else if (primary) {
            mode = mode % MODES.size() + 1;
            held = held.withMetadata(SETTING, Codec.INTEGER, mode);
        } else if (crouch) {
            held = held.withMetadata(WORLD, Codec.STRING, "");
        } else if (aim != null && BlueprintPlan.loaded(world, aim.x, aim.y, aim.z)) {
            held = held.withMetadata(CENTRE, Codec.LONG, BlockPos.pack(aim.x, aim.y, aim.z))
                .withMetadata(WORLD, Codec.STRING, world.getWorldConfig().getUuid().toString());
        } else return new Setting(held, labels.ui("compass.aim", LiveMirror.range()));
        return describe(world, held, mode, labels);
    }

    public static String location(World world, ItemStack held) {
        return location(world, held, KineticText.DEFAULT);
    }

    public static String location(World world, ItemStack held, KineticText labels) {
        Mark mark = read(world, held);
        return mark == null ? labels.ui("market.off") : BlueprintPreview.coordinates(mark.pivot);
    }

    public static Setting choose(World world, ItemStack held, int mode) {
        return choose(world, held, mode, KineticText.DEFAULT);
    }

    public static Setting choose(World world, ItemStack held, int mode, KineticText labels) {
        if (mode < 1 || mode > MODES.size()) throw new IllegalArgumentException("Invalid compass mode");
        return describe(world, held.withMetadata(SETTING, Codec.INTEGER, mode), mode, labels);
    }

    private static Setting describe(World world, ItemStack held, int mode, KineticText labels) {
        String plane = "compass.mode" + mode;
        String action = breaking(held) ? "compass.breaking" : "compass.build";
        var mark = read(world, held);
        String location = mark == null ? labels.ui("market.off") : BlueprintPreview.coordinates(mark.pivot);
        String name = labels.ui(plane) + "   ·   " + location + "   ·   " + labels.ui(action);
        // A compass can change hands. Keep the recipient's translations in its stored title.
        var title = Message.join(held.getItem().getTranslationMessage(), Message.raw("   ·   "),
            Message.translation("kinetic.customUI." + plane), Message.raw("   ·   "),
            mark == null ? Message.translation("kinetic.customUI.market.off") : Message.raw(location),
            Message.raw("   ·   "), Message.translation("kinetic.customUI." + action));
        var tooltip = new ItemDisplayMetadata(title, held.getItem().getDescriptionTranslationMessage());
        return new Setting(held.withMetadata(ItemDisplayMetadata.KEYED_CODEC, tooltip), name);
    }
}
