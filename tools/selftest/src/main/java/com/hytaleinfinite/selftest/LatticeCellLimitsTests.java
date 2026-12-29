package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hytaleinfinite.lattice.CellTransaction;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.lattice.CellWorkbench;
import com.hytaleinfinite.lattice.CellContents;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ItemHint;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import java.util.Locale;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Byte and type boundaries through the same ports used by pipes and terminals. */
record LatticeCellLimitsTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final int MANY=Integer.MAX_VALUE;
    private static final ItemStack A=new ItemStack("Ingredient_Bar_Iron"), B=new ItemStack("Ingredient_Bar_Copper");
    private static ItemStack key(int i) { return A.withMetadata("BatchNumber",Codec.INTEGER,i); }
    private static ItemStack part(String id) { return new ItemStack("Lattice_"+id); }
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice cell bounds • "+what); }
    private Device at(int i) { return Device.at(world,x,y,z+i); }
    private ItemPort port() { return at(2).port(UP); }
    private void mount(ItemStack cell) {
        at(1).bays().setItemStackForSlot(SLOT,cell,false);
        at(1).changed();
    }
    private CellContents snapshot() { return CellContents.read(at(1).bays().getItemStack(SLOT)); }
    private int count(ItemStack sample) { return snapshot().count(sample); }
    private boolean configure(String type,ItemStack[] filters,String... cards) {
        var bench=at(0);
        bench.bays().setItemStackForSlot(SLOT,part(type),false);
        for (var filter:filters) {
            bench.configure(UP,filter,0,0);
            if (!CellWorkbench.apply(bench).endsWith("filters saved")) return check(false,"apply "+filter);
        }
        for (var card:cards) {
            bench.card().setItemStackForSlot(SLOT,part(card+"_Card"),false);
            var reply=CellWorkbench.apply(bench);
            if (!reply.equals("Upgrade installed")) return check(false,"fit "+card+" "+reply);
        }
        var cell=bench.bays().getItemStack(SLOT);
        bench.bays().clear();
        bench.changed();
        mount(cell);
        return true;
    }

    void run(boolean resume) {
        if (!resume) {
            String[] blocks={"Cell_Workbench","Drive","Interface","Creative_Energy_Cell"};
            for (int i=0;i<blocks.length;i++) test.place(x,y,z+i,"Lattice_"+blocks[i],UP);
        }
        test.later(16,()->test.when(()->at(2)!=null && at(2).online(),75,()->{
            if (!check(at(2)!=null && at(2).online(),"live interface")) return;
            if (resume) restore();
            else fill();
        }));
    }

    private String preview() {
        var stack=at(1).bays().getItemStack(SLOT);
        var info=stack.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        if (info==null || info.getDescription()==null) return "";
        var description=info.getDescription();
        var result=new StringBuilder(description.getRawText());
        if (description.getChildren()!=null) for (var line:description.getChildren())
            result.append(line.getRawText()!=null ? line.getRawText() : line.getMessageId());
        return result.toString();
    }

    private void costs() {
        var heading=Message.raw("High").bold(true).insert(" priority\nSecond").insert(" half");
        check(BlockScreen.tooltipLines("en-US",heading,Message.translation("unlisted.third"),Message.raw("Last"))
                .equals(List.of("High priority","Second half","unlisted.third","Last")),
            "concatenate styled runs before splitting each tooltip section");
        check(BlockScreen.tooltipLines("en-US",Message.translation("one"),Message.translation("two"))
                .equals(List.of("one","two")),"two untranslated keys stay on separate lines");
        var ball=part("Matter_Ball");
        var icon=ItemHint.withCost(ball,"en-US");
        var hint=icon.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var fields=BlockScreen.tooltipLines("en-US",hint.getDescription());
        check(fields.equals(List.of("Condenser cost","256 items or 32000 mB each"))
            && ball.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC)==null && ItemHint.withCost(A,"en-US")==A,
            "translated Matter Ball cost splits after substitution "+fields);

        var data=new ItemDisplayMetadata(Message.raw("Spare"),Message.raw("123456 ×\nReserve"));
        var special=part("Singularity").withQuantity(7).withMetadata(ItemDisplayMetadata.KEYED_CODEC,data);
        var shown=ItemHint.withCost(special,"test-fallback");
        var label=shown.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
        var lines=BlockScreen.tooltipLines("test-fallback",label.getDescription());
        check(lines.equals(List.of("123456 ×","Reserve","Condenser cost","256000 items or 32000000 mB each"))
            && shown.getQuantity()==7 && "Spare".equals(label.getName().getRawText())
            && special.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getDescription().getRawText().equals("123456 ×\nReserve"),
            "language fallback preserves name, count and original description "+lines);
    }

    private void hints() {
        costs();
        long[] inputs={0,1,1023,1024,1536,10240,12345,123456,999L<<10,1000L<<10,1023L<<10,
            1L<<20,1L<<30,3L<<29,1L<<40,5L<<39,999L<<40,1000L<<40,1L<<50,1L<<60,Long.MAX_VALUE};
        String[] expected={"0 B","1 B","1023 B","1 KiB","1.5 KiB","10 KiB","12.06 KiB","120.6 KiB","999 KiB",
            "0.977 MiB","0.999 MiB","1 MiB","1 GiB","1.5 GiB","1 TiB","2.5 TiB","999 TiB","0.977 PiB","1 PiB","1 EiB","8 EiB"};
        for (int i=0;i<expected.length;i++) {
            String result=ItemHint.bytes(inputs[i],Locale.US);
            if (!expected[i].equals(result)) { check(false,"capacity "+inputs[i]+" got "+result); return; }
        }
        check(ItemHint.bytes(1536,Locale.GERMAN).equals("1,5 KiB"),"21 byte boundaries plus local decimal");
        check(ItemHint.lines("Top\nBottom"+" line","Middle\r\nEnd","A","B").equals(
            List.of("Top","Bottom line","Middle","End","A","B")),"split assembled labels and preserve separate lines");
        check(ItemHint.lines("First\n\nSecond","Third").equals(List.of("First","","Second","Third")),
            "translated paragraph breaks and no extra separators");
    }

    private void wide() {
        final long huge=Long.MAX_VALUE;
        final long oneTank=2_080_768_000L;
        var drive=at(1);
        var bench=at(0);
        mount(part("Fluid_Cell_256K"));
        drive.bays().setItemStackForSlot((short)1,part("Fluid_Cell_256K"),false);
        drive.changed();
        try (var tx=at(2).beginCellTransaction()) {
            check(tx.fill("Lava",Long.MIN_VALUE)==0 && tx.fill("Lava",huge)==2*oneTank
                && tx.volume("Lava")==2*oneTank && tx.commit(),"two cartridges commit 4161536000 mB");
        }
        try (var tx=at(2).beginCellTransaction()) {
            check(tx.volume("Lava")==2*oneTank && tx.drain(drive,0,"Lava",huge)==oneTank
                && tx.fill(drive,0,"Lava",huge)==oneTank && tx.drain("Lava",huge)==2*oneTank
                && tx.volume("Lava")==0 && tx.commit(),"indexed refill and full long drain");
        }
        drive.bays().clear();
        mount(part("Item_Cell_1K"));
        var tool=part("Phase_Pickaxe");
        try (var tx=at(2).beginCellTransaction()) {
            check(tx.insert(tool,-1L)==0 && tx.insert(tool,huge)==8128 && tx.commit() && count(tool)==8128,
                "maximum long offer of tools stops at 8128");
        }
        if (!configure("Item_Cell_1K",new ItemStack[]{A,B},"Void")) return;
        try (var tx=at(2).beginCellTransaction()) {
            check(tx.insert(A,huge)==huge && tx.insert(drive,0,A,huge)==huge && tx.insert(B,huge)==huge
                && tx.insert(key(4),huge)==0 && tx.commit() && count(A)==8128 && count(B)==0,
                "filtered maximum void accepts two allowed keys only");
        }
        if (!configure("Item_Cell_1K",new ItemStack[0],"Void")) return;
        try (var tx=at(2).beginCellTransaction()) {
            check(tx.insert(A,huge)==huge && tx.count(A)==8128 && tx.insert(B,huge)==0
                && tx.extract(drive,0,A,huge)==8128 && tx.commit() && count(A)==0,
                "unfiltered maximum void protects unknown keys");
        }
        var card=part("Void_Card");
        bench.bays().setItemStackForSlot(SLOT,drive.bays().getItemStack(SLOT),false);
        drive.bays().clear();
        if (!check(CellWorkbench.remove(bench,card,true).equals("Card returned to tray")
            && card.equals(bench.card().getItemStack(SLOT)),"recover the original void card")) return;
        card=bench.card().getItemStack(SLOT);
        bench.card().setItemStackForSlot(SLOT,part("Equal_Distribution_Card"),false);
        if (!check(CellWorkbench.apply(bench).equals("Upgrade installed"),"swap to equal shares")) return;
        mount(bench.bays().getItemStack(SLOT));
        bench.bays().clear();
        try (var tx=at(2).beginCellTransaction()) {
            boolean ok=true;
            for (int i=0;i<63;i++) ok&=tx.insert(key(i),huge)==(i==62 ? 6 : 67);
            if (!check(ok && tx.commit() && snapshot().state().equals("Full"),
                "maximum long offers fill 62 shares of 67 then six")) return;
        }
        bench.bays().setItemStackForSlot(SLOT,drive.bays().getItemStack(SLOT),false);
        drive.bays().clear();
        bench.card().setItemStackForSlot(SLOT,card,false);
        if (!check(CellWorkbench.apply(bench).equals("Upgrade installed"),"refit void to full media")) return;
        mount(bench.bays().getItemStack(SLOT));
        bench.bays().clear();
        try (var tx=at(2).beginCellTransaction()) {
            check(tx.insert(key(0),huge)==huge && tx.insert(B,huge)==0 && tx.commit()
                && count(key(0))==67 && count(key(62))==6,"void after refit protects the sixty-fourth type");
        }
    }

    private static final List<String> FLUIDS=List.of("Water","Lava","CrudeOil","HeavyOil","Naphtha","Diesel",
        "Biofuel","Steam","Honey","Chocolate","Milk","BuildersTea","MosshornMilk","Poison","Turbofuel",
        "SulfuricAcid","MineralSlurry","SiliconWash","StrangeMatter");

    private static long put(CellTransaction tx,boolean wet,int type,long n) {
        return wet ? tx.fill(FLUIDS.get(type),n) : tx.insert(key(type),n);
    }
    private static long take(CellTransaction tx,boolean wet,int type,long n) {
        return wet ? tx.drain(FLUIDS.get(type),n) : tx.extract(key(type),n);
    }

    private void capacity(String shell,int tier,boolean wet) {
        var id=shell+(wet ? "Fluid" : "Item")+"_Cell_"+tier+"K";
        int limit=wet ? 18 : 63;
        long single=(wet ? 8_128_000L : 8_128L)*tier;
        long mixed=(wet ? 7_040_000L : 4_160L)*tier;
        mount(part(id));
        try (var tx=at(2).beginCellTransaction()) {
            check(put(tx,wet,0,Long.MAX_VALUE)==single && put(tx,wet,0,1)==0 && put(tx,wet,1,1)==0,
                id+" single key ceiling "+single);
            // Close without committing. The next trial must see no residue.
        }
        var data=snapshot();
        check(data.types()==0 && data.typeLimit()==limit && data.usedBytes()==0 && data.capacityBytes()==1024*tier,
            id+" preview rolls back with the right type and byte limits");
        try (var tx=at(2).beginCellTransaction()) {
            boolean ok=true;
            for (int i=0;i<limit;i++) ok&=put(tx,wet,i,1)==1;
            check(ok && put(tx,wet,limit,1)==0 && tx.commit(),id+" admits exactly "+limit+" types");
        }
        data=snapshot();
        check(data.state().equals("Types") && data.types()==limit && data.usedBytes()==8L*tier*limit+(wet ? 1 : 8),
            id+" charges for each type and rounds the combined remainder once");
        try (var tx=at(2).beginCellTransaction()) {
            check(take(tx,wet,1,2)==1 && put(tx,wet,limit,1)==1 && put(tx,wet,1,1)==0
                && put(tx,wet,0,Long.MAX_VALUE)==mixed-limit && tx.commit(),
                id+" trades one type and fills to "+mixed);
        }
        var stack=at(1).bays().getItemStack(SLOT);
        mount(ItemStack.CODEC.decode(ItemStack.CODEC.encode(stack,new ExtraInfo()),new ExtraInfo()));
        data=snapshot();
        long first=wet ? data.volume(FLUIDS.getFirst()) : data.count(key(0));
        check(data.state().equals("Full") && data.types()==limit && data.usedBytes()==data.capacityBytes()
            && first==mixed-limit+1,id+" all types at the saved byte ceiling");
        try (var tx=at(2).beginCellTransaction()) {
            boolean ok=take(tx,wet,1,1)==0 && take(tx,wet,0,Long.MAX_VALUE)==first;
            for (int i=2;i<=limit;i++) ok&=take(tx,wet,i,2)==1;
            check(ok && tx.commit() && snapshot().state().equals("Empty") && snapshot().usedBytes()==0,
                id+" returns each key once and releases its overhead");
        }
    }

    private void tiers() {
        for (int tier:new int[]{1,4,16,64,256}) for (String shell:List.of("","Portable_")) {
            capacity(shell,tier,false);
            capacity(shell,tier,true);
        }
        check(snapshot().types()==0,"all cell sizes and both case types");
    }

    private void fill() {
        hints();
        tiers();
        wide();
        var items=port();
        var tank=FluidLookup.find(world,x,y,z+2,UP);
        mount(part("Fluid_Cell_256K"));
        int volume=40_000_000;
        check(tank!=null && tank.insert("Lava",volume,true)==volume && tank.amount()==0
            && tank.insert("Lava",volume,false)==volume && tank.amount()==volume && snapshot().volume("Lava")==volume
            && snapshot().fluids().size()==1 && snapshot().items().isEmpty()
            && preview().contains("40000000 mB   Lava") && preview().contains("256 KiB")
            && tank.extract("Lava",volume,true)==volume && tank.amount()==volume
            && tank.extract("Lava",volume,false)==volume && tank.amount()==0,"40000 buckets round trip");
        int max=2_080_768_000;
        check(tank.insert("Water",MANY,false)==max && tank.insert("Water",1,true)==0
            && tank.extract("Water",MANY,false)==max,"256K single-fluid byte ceiling");
        mount(part("Item_Cell_1K"));
        var small=A.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Tiny"),null));
        var large=A.withMetadata(ItemDisplayMetadata.KEYED_CODEC,new ItemDisplayMetadata(Message.raw("Big\nLabel"),null));
        items.insert(small,false);
        items.insert(B.withQuantity(2),false);
        items.insert(large.withQuantity(8),false);
        items.insert(A.withQuantity(4),false);
        var body=preview();
        check(body.contains("8 × Big Label\n4 × "+A.getItem().getTranslationKey()+"\n2 × "+B.getItem().getTranslationKey())
            && body.endsWith("+1 type") && !body.contains("Tiny") && body.contains("34/1024 B") && body.contains("34 B / 1 KiB"),
            "three most numerous variants retain custom names and translation keys "+body.replace('\n',' '));
        if (!configure("Item_Cell_1K",new ItemStack[0],"Void")) return;
        var empty=at(1).bays().getItemStack(SLOT);
        check(items.insert(A.withQuantity(MANY),true)==MANY && count(A)==0
            && items.insert(A.withQuantity(MANY),false)==MANY && count(A)==8128
            && items.insert(A.withQuantity(MANY),false)==MANY && count(A)==8128
            && items.insert(B.withQuantity(2),true)==0 && items.insert(B,false)==0,
            "unfiltered Void keeps the first 8128 and refuses unknown overflow");
        var full=at(1).bays().getItemStack(SLOT);
        mount(empty);
        check(items.insert(full,false)==0 && items.insert(empty,false)==1
            && empty.equals(items.extract(1,empty::isStackableWith,false)),"Void never eats loaded cells, empty upgraded cells return intact");
        if (!configure("Item_Cell_1K",new ItemStack[]{A,B},"Void")) return;
        check(items.insert(A.withQuantity(MANY),false)==MANY && items.insert(A.withQuantity(MANY),false)==MANY
            && items.insert(B.withQuantity(MANY),false)==MANY && count(A)==8128 && count(B)==0
            && items.insert(key(3),false)==0,"filtered Void accepts both allowed keys and protects other variants");
        if (!configure("Item_Cell_1K",new ItemStack[]{A},"Inverter","Equal_Distribution")) return;
        check(items.insert(A,false)==0 && items.insert(B.withQuantity(68),false)==67
            && items.insert(key(3).withQuantity(68),false)==67,"inverted distribution reserves all type slots");
        if (!configure("Item_Cell_1K",new ItemStack[]{A},"Fuzzy","Equal_Distribution")) return;
        check(items.insert(B,false)==0 && items.insert(key(1).withQuantity(99),false)==67
            && items.insert(key(2).withQuantity(99),false)==67,"different wear or metadata variants each get one share");
        if (!configure("Item_Cell_1K",new ItemStack[]{A,B,key(4)},"Equal_Distribution")) return;
        check(items.insert(A.withQuantity(MANY),false)==2667 && items.insert(B.withQuantity(MANY),false)==2667
            && items.insert(key(4).withQuantity(MANY),false)==2666,"three exact filters divide every remaining byte");
        if (!configure("Item_Cell_1K",new ItemStack[0],"Equal_Distribution")) return;
        boolean ok=true;
        for (int i=0;i<63;i++) {
            var stack=key(i).withQuantity(MANY);
            int expected=i==62 ? 6 : 67;
            ok&=items.insert(stack,true)==expected && items.insert(stack,false)==expected && items.insert(stack,true)==0;
        }
        check(ok && items.insert(key(63),false)==0,"4160 items across 63 types with a six-item final share");
        var data=snapshot();
        check(data.state().equals("Full") && data.usedBytes()==1024 && data.capacityBytes()==1024
            && data.items().size()==data.typeLimit() && data.fluids().isEmpty(),"full indicator after uneven division");
    }

    private void restore() {
        var items=port();
        var saved=snapshot();
        boolean ok=saved.state().equals("Full");
        for (int i=0;i<63;i++) ok&=count(key(i))==(i==62 ? 6 : 67);
        check(ok,"4160 items and every individual share restored");
        check(preview().endsWith("+60 types") && preview().contains("1 KiB / 1 KiB"),"tooltip survived restart");
        mount(part("Item_Cell_1K"));
        check(saved.state().equals("Full") && saved.types()==63 && saved.count(key(62))==6
            && snapshot().state().equals("Empty"),"old snapshot stays intact after ejection");
        boolean accepted=true;
        for (int i=0;i<63;i++) accepted&=items.insert(key(i),false)==1;
        check(accepted && items.insert(key(63),false)==0,"type 64 refused with bytes free");
        for (int i=0;i<63;i++) accepted&=items.insert(key(i),false)==1 && count(key(i))==2;
        check(accepted && items.insert(key(63),false)==0,"all 63 existing types still accept inserts");
        mount(part("Item_Cell_1K"));
        var tool=part("Phase_Pickaxe");
        check(items.insert(tool.withQuantity(MANY),false)==8128 && count(tool)==8128,"single non-stackable tool type fills 8128 places");
    }
}
