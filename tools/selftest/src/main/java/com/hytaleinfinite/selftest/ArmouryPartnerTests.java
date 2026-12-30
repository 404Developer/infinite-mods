package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.StoreKind;
import java.util.HashSet;
import java.util.function.BiConsumer;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;

import static com.hytaleinfinite.api.world.Direction.UP;

/** An independently defined wearable, its optional pouch and an untagged portable inventory. */
final class ArmouryPartnerTests {
    private static final int X = 2053, Y = 219, Z = 2075, MAX = 4096;
    private final World world;
    private final BiConsumer<Boolean,String> check;

    ArmouryPartnerTests(World world,BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
    }

    private static ItemStack piece(int i) {
        var plate = new BsonDocument("Setting",new BsonString((i & 1)==0 ? "Silver" : "Red"))
            .append("Charge",new BsonInt32(i*3));
        var data = new BsonDocument("Maker",new BsonString("Harbour"))
            .append("Serial",new BsonInt32(i))
            .append("Name",new BsonString("Crew " + i))
            .append("Mount",plate);
        return new ItemStack("Trial_Harness",1,data).withDurability(1 + i%119);
    }

    private void test(boolean yes, String what) { check.accept(yes,"F06 / " + what); }
    private ItemPort port(int i) { return ItemLookup.find(world,X+i,Y,Z,UP); }

    private void guard() {
        var tool = piece(0);
        var carrier = tool.withMetadata("TrialPocket",Codec.INTEGER,42);
        var foreign = new ItemStack("Trial_Satchel");
        test(tool.getItem().getArmor()!=null && tool.getItem().getMaxStack()==1 && tool.getMaxDurability()==120
            && !Containers.holdsItems(tool) && Containers.holdsItems(foreign) && Containers.holdsItems(carrier),
            "Partner equipment and conditional storage");
        for (int i : new int[]{0,1,3}) {
            var target = port(i);
            test(target.insert(carrier,true)==0 && target.insert(carrier,false)==0 && target.insert(foreign,false)==0
                && target.insert(new ItemStack("Trial_Bag"),false)==0,"Tagged and untagged storage refused at " + i);
        }
        test(port(1).insert(new ItemStack("Trial_Filter"),false)==0 && port(3).insert(tool,true)==1,
            "A single item is not necessarily equipment");
        var extra = new Registrations();
        var other = new Registrations();
        try {
            extra.record(() -> Containers.registerPortable("Trial_Harness"));
            other.record(() -> Containers.registerPortable("Trial_Harness"));
            test(Containers.holdsItems(tool) && port(3).insert(tool,false)==0,"Two independent bridges");
            other.close();
            test(Containers.holdsItems(tool),"One bridge remains");
        } finally {
            extra.close();
            other.close();
        }
        test(!Containers.holdsItems(tool) && Containers.holdsItems(carrier) && port(3).insert(tool,true)==1,
            "Removing the extra bridges leaves the original rule");
    }

    private void full() {
        var actual = new HashSet<ItemStack>();
        int[] entries = {0};
        port(1).visitStock((i,n) -> {
            if (n!=1 || !actual.add(i)) throw new AssertionError("Duplicate or stacked harness " + i);
            entries[0]++;
        });
        test(entries[0]==MAX && actual.size()==MAX && port(0).insert(piece(MAX),true)==0
            && port(1).insert(piece(MAX),false)==0,"Full cabinet has 4096 independent items");
        for (int i=0;i<MAX;i++) {
            if (!actual.remove(piece(i))) throw new AssertionError("Changed name, wear or attached plate on " + i);
        }
        test(actual.isEmpty(),"All 4096 exact variants returned");
    }

    private void race() {
        var direct = port(0);
        var remote = port(1).stockSources().getFirst();
        for (int i : new int[]{0,17,127,2049,4095}) {
            var chosen = piece(i);
            test(chosen.equals(remote.extract(1,chosen::equals,true)) && chosen.equals(direct.extract(1,chosen::equals,true)),
                "Both sides see serial " + i);
            var first = i%2==0 ? direct : remote;
            var last = first==remote ? direct : remote;
            test(chosen.equals(first.extract(1,chosen::equals,false)) && last.extract(1,chosen::equals,false)==null
                && last.insert(chosen,false)==(last==remote ? 0 : 1),"One exact debit for " + i);
            if (last==remote) test(direct.insert(chosen,false)==1,"Return the direct withdrawal");
        }
    }

    void play(int tick) {
        if (tick==0) {
            for (int i : new int[]{0,1,3}) test(Blocks.place(world,X+i,Y,Z,
                i==0 ? StoreKind.ARMOURY : i==1 ? Cabinet.CONTROLLER : Cabinet.CHEST,UP),"Place partner test " + i);
        }
        if (tick==5) guard();
        if (tick>=10 && tick<266) {
            int start = 16*(tick-10);
            var input = port(tick%2);
            for (int i=start;i<start+16;i++) {
                if (input.insert(piece(i),false)!=1) throw new AssertionError("Failed to fill armoury slot " + i);
            }
        }
        if (tick==270) full();
        if (tick==275) race();
    }

    void verify() {
        full();
        race();
    }
}
