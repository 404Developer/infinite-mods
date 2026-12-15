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
        .afterDecode(AugmentProfile::validate)
        .build();

    private final EnumSet<Augment> learned = EnumSet.noneOf(Augment.class);
    private final EnumSet<Augment> installed = EnumSet.noneOf(Augment.class);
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

    private void validate() {
        learned.addAll(installed);
        if (installed.size() > Augmentations.MAX_FITTED) {
            var keep = installed.stream().limit(Augmentations.MAX_FITTED).toList();
            installed.retainAll(keep);
        }
    }

    public boolean unlocked(Augment upgrade) { return learned.contains(upgrade); }
    public boolean fitted(Augment upgrade) { return installed.contains(upgrade); }
    public int count() { return installed.size(); }

    boolean canLearn(Augment upgrade) {
        return unlocked(upgrade) || upgrade.prerequisite() == null || unlocked(upgrade.prerequisite());
    }

    boolean canFit(Augment upgrade) {
        return !fitted(upgrade) && count() < Augmentations.MAX_FITTED && canLearn(upgrade);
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
        return copy;
    }
}
