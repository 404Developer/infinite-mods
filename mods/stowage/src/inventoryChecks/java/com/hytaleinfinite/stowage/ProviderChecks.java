package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.stowage.FittingProviders.Definition;
import com.hytaleinfinite.stowage.FittingProviders.Host;
import com.hytaleinfinite.stowage.FittingProviders.Role;
import java.util.Set;
import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class ProviderChecks {
    private ProviderChecks() {}
    private static final String ID = "partner:receiving", ITEM = "Fixture_Filter";

    private static void reject(Runnable change) {
        try {
            change.run();
            throw new AssertionError("Bad definition was accepted");
        } catch (IllegalArgumentException rejected) {
            check(true,"Reject invalid fitting");
        }
    }

    static void run(String ore, String torch) {
        var stamp = new ItemPort.StockStamp("test",false);
        var input = new Definition(ID,ITEM,Role.INPUT,true,Set.of(Host.PACK,Host.BARREL));
        var unresolved = new ItemStack("Uninstalled_Partner_Item");
        check(!Cargo.allowed(unresolved) && !Cargo.automatic(unresolved),"Reject the unknown item fallback");
        var module = new ItemStack(ITEM);
        var sample = new ItemStack(ore);
        var light = new ItemStack(torch);
        var barrel = NetworkChecks.create("Stowage_Iron_Barrel");
        var chest = NetworkChecks.create("Stowage_Iron_Chest");
        var shell = new ItemStack(Pack.IRON);
        var shortName = FittingProviders.register(new Definition("partner:small", "Q", Role.OUTPUT, false, Set.of(Host.PACK)));
        try {
            var tiny = Pack.read(shell);
            check(tiny.fit(new ItemStack("Q")) && "Q".equals(Pack.read(tiny.write(shell)).modules("fr-FR")),
                "A one-character provider ID survives the fitting summary");
        } finally { shortName.close(); }
        var pack = Pack.read(shell);
        check(!pack.fit(module) && !StoreGear.install(barrel.gear(),module),"Foreign items require registration");
        reject(() -> new Definition("noNamespace",ITEM,Role.INPUT,true,Set.of(Host.PACK)));
        reject(() -> new Definition(ID,Pack.PICKUP,Role.INPUT,false,Set.of(Host.PACK)));
        reject(() -> new Definition(ID,ITEM,Role.INPUT,false,Set.of()));
        var handle = FittingProviders.register(input);
        ItemStack saved;
        try {
            reject(() -> FittingProviders.register(new Definition("partner:other",ITEM,Role.OUTPUT,true,Set.of(Host.PACK))));
            reject(() -> FittingProviders.register(new Definition(ID,"Fixture_Other",Role.PICKUP,false,Set.of(Host.CHEST))));
            check(input.equals(FittingProviders.definition(ITEM)) && Fitting.type(module)==Fitting.INPUT
                && FittingRule.limit(module)==9 && !Cargo.automatic(module),"Custom role and grade are active");
            var rule = FittingRule.read(module);
            check(rule.sample(sample,9) && !rule.sample(module,9),"Allow ordinary samples only");
            var settings = rule.write(module);
            var sockets = barrel.gear();
            check(StoreGear.install(sockets,settings) && barrel.gear(sockets) && barrel.available(),"Accept a barrel fitting");
            check(!chest.gear(sockets),"The same socket layout cannot evade host restrictions");
            check(barrel.put(sample,false)==1 && barrel.put(light,false)==0,"Use the registered filter on ordinary input");
            check(pack.fit(settings) && pack.fitted(ITEM) && pack.fitted(Fitting.INPUT.id)
                    && !pack.fit(new ItemStack(Fitting.INPUT.id)),"Registered and built-in modules occupy the same role");
            saved = pack.write(shell);
            check(saved!=null && Pack.read(saved).fitted(ITEM),"Pack round trip");
            check(pack.modules().equals("Fixture Filter"), "Retain the provider's full item label");
            var normal = FittingProviders.observe(stamp);
            check(barrel.available() && !normal.equals(stamp),"Registration invalidates route observations");
            var bridge = new Registrations();
            try {
                bridge.record(() -> Containers.registerPortable(ITEM));
                check(!normal.equals(FittingProviders.observe(stamp)) && !barrel.available(),
                    "Adding portable storage to a fitted item closes its live inventory");
            } finally { bridge.close(); }
            check(barrel.available() && !Containers.holdsItems(module),"Removing the bridge restores the ordinary filter");
        } finally {
            handle.close();
        }
        check(!barrel.available() && Pack.read(saved)==null && Fitting.type(module)==null,
            "Removing an active provider must not open a filtered inventory");
        var cold = Cabinet.CODEC.decode(Cabinet.CODEC.encode(barrel));
        check(!cold.available(),"Unresolved provider on cold load");
        var changed = FittingProviders.register(new Definition(ID,ITEM,Role.OUTPUT,true,input.hosts()));
        try {
            check(!barrel.available() && !cold.available() && Pack.read(saved)==null,"A changed role cannot reinterpret an installed item");
        } finally { changed.close(); }
        var replacement = FittingProviders.register(input);
        try {
            handle.close();
            check(cold.available() && cold.put(light,true)==0 && cold.put(sample,true)==1,
                "A late provider can restore an intact barrel without a second load");
            check(barrel.available() && barrel.put(light,true)==0 && Pack.read(saved).fitted(ITEM),
                "Restoring the same contract reopens inventory, old registration cannot remove the new one");
        } finally { replacement.close(); }
        for (var role : Role.values()) {
            var def = new Definition("partner:other","Fixture_Other",role,false,Set.of(Host.CHEST));
            var registration = FittingProviders.register(def);
            try {
                var basic = new ItemStack(def.item());
                var tray = chest.gear();
                check(FittingRule.limit(basic)==4 && StoreGear.install(tray,basic) && StoreGear.valid(chest.spec(),tray)
                    && !Pack.read(shell).fit(basic),"Chest-only registration " + role);
            } finally { registration.close(); }
        }
        var invalid = FittingProviders.register(new Definition("partner:stack",ore,Role.INPUT,false,Set.of(Host.PACK)));
        try { check(!Pack.read(shell).fit(sample),"A stackable partner item is unsafe as a fitting"); }
        finally { invalid.close(); }
    }
}
