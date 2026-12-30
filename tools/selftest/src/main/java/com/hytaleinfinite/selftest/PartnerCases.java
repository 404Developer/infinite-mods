package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemStackItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.duct.IndustrialDucts;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.glyph.OpenFieldCase;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.CisternPage;
import com.hytaleinfinite.stowage.ColumnCase;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.SharedPage;
import com.hytaleinfinite.stowage.StockView;
import com.hytaleinfinite.stowage.StoreKind;
import com.hytaleinfinite.stowage.StorePage;
import java.util.ArrayList;
import java.util.List;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.selftest.PartnerTests.*;

/** Native case slots, Rover mounts and ordinary machine ports all have to agree on what is portable. */
final class PartnerCases {
    private static final int Y=176;
    private static final long BOX=site(2,Y,2), TRUNK=site(5,Y,2), COLUMN=site(8,Y,2), LIQUID=site(11,Y,2),
        CHEST=site(14,Y,2), TOTE=site(17,Y,2), TOOLBOX=site(20,Y,2), ROVER=site(23,Y,2),
        DROP=site(2,Y,9), ARCHIVE=site(6,Y,9), WEAR=site(9,Y,9),
        LEFT=site(13,Y,16), RIGHT=site(17,Y,16), TERMINAL=site(15,Y,16),
        PIPE=offset(LEFT,NORTH), FAN=offset(LEFT,SOUTH), OUT=site(15,Y,14);
    private static final String FIELD="Glyph_Field_Case", TRAVEL="Stowage_Iron_Travel_Trunk",
        VAT="Stowage_Field_Cistern", TOOLS="Kinetic_Toolbox_Red", NEST="Stowage_Nesting";
    private final PartnerTests t;
    private final PretendPlayer user;
    private ItemStack box,trunk,column,liquid,carrier,nested;
    private StockView.Member ranked;

    PartnerCases(PartnerTests t) { this.t=t; user=t.user; }
    private void test(boolean ok,String msg) { t.test(ok,"Cases / "+msg); }
    private static ItemStack cargo(int n) { return new ItemStack(COPPER,n).withMetadata("Mill",Codec.STRING,"Finch"); }
    private void build() {
        t.put(BOX,Cabinet.DRAWER);
        t.put(TRUNK,TRAVEL);
        t.put(COLUMN,VAT);
        t.put(LIQUID,VAT);
        t.put(CHEST,Cabinet.CHEST);
        t.put(TOTE,CarryCase.ITEM);
        t.put(TOOLBOX,TOOLS);
        t.put(ROVER,"Glyph_Rover");
        t.put(DROP,CarryCase.ITEM);
        t.put(ARCHIVE,"Furniture_Crude_Chest_Small");
        t.put(WEAR,Pack.IRON);
        t.put(LEFT,StoreKind.ECHO);
        t.put(RIGHT,StoreKind.ECHO);
        test(t.port(BOX).insert(cargo(2),false)==2 && t.port(TRUNK).insert(cargo(3),false)==3
            && t.port(DROP).insert(cargo(4),false)==4,"Stock portable hosts");
        test(t.tank(COLUMN,UP).insert("Water",409,false)==409 && t.tank(LIQUID,UP).insert("Lava",511,false)==511,
            "Fill two transportable cisterns");
        t.hand(new ItemStack(Packed.TAPE));
        open(BOX);
    }
    private void open(long p) {
        t.stand(p);
        var ref=BlockModule.getBlockEntity(t.world,x(p),Y,z(p));
        if (p==COLUMN) user.open(CisternPage.open(user.ref(),ref));
        else user.open(StorePage.open(user.ref(),ref));
    }
    private ItemStack take(String id) {
        for (var pocket:List.of(t.bar,t.pockets)) for (short i=0;i<pocket.getCapacity();i++) {
            var item=pocket.getItemStack(i);
            if (ItemStack.isEmpty(item) || !item.getItemId().equals(id)) continue;
            test(pocket.removeItemStackFromSlot(i).succeeded(),"Recover "+id);
            return item;
        }
        throw new AssertionError("Missing "+id+" / "+user.text("Notice"));
    }
    private ItemStack drop(long p) {
        var drops=new ArrayList<ItemStack>();
        test(ScatterOnBreak.collect(t.world,p,()->Blocks.place(t.world,x(p),Y,z(p),"air",UP),drops::add)
            && drops.size()==1,"One sealed drop at "+p+" / "+drops);
        return drops.getFirst();
    }
    private void archive(ItemStack item) {
        test(t.port(ARCHIVE).insert(item,false)==1,"Retain in native storage / "+item.getItemId());
    }
    private void portable() {
        column=take(ColumnCase.ID);
        var previous=t.port(DROP);
        carrier=drop(DROP);
        var valve=t.tank(LIQUID,UP);
        liquid=drop(LIQUID);
        test(!previous.canExtract() && !valve.canInsert() && t.port(DROP)==null && t.tank(LIQUID,UP)==null
            && t.port(TRUNK)==null && t.port(BOX)==null && t.tank(COLUMN,UP)==null, "Carried shells retire every world port");
        test(Packed.read(box).count(0)==2 && Packed.read(trunk).contents().equals(List.of(cargo(3)))
            && ColumnCase.read(column).volume(0)==409,"Tape and Travel Trunk conserve the original contents");

        var parent=new SimpleItemContainer((short)1);
        parent.setItemStackForSlot((short)0,new ItemStack(FIELD),false);
        var field=OpenFieldCase.tray(parent,(short)0);
        test(field!=null && field.addItemStackToSlot((short)0,cargo(5),false,true).succeeded(),"Fill the hand window");
        var bag=new ItemStack(Pack.IRON);
        var inner=Pack.read(bag);
        inner.items().setItemStackForSlot((short)0,cargo(6),false);
        var saved=inner.write(bag);
        var sealed=List.of(box,trunk,column,liquid,carrier,saved,parent.getItemStack((short)0),new ItemStack(TOOLS),
            new ItemStack("Glyph_Rover"),new ItemStack("Kinetic_Packed_Cart"));
        for (var item:sealed) {
            String id=item.getItemId();
            test(item.getItem()!=null && id.equals(item.getItem().getId()) && Containers.holdsItems(item),"Portable marker / "+id);
            test(!field.canAddItemStackToSlot((short)1,item,false,true),"Native Field Case denies "+id);
            for (long p:List.of(CHEST,TOTE,TOOLBOX,WEAR)) {
                var end=t.port(p);
                test(end!=null && end.insert(item,true)==0 && end.insert(item,false)==0,
                    "Refuse "+id+" through "+x(p)+","+z(p));
            }
            var outer=Pack.read(bag);
            outer.items().setItemStackForSlot((short)0,item,false);
            test(outer.write(bag)==null,"An ordinary pack cannot contain "+id);
        }
        for (long p:List.of(CHEST,TOTE,TOOLBOX,WEAR))
            test(t.port(p).insert(cargo(1),false)==1 && cargo(1).equals(t.port(p).extract(1,s->true,true)),
                "Still accepts ordinary cargo at "+p);

        var nestedBag=Pack.read(bag);
        test(nestedBag.fit(new ItemStack(NEST)),"Install one nesting fitting");
        var own=nestedBag.write(bag);
        nestedBag.items().setItemStackForSlot((short)0,own,false);
        test(nestedBag.write(bag)==null,"Reject self reference");
        nestedBag.items().setItemStackForSlot((short)0,saved,false);
        nested=nestedBag.write(bag);
        test(nested!=null && Pack.read(Pack.read(nested).items().getItemStack((short)0)).total(cargo(1))==6,
            "One authorised child retains its own stack");
        nestedBag.items().setItemStackForSlot((short)1,saved,false);
        test(nestedBag.write(bag)==null,"Reject duplicate child identity");
        var deep=Pack.read(bag);
        test(deep.fit(new ItemStack(NEST)),"Prepare a deeper payload");
        deep.items().setItemStackForSlot((short)0,nested,false);
        test(deep.write(bag)==null,"No grandchild");
        deep.items().setItemStackForSlot((short)0,carrier,false);
        test(deep.write(bag)==null,"Nesting cannot authorise a foreign carrier");

        // Recreate an older Field Case with an embedded pack. It must remain recoverable by hand only.
        var legacy=new SimpleItemContainer((short)1);
        legacy.setItemStackForSlot((short)0,new ItemStack(FIELD),false);
        var old=legacy.getItemStack((short)0);
        var slots=ItemStackItemContainer.ensureConfiguredContainer(legacy,(short)0,old.getItem().getItemStackContainerConfig());
        slots.setItemStackForSlot((short)0,saved,false);
        var rover=t.node(ROVER);
        var tray=rover.inventory();
        short index=0;
        for (var item:List.of(legacy.getItemStack((short)0),parent.getItemStack((short)0),new ItemStack(FIELD),nested,box,
                trunk,column,liquid,carrier,cargo(7))) tray.setItemStackForSlot(index++,item,false);
        rover.save(t.world,"startup.lua","""
            assert(not turtle.equipLeft(), "legacy recursion")
            assert(turtle.select(2) and turtle.equipLeft(), "mount")
            local bag=assert(peripheral.wrap("left"))
            assert(bag.list()[1].count==5 and bag.pushItems("left",1,5,1)==0, "same slot")
            for i=3,9 do
                assert(turtle.select(i) and bag.pullItems()==0 and turtle.getItemCount()==1,"nested "..i)
            end
            assert(turtle.select(10) and bag.pullItems()==7 and bag.list()[1].count==12, "plain cargo")
            assert(bag.pushItems(1,7)==7 and turtle.getItemCount()==7)
            assert(turtle.select(2) and turtle.equipLeft() and not peripheral.isPresent("left"))
            print("safe mount")
            """);
        rover.boot(t.world,t.actor);
    }

    private void recover() {
        var rover=t.node(ROVER);
        var tray=rover.inventory();
        test(rover.screen().contains("safe mount"),"Mounted Field Case / "+rover.status()+" / "+rover.screen());
        rover.powerOff(t.world);
        var old=OpenFieldCase.tray(tray,(short)0);
        test(Pack.read(old.getItemStack((short)0)).total(cargo(1))==6 && old.removeItemStackFromSlot((short)0).succeeded(),
            "Recover existing legacy contents without remounting");
        test(cargo(5).equals(OpenFieldCase.tray(tray,(short)1).getItemStack((short)0)) && cargo(7).equals(tray.getItemStack((short)9)),
            "Rover and unequipped case each recover their ordinary stack");
        for (short i=3;i<=8;i++) test(tray.removeItemStackFromSlot(i).succeeded(),"Take back offered cargo "+i);
        for (var item:List.of(nested,box,trunk,column)) archive(item);
        t.stand(DROP);
        t.hand(carrier);
        t.placeHeld(DROP);
    }

    private void shared(long p) {
        t.stand(p);
        user.open(SharedPage.open(t.world,user.ref(),new Vector3i(x(p),Y,z(p))));
    }
    private static long row(int i,int j) { return site(i,Y,j); }
    private StockView.Member stock(long p) {
        return StockView.read(t.world,p,null,null).members().getFirst();
    }

    private void loop() {
        test(user.text("Notice").contains("Joined"),"Join the Echo pair / "+user.text("Notice"));
        user.dismiss();
        test(t.port(LEFT).insert(cargo(7),false)==7 && t.port(RIGHT).insert(nested,false)==0,
            "Only ordinary cargo enters Echo");
        t.stand(ARCHIVE);
        ranked=stock(LEFT);
        test(ranked.equals(stock(RIGHT)) && ranked.stock().getFirst().quantity()==7,"Equal shared identities");
        for (long p:List.of(offset(LEFT,EAST),offset(RIGHT,WEST))) {
            t.put(p,"Circuitry_Item_Filter",p==offset(LEFT,EAST) ? WEST : EAST);
            test(ItemFilter.at(t.world,x(p),Y,z(p)).remember(cargo(1)),"Select shared sample");
            var end=ItemLookup.find(t.world,x(p),Y,z(p),null);
            test(end!=null && end.storageKey(p).equals(t.port(LEFT).storageKey(LEFT))
                && end.previewInsertFrom(t.port(RIGHT),cargo(1))==0,"Filter keeps the backing identity");
        }
        t.put(TERMINAL,"Glyph_Terminal");
        var computer=t.node(TERMINAL);
        computer.save(t.world,"startup.lua","""
            local a,b=assert(peripheral.wrap("left")),assert(peripheral.wrap("right"))
            assert(a.getItemDetail(1).count==7 and b.getItemDetail(1).count==7, "both views")
            assert(a.pushItems("left",1,1)==0, "same port")
            assert(a.pushItems("right",1,1)==0 and b.pullItems("left",1,7)==0, "same balance")
            print("loop refused")
            """);
        computer.boot(t.world,t.actor);
        for (int i=13;i<=17;i++) {
            if (i<17) t.put(row(i,15),"Circuitry_Item_Pipe");
            t.put(row(i,18),IndustrialDucts.FRAME);
        }
        long lip=offset(RIGHT,NORTH);
        t.support(lip);
        test(Blocks.place(t.world,x(lip),Y,z(lip),"Kinetic_Funnel",GatePlacement.towards(SOUTH)),
            "Attach the return funnel to the second Echo");
        BeltGate.at(t.world,x(lip),Y,z(lip)).flow(BeltGate.Flow.COLLECT);
        var funnel=ItemLookup.find(t.world,x(lip),Y,z(lip),WEST);
        test(funnel!=null && funnel.storageKey(lip).equals(t.port(LEFT).storageKey(LEFT))
            && funnel.previewInsertFrom(t.port(LEFT),cargo(1))==0,"Funnel preserves Echo identity");
        t.put(FAN,IndustrialDucts.FAN,SOUTH);
        t.put(offset(RIGHT,SOUTH),IndustrialDucts.COVER,NORTH);
    }
    private void drive() {
        var mode=PipeInteraction.adjust(t.world,x(PIPE),Y,z(PIPE),new BlockHit(SOUTH,0,0,.45));
        test("circuitry.routing.pull".equals(mode),"Pull from the western Echo / "+mode);
        test("ALWAYS".equals(IndustrialDucts.adjust(t.world,FAN,UP,false,false)),"Run the independent U-shaped duct");
    }
    private void untouched() {
        var terminal=t.node(TERMINAL);
        test(terminal.screen().contains("loop refused"),"Filtered aliases / "+terminal.screen()+" / "+terminal.status());
        terminal.powerOff(t.world);
        test(ranked.equals(stock(LEFT)) && ranked.equals(stock(RIGHT))
            && !IndustrialDucts.at(t.world,FAN).working(),"No Echo withdrawals or write-back through either loop / "
            +ranked+" / "+stock(LEFT));
        t.put(OUT,Cabinet.CHEST);
    }
    private void outward() {
        test(cargo(7).equals(t.port(OUT).extract(8,s->true,false)) && stock(LEFT).stock().isEmpty(),
            "A separate pipe receiver gets all seven through the same pull");
        t.place(PIPE,"air",UP);
        test(t.port(RIGHT).insert(cargo(7),false)==7,"Restore seven through the other seat");
        t.put(row(15,19),IndustrialDucts.COVER,SOUTH);
        t.put(row(15,20),Cabinet.CHEST);
    }
    private void finish() {
        test(cargo(7).equals(t.port(row(15,20)).extract(8,s->true,false)) && stock(RIGHT).stock().isEmpty(),
            "The fan reaches a physically separate store around the bend");
        t.place(row(15,19),"air",UP);
        test(t.port(LEFT).insert(cargo(7),false)==7,"Restore the shared balance for restart");
        t.clear();
    }

    void play(int step) {
        switch (step) {
            case 435 -> build();
            case 437,452 -> user.click("Controls");
            case 441,456 -> user.click("PackStore");
            case 445 -> { box=take(Cabinet.DRAWER); user.dismiss(); }
            case 450 -> open(TRUNK);
            case 460 -> { trunk=take(TRAVEL); user.dismiss(); }
            case 465 -> { t.hand(new ItemStack(Packed.TAPE)); open(COLUMN); }
            case 470,475 -> user.click("PackColumn");
            case 480 -> portable();
            case 490 -> { t.hand(new ItemStack(NetworkTool.LINK)); shared(LEFT); }
            case 495 -> user.click("Create");
            case 500 -> user.click("Copy");
            case 505 -> { test(user.text("Notice").contains("Code saved"),"Write Echo code"); user.dismiss(); }
            case 510 -> shared(RIGHT);
            case 515 -> user.click("Join");
            case 520 -> loop();
            case 530 -> drive();
            case 610 -> recover();
            case 617 -> { t.stand(LIQUID); t.hand(liquid); t.placeHeld(LIQUID); }
            case 630 -> untouched();
            case 685 -> outward();
            case 785 -> finish();
        }
    }
    void verify() {
        test(cargo(4).equals(t.port(DROP).extract(6,s->true,true)) && t.tank(LIQUID,UP).amount()==511,
            "Re-placed Carry Case and liquid return intact");
        var field=OpenFieldCase.tray(t.node(ROVER).inventory(),(short)1);
        test(field!=null && cargo(5).equals(field.getItemStack((short)0)),"Rover retains the native Field Case");
        test(stock(LEFT).equals(stock(RIGHT)) && stock(LEFT).stock().getFirst().quantity()==7,
            "Both reloaded Echo seats show the same seven");
        for (String id:List.of(Pack.IRON,Cabinet.DRAWER,TRAVEL,ColumnCase.ID)) {
            var item=t.port(ARCHIVE).extract(1,s->s.getItemId().equals(id),true);
            test(!ItemStack.isEmpty(item) && !CarryCase.at(t.world,x(TOTE),Y,z(TOTE)).takes(item)
                && t.port(CHEST).insert(item,true)==0,"Still refuse the portable "+id);
        }
    }
}
