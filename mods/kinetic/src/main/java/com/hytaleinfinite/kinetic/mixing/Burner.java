package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.protocol.ItemResourceType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.item.ItemPorts;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockConfigSync;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * "KineticBurner": a firebox that heats the basin over it while it burns; see {@link Burners}.
 * Players feed it, one thing at a time: fuel, which burns as long as its fuel quality says, or
 * something that makes it burn fiercely for a while, and then on as it was.
 */
public final class Burner implements Component<ChunkStore>, BlockConfigSync.Configurable<Burner>, ItemPorts, ItemPort {
    public static final String ID = "KineticBurner";

    /** How hot it burns. */
    public enum Heat {
        /** Out, with nothing to burn. */
        COLD(MachineRecipes.Heat.NONE),
        /** Burning, nearly out: still hot enough to heat what's over it. */
        FADING(MachineRecipes.Heat.HEATED),
        /** Burning. */
        LIT(MachineRecipes.Heat.HEATED),
        /** Burning fiercely. */
        HOT(MachineRecipes.Heat.SUPERHEATED);

        private final MachineRecipes.Heat heat;

        Heat(MachineRecipes.Heat heat) {
            this.heat = heat;
        }

        /** How hot that's for a recipe. */
        @Nonnull
        public MachineRecipes.Heat forRecipes() {
            return heat;
        }
    }

    /** What it's burning. */
    enum Fuel {
        NONE,
        REGULAR,
        FIERCE
    }

    public static final BuilderCodec<Burner> CODEC = BuilderCodec.builder(Burner.class, Burner::new)
        .documentation("Heats the basin over it while it burns.")
        .append(new KeyedCodec<>("SecondsPerQuality", Codec.FLOAT), (b, v) -> b.secondsPerQuality = v, b -> b.secondsPerQuality)
        .documentation("How long fuel burns for each point of its fuel quality, in seconds.")
        .add()
        .append(new KeyedCodec<>("Most", Codec.FLOAT), (b, v) -> b.most = v, b -> b.most)
        .documentation("The most it burns for, without more being put in, in seconds.")
        .add()
        .append(new KeyedCodec<>("TopUpBelow", Codec.FLOAT), (b, v) -> b.topUpBelow = v, b -> b.topUpBelow)
        .documentation("How little has to be left of what makes it burn fiercely, in seconds, for more of it to go in.")
        .add()
        .append(new KeyedCodec<>("Fierce", Codec.STRING_ARRAY), (b, v) -> b.fierce = List.of(v), b -> b.fierce.toArray(String[]::new))
        .documentation("Item ids of what makes it burn fiercely.")
        .add()
        .append(new KeyedCodec<>("FierceSeconds", Codec.FLOAT), (b, v) -> b.fierceSeconds = v, b -> b.fierceSeconds)
        .documentation("How long one of those makes it burn fiercely, in seconds.")
        .add()
        .append(new KeyedCodec<>("AfterFierce", Codec.FLOAT), (b, v) -> b.afterFierce = v, b -> b.afterFierce)
        .documentation("How long it burns on as it usually does after that, in seconds.")
        .add()
        .append(new KeyedCodec<>("FadingBelow", Codec.FLOAT), (b, v) -> b.fadingBelow = v, b -> b.fadingBelow)
        .documentation("How little has to be left of its fuel, in seconds, for it to burn low.")
        .add()
        .append(new KeyedCodec<>("Burning", Codec.STRING), (b, v) -> b.fuel = parse(v), b -> b.fuel.name())
        .documentation("What it's burning: NONE, REGULAR or FIERCE.")
        .add()
        .append(new KeyedCodec<>("Left", Codec.FLOAT), (b, v) -> b.left = v, b -> b.left)
        .documentation("How long it burns on, in seconds.")
        .add()
        .append(new KeyedCodec<>("Intake", Codec.INTEGER), (b, v) -> b.intake = Math.clamp(v, 0, 3), b -> b.intake)
        .documentation("Automatic fuel selection. Any, regular, fierce or closed.").add()
        .append(new KeyedCodec<>("CreativeHeat", Codec.STRING), (b, v) -> b.fixed = fixedHeat(v),
            b -> b.fixed == null ? "AUTO" : b.fixed.name())
        .documentation("Heat held in Creative mode, or AUTO to burn the remaining fuel.").add()
        .append(new KeyedCodec<>("Headwear", Codec.STRING), (b, v) -> b.headwear =
            "Goggles".equals(v) || "Cap".equals(v) ? v : "", b -> b.headwear)
        .documentation("Decoration worn by the ember finch.").add()
        .build();

    private float secondsPerQuality = 10;
    private float most = 500;
    private float topUpBelow = 25;
    private List<String> fierce = List.of("Ingredient_Fire_Essence", "Kinetic_Ember_Cake");
    private float fierceSeconds = 160;
    private float afterFierce = 250;
    private float fadingBelow = 6.25f;
    private Fuel fuel = Fuel.NONE;
    private float left;
    private int intake;
    @Nullable private Heat fixed;
    private String headwear = "";

    public Burner() {}

    private Burner(Burner other) {
        copySettingsFrom(other);
        restore(other);
    }

    /** Transfer the live charge and decoration without replacing the receiving block's recipe settings. */
    public void restore(Burner other) {
        fuel = other.fuel;
        left = other.left;
        intake = other.intake;
        fixed = other.fixed;
        headwear = other.headwear;
    }

    @Override
    public void copySettingsFrom(@Nonnull Burner template) {
        secondsPerQuality = template.secondsPerQuality;
        most = template.most;
        topUpBelow = template.topUpBelow;
        fierce = template.fierce;
        fierceSeconds = template.fierceSeconds;
        afterFierce = template.afterFierce;
        fadingBelow = template.fadingBelow;
    }

    private static Fuel parse(String name) {
        try {
            return Fuel.valueOf(name);
        } catch (IllegalArgumentException e) {
            return Fuel.NONE;
        }
    }

    @Nullable
    private static Heat fixedHeat(String name) {
        return switch (name) {
            case "FADING" -> Heat.FADING;
            case "LIT" -> Heat.LIT;
            case "HOT" -> Heat.HOT;
            case "COLD" -> Heat.COLD;
            default -> null;
        };
    }

    public String headwear() {
        return headwear;
    }

    void setHeadwear(String name) {
        headwear = name;
    }

    public boolean fixed() {
        return fixed != null;
    }

    void cycleHeat() {
        fixed = switch (fixed) {
            case null -> Heat.FADING;
            case FADING -> Heat.LIT;
            case LIT -> Heat.HOT;
            case HOT -> Heat.COLD;
            case COLD -> null;
        };
    }

    /** How hot it burns. */
    @Nonnull
    public Heat heat() {
        if (fixed != null) return fixed;
        return switch (fuel) {
            case NONE -> Heat.COLD;
            case REGULAR -> left <= fadingBelow ? Heat.FADING : Heat.LIT;
            case FIERCE -> Heat.HOT;
        };
    }

    /** How long it burns on, in seconds, before it changes: goes out, or back to burning as usual. */
    public float left() {
        return left;
    }

    public String intake() {
        return switch (intake) {
            case 1 -> "Regular fuel";
            case 2 -> "Fierce fuel";
            case 3 -> "Manual only";
            default -> "Any fuel";
        };
    }

    void nextIntake() {
        intake = (intake + 1) % 4;
    }

    @Override public ItemPort port(@Nullable Direction side) { return this; }
    @Override public boolean canExtract() { return false; }
    @Override public boolean canInsert() { return !fixed() && intake != 3; }
    @Override @Nullable public ItemStack extract(int max, @Nonnull Predicate<ItemStack> filter, boolean simulate) {
        return null;
    }

    /** Automatic feeders add one unit near the end of a charge. A higher heat grade can take over immediately. */
    @Override
    public int insert(@Nonnull ItemStack stack, boolean simulate) {
        if (!canInsert() || ItemStack.isEmpty(stack)) return 0;
        boolean hot = fierce.contains(stack.getItemId());
        if (intake == 1 && hot || intake == 2 && !hot) return 0;
        if (left > topUpBelow && (!hot || fuel == Fuel.FIERCE)) return 0;
        return feed(stack, simulate) ? 1 : 0;
    }

    Fuel fuel() {
        return fuel;
    }

    float afterFierce() {
        return afterFierce;
    }

    /** Burns for {@code seconds}. */
    public void burn(float seconds) {
        if (fixed() || fuel == Fuel.NONE) {
            return;
        }
        left -= seconds;
        if (left > 0) {
            return;
        }
        if (fuel == Fuel.FIERCE) {
            fuel = Fuel.REGULAR;
            left = Math.max(0, afterFierce + left);
        }
        if (left <= 0) {
            fuel = Fuel.NONE;
            left = 0;
        }
    }

    /**
     * Puts one of a thing in, to burn, if it burns and there's room for it; or, if it's asked to
     * simulate, just says whether it would. Fuel tops it up, as far as {@code Most}; what burns
     * fiercely goes in only when little is left of the last; and fuel doesn't go in while it burns
     * fiercely.
     */
    public boolean feed(@Nullable ItemStack stack, boolean simulate) {
        if (fixed() || ItemStack.isEmpty(stack)) {
            return false;
        }
        Fuel kind;
        float seconds;
        if (fierce.contains(stack.getItemId())) {
            kind = Fuel.FIERCE;
            seconds = fierceSeconds;
        } else {
            double quality = quality(stack);
            if (quality <= 0) {
                return false;
            }
            kind = Fuel.REGULAR;
            seconds = (float) (quality * secondsPerQuality);
        }
        if (kind.ordinal() < fuel.ordinal()) {
            return false;
        }
        if (kind == fuel) {
            if (left <= topUpBelow) {
                seconds = Math.min(most, seconds + left);
            } else if (kind == Fuel.REGULAR && left < most) {
                seconds = Math.min(most, seconds + left);
            } else {
                return false;
            }
        }
        if (!simulate) {
            fuel = kind;
            left = seconds;
        }
        return true;
    }

    /** Whether a thing could go in, to burn, ever: whether it's fuel, or burns fiercely. */
    public boolean burns(@Nullable ItemStack stack) {
        return !ItemStack.isEmpty(stack) && (fierce.contains(stack.getItemId()) || quality(stack) > 0);
    }

    /** A thing's fuel quality, if it's fuel; 0 if it isn't. */
    public static double quality(@Nonnull ItemStack stack) {
        Item item = stack.getItem();
        ItemResourceType[] types = item == null ? null : item.getResourceTypes();
        if (types != null) {
            for (ItemResourceType type : types) {
                if (MachineRecipes.FUEL.equals(type.id)) {
                    return Math.max(0, item.getFuelQuality());
                }
            }
        }
        return 0;
    }

    @Override
    public Burner clone() {
        return new Burner(this);
    }
}
