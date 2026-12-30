package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/** Optional paid finishes. A preset maps to a built-in render state so a placed block survives its provider. */
public final class FinishPresets {
    private FinishPresets() {}

    public interface Registration extends AutoCloseable { @Override void close(); }

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,39}:[A-Za-z0-9][A-Za-z0-9_.-]{0,55}");
    private static final Pattern ITEM = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.:-]{0,139}");
    private static final ConcurrentHashMap<String, Preset> ACTIVE = new ConcurrentHashMap<>();

    /** Register once during setup. Keep the returned handle and close it on shutdown.
     * Hosts are exact Stowage block item IDs. Regional designs require ordinary tiered barrels.
     * Ingredient assets may load later. Missing or unsuitable items disable the offer. */
    public static Registration register(String id, String label, Finish design, String ingredient, Set<String> hosts) {
        if (id == null || !KEY.matcher(id).matches() || id.regionMatches(true, 0, "Stowage:", 0, 8)
                || label == null || label.isBlank() || label.length() > 32 || label.chars().anyMatch(Character::isISOControl)
                || design == null || design.body() == null || design.trim() == null || design.equals(Finish.NATURAL)
                || !design.equals(Finish.parse(design.code())) || ingredient == null || !ITEM.matcher(ingredient).matches()
                || hosts == null || hosts.isEmpty() || hosts.size() > 128)
            throw new IllegalArgumentException("Invalid finish preset");
        var options = StoreKind.registered();
        for (var host : hosts) {
            if (host == null || !options.contains(host) && !Cistern.TYPES.containsKey(host)
                    || !design.accepts(host))
                throw new IllegalArgumentException("Unsupported finish host " + host);
        }
        var preset = new Preset(id, label, design, ingredient, hosts.stream().sorted().toList());
        if (ACTIVE.putIfAbsent(id, preset) != null) throw new IllegalArgumentException("Duplicate finish " + id);
        return () -> ACTIVE.computeIfPresent(id, (key, current) -> current == preset ? null : current);
    }

    /** Active definitions only. An outstanding quote belongs to one registration, including after an identical reload. */
    record Preset(String id, String label, Finish design, String ingredient, List<String> hosts) {
        String code() { return "2/" + id + "/" + ingredient + "/" + design.code(); }
        boolean live() {
            if (ACTIVE.get(id) != this) return false;
            var item = Item.getAssetMap().getAsset(ingredient);
            return item != null && ingredient.equals(item.getId()) && Cargo.automatic(new ItemStack(ingredient));
        }
        int charge(Finish old, java.util.Map<String,Integer> bill) { return charge(old,bill,null); }
        int charge(Finish old, java.util.Map<String,Integer> bill, String host) {
            int count = design.cost(old, new java.util.HashMap<>(), host);
            if (count > 0) bill.merge(ingredient, count, Integer::sum);
            return count;
        }

        @SuppressWarnings("deprecation")
        ItemStack write(ItemStack original) {
            if (!live() || !Finish.blank(original) && Finish.read(original) == null) return null;
            try {
                var next = original.withMetadata(Finish.DATA, code());
                ItemMetadataValidation.requireValid(next.getMetadata());
                return read(next) == this ? next : null;
            } catch (RuntimeException invalid) {
                return null;
            }
        }
    }

    static List<Preset> available() {
        return ACTIVE.values().stream().filter(Preset::live).sorted(Comparator.comparing(Preset::id)).toList();
    }

    static Preset read(ItemStack stack) {
        return lookup(Finish.brushCode(stack));
    }

    static Preset lookup(String key) {
        if (key == null || !key.startsWith("2/") || key.length() > 280) return null;
        int end = key.indexOf('/',2);
        if (end < 3) return null;
        var entry = ACTIVE.get(key.substring(2,end));
        return entry != null && key.equals(entry.code()) && entry.live() ? entry : null;
    }
}
