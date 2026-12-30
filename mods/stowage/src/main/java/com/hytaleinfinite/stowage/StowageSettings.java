package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

/** Server policy, loaded before any worlds open. Limits govern new admissions only. */
final class StowageSettings {
    static final BuilderCodec<StowageSettings> CODEC = BuilderCodec.builder(StowageSettings.class, StowageSettings::new)
        .append(new KeyedCodec<>("PackLimit", Codec.INTEGER),
            (s, v) -> s.packLimit = Math.clamp(v, 0, 4096), s -> s.packLimit)
        .documentation("Maximum carried packs on pickup, lift or recovery. Zero disables the limit.").add()
        .append(new KeyedCodec<>("NestedFittings", Codec.BOOLEAN),
            (s, v) -> s.nestedFittings = v, s -> s.nestedFittings)
        .documentation("Run fittings in unprotected child packs under active Nesting.").add()
        .append(new KeyedCodec<>("ShareNestedCargo", Codec.BOOLEAN),
            (s, v) -> s.shareNestedCargo = v, s -> s.shareNestedCargo)
        .documentation("Let parent collection and refill use child cargo through their filters.").add()
        .append(new KeyedCodec<>("SlowPacks", Codec.BOOLEAN),
            (s, v) -> s.slowPacks = v, s -> s.slowPacks)
        .documentation("Slow ground movement above FullSpeedPacks. Independent of PackLimit.").add()
        .append(new KeyedCodec<>("FullSpeedPacks", Codec.INTEGER),
            (s, v) -> s.fullSpeedPacks = Math.clamp(v, 1, 4096), s -> s.fullSpeedPacks)
        .documentation("Number carried before the first penalty.").add()
        .append(new KeyedCodec<>("PackPenaltyPercent", Codec.INTEGER),
            (s, v) -> s.penalty = Math.clamp(v, 1, 50), s -> s.penalty)
        .documentation("Ground speed reduction per additional pack, capped at a total of 50 percent.").add()
        .append(new KeyedCodec<>("DrawerFactors", Codec.INT_ARRAY),
            (s, v) -> s.drawerFactors = factors(v, false), s -> s.drawerFactors.clone())
        .documentation("Item capacity multipliers in order of the four ordinary capacity fittings.").add()
        .append(new KeyedCodec<>("LiquidFactors", Codec.INT_ARRAY),
            (s, v) -> s.liquidFactors = factors(v, true), s -> s.liquidFactors.clone())
        .documentation("Liquid capacity multipliers for the same four fittings.").add()
        .append(new KeyedCodec<>("CompactingMultiplier", Codec.INTEGER),
            (s, v) -> s.compacting = Math.clamp(v, 1, 4096), s -> s.compacting)
        .documentation("Base sets of 64 bundles or crates per compacting drawer.").add()
        .append(new KeyedCodec<>("DrawerItemBatch", Codec.INTEGER),
            (s, v) -> s.itemBatch = Math.clamp(v, 1, 256), s -> s.itemBatch)
        .documentation("Item pusher, puller and collector quota per action.").add()
        .append(new KeyedCodec<>("DrawerLiquidBatch", Codec.INTEGER),
            (s, v) -> s.liquidBatch = Math.clamp(v, 1, 64000), s -> s.liquidBatch)
        .documentation("Liquid pusher and puller quota per action in mB.").add()
        .append(new KeyedCodec<>("ConnectedDiscovery", Codec.BOOLEAN),
            (s, v) -> s.discovery = v, s -> s.discovery)
        .documentation("Follow touching stores on newly placed controllers. Existing choices are saved.").add()
        .append(new KeyedCodec<>("ControllerRange", Codec.INTEGER),
            (s, v) -> s.reach = Math.clamp(v, 4, 64), s -> s.reach)
        .documentation("Radius for connected stores, wall links and entrances, from 4 to 64.").add()
        .append(new KeyedCodec<>("DrawerRange", Codec.INTEGER),
            (s, v) -> s.baseRadius = Math.clamp(v, 1, 64), s -> s.baseRadius)
        .documentation("Unfitted radius for marked item and fluid drawers, from 1 to 64.").add()
        .append(new KeyedCodec<>("FittedDrawerRange", Codec.INTEGER),
            (s, v) -> s.fittedRadius = Math.clamp(v, 1, 64), s -> s.drawerRadius(true))
        .documentation("Radius after fitting one Range Fitting, at least DrawerRange and at most 64.").add()
        .build();

    private static volatile StowageSettings active = new StowageSettings();
    private boolean discovery = true;
    private int reach = 15, baseRadius = 8, fittedRadius = 64;
    private int packLimit;
    private boolean nestedFittings = true, shareNestedCargo = true;
    private boolean slowPacks;
    private int fullSpeedPacks = 3;
    private int penalty = 10;
    private int[] drawerFactors = {8,16,24,32}, liquidFactors = {4,8,12,16};
    private int compacting = 8, itemBatch = 4, liquidBatch = 500;

    private static int[] factors(int[] values, boolean liquid) {
        var checked = liquid ? new int[]{4,8,12,16} : new int[]{8,16,24,32};
        if (values == null || values.length != checked.length) return checked;
        for (int i = 0; i < values.length; i++) {
            // Old fluid cabinets stored at most the original item multiplier.
            // Keep that as the absolute on-disk bound across all configurations.
            checked[i] = Math.clamp(values[i], 1, liquid ? 8 * (i + 1) : 4096);
        }
        return checked;
    }

    int multiplier(int grade, boolean liquid) { return (liquid ? liquidFactors : drawerFactors)[grade]; }
    int compacting(int forms) { return compacting * 64 * (forms == 2 ? 9 : 81); }
    int itemBatch() { return itemBatch; }
    int liquidBatch() { return liquidBatch; }

    static void use(StowageSettings settings) { active = settings; }
    static StowageSettings current() { return active; }

    boolean discovery() { return discovery; }
    int reach() { return reach; }
    int drawerRadius(boolean fitted) { return fitted ? Math.max(baseRadius, fittedRadius) : baseRadius; }

    int limit() { return packLimit; }
    boolean slowPacks() { return slowPacks; }
    boolean nestedFittings() { return nestedFittings; }
    boolean shareNestedCargo() { return shareNestedCargo; }

    boolean allows(int carried, int incoming) {
        return packLimit == 0 || (long) carried + incoming <= packLimit;
    }

    int speed(int count) {
        if (!slowPacks || count <= fullSpeedPacks) return 100;
        return 100 - (int) Math.min(50L, (long) penalty * (count - fullSpeedPacks));
    }
}
