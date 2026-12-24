package com.hytaleinfinite.circuitry.augmentation;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.EnumSet;

/** The character owns the learned designs and the fitted chips, even when the station is gone. */
public final class AugmentProfile implements Component<EntityStore> {
    public static final BuilderCodec<AugmentProfile> CODEC = BuilderCodec.builder(AugmentProfile.class, AugmentProfile::new)
        .documentation("Permanent research and removable fitted upgrades on this character.")
        .append(new KeyedCodec<>("Learned", Codec.STRING_ARRAY), (p, v) -> load(p.learned, v), p -> names(p.learned))
        .documentation("Designs this character has calibrated.").add()
        .append(new KeyedCodec<>("Installed", Codec.STRING_ARRAY), (p, v) -> load(p.installed, v), p -> names(p.installed))
        .documentation("Chips currently fitted to this character.").add()
        .append(new KeyedCodec<>("Knowledge", Codec.STRING_ARRAY), (p, v) -> read(p.knowledge, v), p -> write(p.knowledge)).add()
        .append(new KeyedCodec<>("Implants", Codec.STRING_ARRAY), (p, v) -> read(p.implants, v), p -> write(p.implants)).add()
        .append(new KeyedCodec<>("Paused", Codec.STRING_ARRAY), (p, v) -> read(p.paused, v), p -> write(p.paused)).add()
        .append(new KeyedCodec<>("PreparedMeals", Codec.BOOLEAN), (p, v) -> p.meals = v, p -> p.meals).add()
        .append(new KeyedCodec<>("RawIngredients", Codec.BOOLEAN), (p, v) -> p.raw = v, p -> p.raw).add()
        .append(new KeyedCodec<>("HomeWorld", Codec.STRING), (p, v) -> p.homeWorld = v, p -> p.homeWorld).add()
        .append(new KeyedCodec<>("Home", Codec.LONG), (p, v) -> p.home = v, p -> p.home).add()
        .append(new KeyedCodec<>("NaturalScale", Codec.FLOAT), (p, v) -> p.naturalScale = v, p -> p.naturalScale).add()
        .append(new KeyedCodec<>("WornScale", Codec.FLOAT), (p, v) -> p.wornScale = v, p -> p.wornScale).add()
        .afterDecode(AugmentProfile::validate)
        .build();

    private final EnumSet<Augment> learned = EnumSet.noneOf(Augment.class);
    private final EnumSet<Augment> installed = EnumSet.noneOf(Augment.class);
    private final EnumSet<Implant> knowledge = EnumSet.noneOf(Implant.class);
    private final EnumSet<Implant> implants = EnumSet.noneOf(Implant.class);
    private final EnumSet<Implant> paused = EnumSet.noneOf(Implant.class);
    String homeWorld = "";
    long home;
    float naturalScale = 1f;
    float wornScale;
    long miningReady;
    long nextFeed;
    boolean meals, raw;
    long nextPortal;
    long nextLunge;
    final CombatAssist combat = new CombatAssist();
    final ReachActions reach = new ReachActions();
    final ImplantMotion motion = new ImplantMotion();
    // A crouch triggers one survey. These are deliberately transient.
    boolean scanning;
    long nextScan;

    private static void load(EnumSet<Augment> set, String[] names) {
        set.clear();
        for (String name : names) {
            Augment upgrade = Augment.named(name);
            if (upgrade != null) {
                set.add(upgrade);
            }
        }
    }

    private static String[] names(EnumSet<Augment> set) {
        return set.stream().map(Enum::name).toArray(String[]::new);
    }

    static void read(EnumSet<Implant> set, String[] ids) {
        set.clear();
        for (String id : ids) {
            var implant = Implant.named(id);
            if (implant != null) set.add(implant);
        }
    }

    static String[] write(EnumSet<Implant> set) { return set.stream().map(Enum::name).toArray(String[]::new); }

    private void validate() {
        if (!(naturalScale > 0) || !Float.isFinite(naturalScale)) naturalScale = 1f;
        if (!(wornScale > 0) || !Float.isFinite(wornScale)) wornScale = 0f;
        learned.addAll(installed);
        knowledge.addAll(implants);
        paused.retainAll(implants);
        paused.removeIf(i -> !i.switchable);
        if (!has(Implant.FEED)) meals = raw = false;
    }

    public boolean knows(Implant design) { return knowledge.contains(design); }
    public boolean has(Implant design) { return implants.contains(design); }
    public boolean active(Implant design) { return has(design) && !paused.contains(design); }
    void discover(Implant design) { knowledge.add(design); }
    void learn(Augment chip) { learned.add(chip); }

    void add(Implant design) {
        discover(design);
        implants.add(design);
        // Avoid involuntary size changes, food use and special movement on first fitting.
        if (design.switchable && design != Implant.GATE) paused.add(design);
    }

    void remove(Implant design) {
        implants.remove(design);
        paused.remove(design);
        if (design == Implant.GATE) homeWorld = "";
        if (design == Implant.FEED) meals = raw = false;
    }

    void switchState(Implant design, boolean combine) {
        if (!design.switchable || !has(design) || design == Implant.GATE) return;
        if (!paused.add(design)) {
            paused.remove(design);
            if (!combine && size(design)) {
                for (Implant other : implants) if (size(other) && other != design) paused.add(other);
            }
        }
    }

    public static boolean size(Implant design) {
        return design == Implant.SMALL || design == Implant.TINY || design == Implant.LARGE;
    }

    public boolean unlocked(Augment upgrade) { return learned.contains(upgrade); }
    public boolean fitted(Augment upgrade) { return installed.contains(upgrade); }
    public int count() { return installed.size() + implants.size(); }

    boolean canLearn(Augment upgrade) {
        return unlocked(upgrade) || upgrade.prerequisite() == null || unlocked(upgrade.prerequisite());
    }

    boolean canFit(Augment upgrade) {
        return !fitted(upgrade) && canLearn(upgrade);
    }

    void install(Augment upgrade) {
        learned.add(upgrade);
        installed.add(upgrade);
    }

    void uninstall(Augment upgrade) {
        installed.remove(upgrade);
    }

    @Override
    public AugmentProfile clone() {
        var copy = new AugmentProfile();
        copy.learned.addAll(learned);
        copy.installed.addAll(installed);
        copy.knowledge.addAll(knowledge);
        copy.implants.addAll(implants);
        copy.paused.addAll(paused);
        copy.meals = meals;
        copy.raw = raw;
        copy.homeWorld = homeWorld;
        copy.home = home;
        copy.naturalScale = naturalScale;
        copy.wornScale = wornScale;
        return copy;
    }
}
