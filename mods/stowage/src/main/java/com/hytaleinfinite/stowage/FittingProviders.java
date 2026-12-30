package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Optional item definitions for existing Stowage filter and collector roles. A partner supplies
 * its own item, translations, assets and recipe. Stowage checks and persists the host and role.
 * Register during plugin setup and close the returned handle when stopping the plugin.
 */
public final class FittingProviders {
    private FittingProviders() {}

    public enum Host { PACK, CHEST, BARREL, TRUNK, LIMITED }
    public enum Role { INPUT, OUTPUT, PICKUP, MAGNET }
    public interface Registration extends AutoCloseable { @Override void close(); }

    public record Definition(String id, String item, Role role, boolean advanced, Set<Host> hosts) {
        public Definition {
            if (id==null || !id.matches("[A-Za-z0-9_.-]{1,64}:[A-Za-z0-9_.-]{1,64}")
                    || item==null || !item.matches("[A-Za-z0-9_.:-]{1,160}") || item.startsWith("Stowage_")
                    || role==null || hosts==null || hosts.isEmpty())
                throw new IllegalArgumentException("Expected a namespaced fitting ID, partner item, role and hosts");
            hosts = Set.copyOf(hosts);
        }
        // A change of role, owner, grade or allowed hosts cannot reinterpret a previously paid item.
        private String signature() {
            return id + "/" + item + "/" + role + "/" + advanced + "/"
                + hosts.stream().sorted().map(Host::name).collect(java.util.stream.Collectors.joining(","));
        }
    }

    private record Entry(Definition definition, String signature) {}
    private record Table(Map<String,Entry> byItem, long revision) {}
    private record Token(Object route, long revision) {}
    private static volatile Table table = new Table(Map.of(),0);

    public static synchronized Registration register(Definition definition) {
        Objects.requireNonNull(definition);
        var old = table.byItem();
        if (old.containsKey(definition.item()) || Fitting.ITEMS.containsKey(definition.item())
                || old.values().stream().anyMatch(e -> e.definition().id().equals(definition.id())))
            throw new IllegalArgumentException("Duplicate fitting ID or item " + definition.id());
        var entry = new Entry(definition,definition.signature());
        var updated = new HashMap<>(old);
        updated.put(definition.item(),entry);
        table = new Table(Map.copyOf(updated),table.revision()+1);
        return () -> remove(entry);
    }

    private static synchronized void remove(Entry entry) {
        String key = entry.definition().item();
        if (table.byItem().get(key)!=entry) return;
        var updated = new HashMap<>(table.byItem());
        updated.remove(key);
        table = new Table(Map.copyOf(updated),table.revision()+1);
    }

    public static Definition definition(String item) {
        var entry = item==null ? null : table.byItem().get(item);
        return entry==null ? null : entry.definition();
    }

    static ItemPort.StockStamp observe(ItemPort.StockStamp stamp) {
        long revision = revision() + Compaction.revision();
        return stamp==null || stamp.dynamic() || revision==0 ? stamp
            : new ItemPort.StockStamp(new Token(stamp.token(),revision),false);
    }

    static String signature(ItemStack item) {
        var entry = table.byItem().get(item.getItemId());
        return entry==null ? null : entry.signature();
    }

    static boolean permits(ItemStack item, Host host) {
        if (Fitting.ITEMS.containsKey(item.getItemId())) return true;
        Definition extra = definition(item.getItemId());
        return extra!=null && extra.hosts().contains(host) && Cargo.resolved(item) && item.getItem().getMaxStack()==1
            && !Containers.holdsItems(item);
    }

    static Host host(StoreKind kind) {
        return switch (kind.family()) {
            case CHEST -> Host.CHEST;
            case BARREL -> Host.BARREL;
            case TRUNK -> Host.TRUNK;
            case LIMITED -> Host.LIMITED;
            default -> null;
        };
    }

    /** Recheck live trays after provider unload, including those held through a controller. */
    @SuppressWarnings("deprecation")
    static boolean current(ItemStack item, Host host) {
        if (Fitting.ITEMS.containsKey(item.getItemId())) return true;
        if (host==null || !permits(item,host)) return false;
        var meta = item.getMetadata();
        if (meta==null || !meta.isDocument(FittingRule.KEY)) return false;
        var rule = meta.getDocument(FittingRule.KEY);
        return rule.isString("Provider") && rule.getString("Provider").getValue().equals(signature(item));
    }

    static long revision() { return table.revision() + Containers.portableRevision(); }

    static ItemStack mount(ItemStack module) {
        if (Fitting.ITEMS.containsKey(module.getItemId())) return Disposal.mount(module);
        var rule = FittingRule.read(module);
        return rule==null || rule.provider==null ? null : rule.write(module);
    }
}
