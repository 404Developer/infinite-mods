package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import java.util.List;

/** Each station keeps its discoveries across assembly repairs, power cuts, saves and operator changes. */
public final class QuantumResearch extends FieldDevice {
    public static final String ID = "CircuitryQuantumResearch";
    private static final Process MAPPING = new Process("echo", "Echo mapping", EXOTIC, 2, WAFER, ECHO, 2, 64, 3, 0);
    private static final Process BINDING = new Process("bond", "Phase binding", PHASE, 1, ECHO, CORE, 1, 96, 4, 1);
    // Only these discoveries are ordered. The position of a recipe in the menu grants no progress.
    private static final List<Process> DISCOVERIES = List.of(MAPPING, BINDING);
    private static final List<Process> PROJECTS = List.of(
        MAPPING, BINDING,
        new Process("prism", "Prism weaving", CORE, 1, "Circuitry_Core_Carbon", "Circuitry_Core_Prism", 2, 160, 6, 2),
        new Process("tandem", "Twin imprint", ECHO, 2, MATRIX, "Circuitry_Tandem_Module", 1, 112, 4, 2),
        new Process("recovery", "Recovery imprint", PHASE, 1, MATRIX, "Circuitry_Recovery_Module", 1, 112, 4, 2)
    );
    public static final BuilderCodec<QuantumResearch> CODEC = codec(QuantumResearch.class, QuantumResearch::new)
        .append(new KeyedCodec<>("Tier", Codec.INTEGER), (m, v) -> m.tier = Math.clamp(v, 0, 2), QuantumResearch::tier).add()
        .afterDecode(m -> m.validate())
        .build();

    private int tier;

    public QuantumResearch() {
        super(PROJECTS, 2);
    }

    private void validate() {
        validate(6);
        if (locked() || work >= process().duration()) {
            work = 0;
        }
    }

    public int tier() { return tier; }
    @Override public boolean locked() { return process().tier() > tier; }
    @Override public float progressShare() { return (float) (work / process().duration()); }

    public String prerequisiteName() {
        return locked() ? DISCOVERIES.get(tier).title() : "";
    }

    /** Jump to the first unfinished discovery without consuming any items or changing the Run setting. */
    public boolean selectPrerequisite() {
        return locked() && selectRecipe(PROJECTS.indexOf(DISCOVERIES.get(tier)));
    }

    @Override public String statusText() {
        if (!locked()) return super.statusText();
        String steps = prerequisiteName();
        if (process().tier() > tier + 1) steps += ", then " + BINDING.title();
        return "Locked · finish " + steps;
    }

    public String unlockText() {
        if (locked()) {
            var needed = DISCOVERIES.get(tier);
            return needed.title() + " here needs " + ingredients(needed);
        }
        return switch (tier) {
            case 0 -> "Echo mapping unlocks Phase binding here";
            case 1 -> "Phase binding unlocks all projects here";
            default -> "All projects available here in any order";
        };
    }

    boolean tick(int tps, float quality, boolean signal) {
        boolean changed = begin();
        double due = due(tps);
        status = quality <= 0 ? Status.BUILD : check(signal, due);
        if (!working()) {
            return changed;
        }
        double speed = 1 + Math.clamp(quality - 1, 0, 6) * .2;
        if (advance(speed / Math.max(1, tps), process().duration(), due)
                && tier < DISCOVERIES.size() && process() == DISCOVERIES.get(tier)) {
            tier++;
        }
        return true;
    }

    @Override public QuantumResearch clone() {
        var copy = new QuantumResearch();
        copyTo(copy);
        copy.tier = tier;
        return copy;
    }
}
