package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import org.bson.BsonDocument;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class WildsChecks {
    private WildsChecks() {}

    private static StowageSettings policy(String object) {
        return StowageSettings.CODEC.decode(BsonDocument.parse(object), new ExtraInfo());
    }

    private static void carrying() {
        var defaults = policy("{}");
        check(defaults.itemBatch()==4 && defaults.liquidBatch()==500 && defaults.compacting(2)==4608
            && defaults.compacting(3)==41472 && defaults.multiplier(3,false)==32 && defaults.multiplier(3,true)==16,
            "Reference defaults for drawer operations");
        var batches = policy("{DrawerFactors:[1,3,5,7],LiquidFactors:[-1,2,18,100],DrawerItemBatch:0,DrawerLiquidBatch:99999,CompactingMultiplier:1}");
        var copy = StowageSettings.CODEC.decode(StowageSettings.CODEC.encode(batches, new ExtraInfo()), new ExtraInfo());
        check(copy.itemBatch()==1 && copy.liquidBatch()==64000 && copy.compacting(2)==576
            && copy.multiplier(3,false)==7 && copy.multiplier(0,true)==1 && copy.multiplier(3,true)==32
            && policy("{LiquidFactors:[4,6]}").multiplier(3,true)==16, "Validate and retain the drawer configuration");
        check(defaults.limit() == 0 && defaults.allows(4, 1) && defaults.allows(99, 7)
            && defaults.speed(5) == 100 && defaults.speed(100) == 100, "Carrying is unrestricted by default");
        var cap = policy("{PackLimit:4}");
        check(cap.speed(9) == 100 && cap.allows(3, 1) && !cap.allows(4, 1) && !cap.allows(3, 2)
            && !cap.allows(Integer.MAX_VALUE, 1), "Admission counts a nested pack or pending arrival");
        var slow = policy("{SlowPacks:true}");
        check(slow.allows(8, 1) && slow.speed(3) == 100 && slow.speed(4) == 90
            && slow.speed(Integer.MAX_VALUE) == 50, "Slowdown alone does not limit incoming packs");
        var both = policy("{PackLimit:4,SlowPacks:true,FullSpeedPacks:2,PackPenaltyPercent:10}");
        var saved = StowageSettings.CODEC.encode(both, new ExtraInfo());
        var restored = StowageSettings.CODEC.decode(saved, new ExtraInfo());
        check(restored.speed(1) == 100 && restored.speed(2) == 100 && restored.speed(4) == 80
            && restored.speed(100) == 50 && !restored.allows(4, 1), "Previous four-pack policy survives restart");
        var clamped = policy("{PackLimit:-4,SlowPacks:true,FullSpeedPacks:0,PackPenaltyPercent:500}");
        check(clamped.allows(4, 1) && clamped.speed(1) == 100 && clamped.speed(2) == 50, "Bounds on carrying settings");
    }

    static void run(String ore) {
        var rock = new ItemStack(ore,8);
        for (var id : List.of(Fitting.CARRIER.id, Fitting.CARRIER.upgrade)) {
            var module = new ItemStack(id);
            int reserved = id.equals(Fitting.CARRIER.id) ? 9 : 18;
            for (var shellId : PackCanvas.SHELLS.keySet()) {
                var shell = new ItemStack(shellId);
                var bag = Pack.read(shell);
                int slots = bag.items().getCapacity();
                short end = (short)(slots-reserved);
                bag.items().setItemStackForSlot(end, rock, false);
                check(!bag.fit(module) && bag.items().getItemStack(end).equals(rock), "No occupied slot reservation");
                bag.items().setItemStackForSlot(end, ItemStack.EMPTY, false);
                bag.protect(end);
                check(!bag.fit(module), "No guarded slot reservation");
                bag.protect(end);
                check(bag.fit(module) && !bag.fit(module) && bag.items().getCapacity() == end, "Carrier row cost");
                bag = Pack.read(bag.write(shell));
                check(bag != null && bag.items().getCapacity() == end && bag.unfit((short)0)
                    && bag.items().getCapacity() == slots, "Restore exactly the reserved slots");
            }
        }
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        check(bag.fit(new ItemStack(Fitting.CARRIER.id)) && bag.fit(new ItemStack(Fitting.BEDROLL.id)), "Separate outdoor sockets");
        var mark = new WildsMark(bag.id(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "Chicken", 5);
        var receipt = WildsMark.write(bag,shell,Fitting.CARRIER,mark);
        var occupied = Pack.read(receipt);
        check(mark.equals(WildsMark.on(occupied,Fitting.CARRIER)) && !occupied.unfit((short)0), "No occupied carrier removal");
        var rule = new FittingRule();
        rule.paused = true;
        check(!occupied.configure((short)0,rule), "No pausing while occupied");
        var child = Pack.read(new ItemStack(Pack.FIELD));
        check(child.fit(new ItemStack(Fitting.NEST.id)) && child.manual(receipt) == 0 && Channels.emptyBag(receipt) == null,
            "No occupied nesting or channel");
        check(!bag.fit(occupied.sockets().getItemStack((short)0)), "No receipt transplant");
        check(WildsMark.write(bag,shell,Fitting.CARRIER,
            new WildsMark(UUID.randomUUID(),mark.owner(),mark.world(),mark.serial(),"Chicken",4)) == null, "Reject wrong bag");
        check(WildsMark.write(bag,shell,Fitting.CARRIER,
            new WildsMark(bag.id(),mark.owner(),mark.world(),mark.serial(),"Spider",4)) == null, "Reject forged basic hostility");
        var camp = new WildsMark(bag.id(),mark.owner(),mark.world(),UUID.randomUUID(),"",456);
        var deployed = Pack.read(WildsMark.write(occupied,receipt,Fitting.BEDROLL,camp));
        check(deployed != null && !deployed.removable((short)1) && !deployed.configure((short)1,rule), "Cannot pause or remove active roll");
        check(deployed.upgrade("Stowage_Gold_Kit") && WildsMark.on(Pack.read(deployed.write(shell)),Fitting.CARRIER).equals(mark),
            "Preserve receipt through upgrade");
        check(WildsMark.parse("bad") == null && WildsMark.parse(mark.token()+"/") == null, "Invalid receipt");
        check(WildsCarrier.supported("Chicken",false) && !WildsCarrier.supported("Spider",false)
            && WildsCarrier.supported("Spider",true) && !WildsCarrier.supported("Boss",true)
            && !WildsCarrier.supported("Player",true) && !WildsCarrier.supported("Tamed_Wolf",true), "Closed capture policy");
        carrying();
        check(child.manual(Pack.read(shell).write(shell)) == 1 && WildsLoad.weight(child.write(new ItemStack(Pack.FIELD))) == 2,
            "Nested weight");
        var plans = new WildsPlans();
        check(!plans.save(0,"",bag) && !plans.save(0,"a\nb",bag), "Plan name validation");
        bag.target(rock,8);
        bag.protect(30);
        check(plans.save(0,"Quarry",bag), "Store template");
        var saved = WildsPlans.CODEC.encode(plans, new ExtraInfo());
        var restored = WildsPlans.CODEC.decode(saved, new ExtraInfo());
        check(!restored.apply(0,child) && child.targets().isEmpty(), "Oversized template refuses atomically");
        var another = Pack.read(shell);
        check(restored.apply(0,another) && another.protectedSlot(30) && another.targets().getItemStack((short)0).equals(rock)
            && another.sockets().isEmpty() && another.items().isEmpty(), "Only copy targets and guards");
        effects();
        archive(mark);
        discovery();
    }

    private static void discovery() {
        int scouts = 0, stashes = 0;
        for (int bits = 0; bits < 128; bits++) {
            var id = new UUID(0, bits);
            if (WildsLoot.scout(id, "Trork_Unarmed")) scouts++;
            check(!WildsLoot.scout(id,"Chicken"), "No equipped drop on ineligible roles");
        }
        check(scouts == 1, "Exactly one of 128 possible low hash values selects a scout");
        // Deterministic spread across world seeds, signs and coordinates, without selecting winners.
        var samples = new java.util.Random(8961425);
        for (int i = 0; i < 131072; i++) {
            long seed = samples.nextLong();
            int x = samples.nextInt(), z = samples.nextInt();
            if (WildsLoot.stash(seed,x,150,z,"Zone1_Goblin_Tier3")) stashes++;
            if (WildsLoot.stash(seed,x,150,z,"Furniture_Chest"))
                throw new AssertionError("Stash selected an unlisted table");
        }
        check(stashes > 3700 && stashes < 4500, "One in 32 stash distribution / " + stashes);
    }

    private static void effects() {
        // Each effect is keyed by its own asset ID. Other arrays still carry order.
        String webs = "{EntityEffectId:'Immunity_Webs',RemainingDuration:1.0,Infinite:true}";
        String poison = "{EntityEffectId:'Immunity_Poison',RemainingDuration:1.0,Infinite:true}";
        var before = entity(webs,poison);
        var reversed = entity(poison,webs);
        var first = before.clone();
        var second = reversed.clone();
        check(WildsArchive.sameEntity(before,reversed), "Allow reordering two native cave spider immunities");
        check(before.equals(first) && reversed.equals(second), "Neither archive nor codec input was changed");
        check(!WildsArchive.sameEntity(before,entity(poison,webs.replace("1.0","0.5"))),"An effect value changed");
        check(!WildsArchive.sameEntity(before,entity(poison,poison)),"A second copy cannot replace an effect");
        check(!WildsArchive.sameEntity(entity(webs,webs),reversed),"Reject repeated identifiers in the source");
        check(!WildsArchive.sameEntity(before,entity(webs)),"Reject a missing immunity");
        check(!WildsArchive.sameEntity(before,entity(poison,webs,"{EntityEffectId:'new'}")),"Reject an extra effect");
        check(!WildsArchive.sameEntity(before,entity(poison,"{Unknown:'Immunity_Webs'}")),"Every effect needs an identity");
        check(!WildsArchive.sameEntity(before,entity(poison,webs.replace("Webs","Ice"))),"Reject an unknown replacement");
        reversed.getDocument("Components").getDocument("EffectController").put("Active",new org.bson.BsonInt32(2));
        check(!WildsArchive.sameEntity(before,reversed),"Keep all controller fields");
        var other = second.clone();
        java.util.Collections.reverse(other.getDocument("Components").getArray("Inventory"));
        check(!WildsArchive.sameEntity(before,other),"Order in unrelated arrays is significant");
    }

    private static BsonDocument entity(String... effects) {
        return BsonDocument.parse("{Components:{Inventory:[1,2],EffectController:{ActiveEntityEffects:["
            + String.join(",",effects) + "]}}}");
    }

    private static void archive(WildsMark mark) {
        try {
            var path = Files.createTempDirectory("stowage-wilderness");
            var file = path.resolve(mark.serial() + ".bson");
            try {
                WildsArchive.open(path);
                var doc = WildsArchive.document(mark,new BsonDocument());
                WildsArchive.write(mark.serial(),doc);
                check(doc.equals(WildsArchive.read(mark.serial())), "Read native BSON record");
                WildsArchive.claim(mark,doc);
                check(WildsArchive.read(mark.serial()).containsKey("Claimed"), "Claim survives restart");
                WildsArchive.spent(mark);
                check(WildsArchive.read(mark.serial()).containsKey("Released"), "Retirement survives restart");
                Files.write(file,new byte[]{6,0,0,0,0});
                try {
                    WildsArchive.read(mark.serial());
                    throw new AssertionError("Damaged receipt accepted");
                } catch (IOException expected) { check(true, "Reject truncated archive"); }
            } finally {
                Files.deleteIfExists(file);
                Files.deleteIfExists(path);
            }
        } catch (IOException failure) { throw new AssertionError(failure); }
    }
}
