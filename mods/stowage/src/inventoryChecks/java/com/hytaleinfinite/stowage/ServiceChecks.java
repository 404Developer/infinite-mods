package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.entity.ServiceDose;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.util.List;
import java.util.UUID;
import static com.hytaleinfinite.stowage.InventoryChecks.check;
import static com.hytaleinfinite.stowage.ServiceMode.*;

/** Real inventory codecs and trial settings. Live player effects are covered by ServiceTests. */
final class ServiceChecks {
    private static void conditions() {
        var plan = new PotionPlan();
        var potion = new ItemStack("Potion_Health_Lesser");
        check(plan.label(potion).equals("Never") && !PotionPlan.valid(plan.save(),4),
            "No permission on an empty list");
        plan.cycle(new ItemStack("Plant_Crop_Mushroom_Glowing_Red"),4);
        check(plan.save().length==0,"A harmful ration can never become an automatic potion");
        for (var when : PotionPlan.When.values()) {
            if (when==PotionPlan.When.NEVER) continue;
            plan.cycle(potion,4);
            var task = new ServiceState.Binding();
            task.serial = UUID.randomUUID();
            task.host = UUID.randomUUID();
            task.mode = CONDITIONS.name();
            task.potions = plan.save();
            var saved = ServiceState.Binding.CODEC.decode(ServiceState.Binding.CODEC.encode(task));
            check(PotionPlan.valid(saved.potions,4) && saved.setting(Fitting.CONSUMABLE)==CONDITIONS
                && saved.serial.equals(task.serial) && saved.host.equals(task.host)
                && saved.potions[0].trigger()==when && plan.always()==(when==PotionPlan.When.ALWAYS),
                "Serialised personal condition "+when);
            check(!PotionPlan.valid(new PotionPlan.Entry[]{saved.potions[0],saved.potions[0]},4),
                "Conflicting potion authorisations stay inert");
        }
        plan.cycle(potion,4);
        check(plan.save().length==0,"Never revokes the rule");
        plan.cycle(potion,4);
        for (int i=0; i<22; i++) plan.adjust(potion,5);
        check(plan.label(potion).endsWith("100%"),"Health threshold ceiling");
        for (int i=0; i<22; i++) plan.adjust(potion,-5);
        check(plan.label(potion).equals("Health below 5%"),"Health threshold floor");
        for (var id : List.of("Potion_Health","Potion_Health_Large","Potion_Antidote","Potion_Stamina"))
            plan.cycle(new ItemStack(id),4);
        check(plan.save().length==4 && PotionPlan.valid(plan.save(),4)
            && PotionPlan.find(plan.save(),"Potion_Stamina")==null,"Basic consumes four explicit slots");
        plan.cycle(new ItemStack("Potion_Stamina"),8);
        check(!PotionPlan.valid(plan.save(),4) && PotionPlan.valid(plan.save(),8),"No implicit downgrade of consent");
        for (int invalid : new int[]{-1,0,101,Integer.MAX_VALUE})
            check(!PotionPlan.valid(new PotionPlan.Entry[]{new PotionPlan.Entry("Potion_Stamina",
                PotionPlan.When.HURT,invalid)},4),"Out-of-range health percentage");
        var legacy = ServiceState.Binding.CODEC.decode(new org.bson.BsonDocument("Mode",new org.bson.BsonString("HURT")));
        check(legacy.potions==null && legacy.setting(Fitting.CONSUMABLE)==HURT,
            "Existing single-condition permission keeps its scope");
    }

    static void run(String ore) {
        conditions();
        jsonInventory();
        providers();
        for (var kind : List.of(Fitting.FEEDING, Fitting.CONSUMABLE, Fitting.ANVIL, Fitting.SMITHY, Fitting.EXPERIENCE)) {
            for (var key : Fitting.ITEMS.keySet()) {
                if (Fitting.ITEMS.get(key) != kind) continue;
                var serial = UUID.randomUUID();
                var module = new ItemStack(key).withMetadata(ServiceState.SERIAL, serial);
                var rule = FittingRule.read(module);
                check(rule != null && !rule.paused, "New utility is manual");
                if (kind.filter) {
                    check(rule.sample(new ItemStack(ore), FittingRule.limit(module)), "Utility filter accepts a sample");
                    module = rule.write(module);
                    check(FittingRule.read(module).matches(new ItemStack(ore, 2), null), "Utility filter exact quantity");
                }
                for (var tier : StoreKind.TIERS) {
                    var shell = new ItemStack("Stowage_" + tier + "_Pack");
                    var bag = Pack.read(shell);
                    check(bag.fit(module) && !bag.fit(module), "Unique service socket");
                    bag = Pack.read(bag.write(shell));
                    check(bag != null && kind.active(bag.sockets()) != null
                        && serial.equals(bag.sockets().getItemStack((short)0).getFromMetadataOrNull(ServiceState.SERIAL)),
                        "Service serial survives save");
                    rule.paused = true;
                    check(bag.configure((short)0, rule) && kind.active(bag.sockets()) == null, "Disabled utility");
                    rule.paused = false;
                    var store = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 2);
                    check(StoreGear.install(store, module) == kind.store, "Trade fittings are portable only");
                }
            }
        }
        check(Rations.eligible(49,100,50) && !Rations.eligible(50,100,50) && !Rations.eligible(Float.NaN,100,50)
            && !Rations.eligible(1,0,50), "Strict and finite thresholds");
        check(Rations.dose(Fitting.FEEDING, LOW, "Food_Pie_Apple").effects().size() == 3, "Pie carries three effects");
        check(Rations.dose(Fitting.CONSUMABLE, LOW, "Potion_Health_Lesser").vessel().equals("Potion_Empty_Small"),
            "Small flask returned");
        check(Rations.dose(Fitting.CONSUMABLE, LOW, "Potion_Stamina") == null
            && Rations.dose(Fitting.CONSUMABLE, ANTIDOTE, "Potion_Antidote").effects().equals(List.of("Antidote")),
            "Potion condition and cure");
        check(!TOXIC.automatic(Fitting.FEEDING) && !choices(Fitting.FEEDING, false).contains(TOXIC)
            && Rations.dose(Fitting.FEEDING, LOW, "Plant_Crop_Mushroom_Glowing_Red") == null
            && Rations.dose(Fitting.CONSUMABLE, LOW, "Potion_Poison") == null, "No incidental poison or decoration");
        var cooldown = new ServiceState();
        cooldown.paid(15);
        check(cooldown.clone().remaining(15) > 0 && cooldown.remaining(30) <= 3000, "Distinct cooldown categories");
        check(PortableTrade.repaired(100, 90, 45, "Iron") == 85 && PortableTrade.repaired(100, 90, 89, "Iron") < 0
            && PortableTrade.repaired(100, 90, 45, "Goblin") == 90, "Wear and zero benefit");
        check(PortableTrade.validName("Ship's bell") && !PortableTrade.validName("x\nY")
            && !PortableTrade.validName("a".repeat(29)), "Safe display text");
        check("Armor_Iron_Chest".equals(PortableTrade.upgrade("Armor_Copper_Chest"))
            && "Tool_Pickaxe_Thorium".equals(PortableTrade.upgrade("Tool_Pickaxe_Iron"))
            && PortableTrade.upgrade("Weapon_Sword_Adamantite") == null
            && PortableTrade.upgrade("Other_Iron") == null, "Metal upgrade routes");
        for (int n : new int[] {0, 1, 125, 1199, 1200, Integer.MAX_VALUE}) {
            for (int target : new int[] {0, 1, 700, 1200, Integer.MAX_VALUE}) {
                for (int held : new int[] {0, 1, 600, 1199, 1200}) {
                    var vessel = new ExperienceProvider.Vessel(held, 1200);
                    for (var flow : List.of(DRAIN, REFILL, BALANCE)) {
                        int d = ExperiencePump.delta(flow, n, target, vessel);
                        long after = (long)n + d;
                        check(held - d >= 0 && held - d <= 1200 && after >= Math.min(n, target)
                            && after <= Math.max(n, target) && after + held - d == (long)n + held
                            && (flow != DRAIN || d <= 0) && (flow != REFILL || d >= 0), "Bounded XP transfer");
                    }
                }
            }
        }
    }
    private static void providers() {
        var provider = new ExperienceProvider() {
            public String name() { return "Fixture"; }
            public int points(Ref<EntityStore> ref) { return 0; }
            public int level(int value) { return value; }
            public int threshold(int level) { return level; }
            public boolean exchange(Ref<EntityStore> ref, int from, int to, java.util.function.BooleanSupplier commit) { return false; }
            public Vessel inspect(ItemStack item) { return null; }
            public ItemStack fill(ItemStack item, int points) { return null; }
            public Repair mend(ItemStack item, int budget) { return null; }
        };
        var old = ExperienceProvider.register(provider);
        old.run();
        var current = ExperienceProvider.register(provider);
        old.run();
        check(ExperienceProvider.current() == provider && provider.liquid() == null, "Stale closes cannot unbind a provider");
        var duplicate = ExperienceProvider.register(provider);
        check(ExperienceProvider.current() == null, "Ambiguous currency is unavailable");
        duplicate.run();
        duplicate.run();
        check(ExperienceProvider.current() == provider, "Double close does not revoke a sibling");
        current.run();
        check(ExperienceProvider.current() == null, "Provider is optional");

        var dose = new ServiceDose("FixtureDose", ServiceDose.Kind.HEALTH, "Heal", null);
        var remove = ServiceDose.register(dose);
        var other = ServiceDose.register(dose);
        check(ServiceDose.find(dose.item()) == null, "Doses require unique declarations");
        remove.run();
        remove.run();
        check(ServiceDose.find(dose.item()) == dose, "Late cleanup leaves the new declaration");
        other.run();
        check(ServiceDose.find(dose.item()) == null, "No declaration after unload");

        var fluid = new ExperienceProvider.Liquid("Fixture", 7).id();
        check(!fluid.equals(new ExperienceProvider.Liquid("Fixture", 10).id())
            && !fluid.equals(new ExperienceProvider.Liquid("Other", 7).id()), "Unique XP per rate and economy");
        for (int rate : new int[]{1,7,10,1000}) for (int n : new int[]{0,1,90,Integer.MAX_VALUE})
            for (int target : new int[]{0,5,99,Integer.MAX_VALUE}) for (int amount : new int[]{0,1,7,1246,1250})
                for (var flow : List.of(TANK_DRAIN,TANK_REFILL,TANK_BALANCE)) {
                    int d = ExperienceTank.delta(flow,n,target,amount,1250,rate);
                    long after = (long)n + d;
                    int next = amount - d * rate;
                    check(next >= 0 && next <= 1250 && Math.abs(d * rate) <= 1000
                        && after >= Math.min(n,target) && after <= Math.max(n,target)
                        && after * rate + next == (long)n * rate + amount
                        && (flow != TANK_DRAIN || d <= 0) && (flow != TANK_REFILL || d >= 0), "Whole points conserved");
                }
        check(ExperienceTank.delta(TANK_DRAIN, 211,0,0,1250,7) == -142
            && ExperienceTank.delta(TANK_REFILL, 0,50,6,1250,7) == 0
            && ExperienceTank.delta(TANK_BALANCE, 3,0,1246,1250,7) == 0, "No fractional deposits or draws");
    }

    @SuppressWarnings("deprecation")
    private static void jsonInventory() {
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        bag.protect(5);
        check(bag.fit(new ItemStack(Fitting.CELL.id)) && bag.fit(new ItemStack(Fitting.EXPERIENCE.id)), "XP plus power fitting");
        var written = bag.write(shell);
        var data = org.bson.BsonDocument.parse(written.getMetadata().toJson());
        var saved = data.getDocument("StowagePack");
        check(saved.isInt32("Protected") && saved.isInt32("ProtectedHigh"), "JSON stores small guards as 32-bit integers");
        var restored = Pack.read(written.withMetadata(data));
        check(restored != null && restored.protectedSlot(5) && restored.fitted(Fitting.CELL.id)
            && restored.fitted(Fitting.EXPERIENCE.id), "Exact guard bits and nested long field reload");
        check(saved.isInt32("Protected"), "Read leaves raw JSON item alone");
        saved.put("Protected", new org.bson.BsonDouble(32));
        check(Pack.read(written.withMetadata(data)) == null, "Never coerce a floating point mask");
        var trunk = new ItemStack("Stowage_Iron_Travel_Trunk");
        var store = Packed.read(trunk);
        var tray = store.gear();
        check(StoreGear.install(tray,new ItemStack(Fitting.EXPERIENCE.id)) && store.gear(tray), "Fit a travel trunk");
        var sealed = Packed.write(store,trunk);
        var json = org.bson.BsonDocument.parse(sealed.getMetadata().toJson());
        var again = Packed.read(sealed.withMetadata(json));
        check(again != null && again.revision() == store.revision() && again.id().equals(store.id())
            && again.rule(Fitting.EXPERIENCE) != null, "Trunk revision and fitting survive player JSON storage");
    }
}
