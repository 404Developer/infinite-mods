package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.lattice.ItemWindow;
import java.util.ArrayList;
import java.util.List;

record LatticeWindowTests(SelfTest test) {
    private static final ItemStack A=new ItemStack("Ingredient_Bar_Iron");
    private static final ItemStack B=A.withMetadata("Order",Codec.INTEGER,6);
    private static final ItemStack C=new ItemStack("Ingredient_Bar_Copper");
    private static final ItemStack PICK=new ItemStack("Lattice_Prism_Pickaxe");
    private static final int MAX=A.getItem().getMaxStack();

    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice inventory • "+what); }
    private boolean bounds(Runnable operation) {
        try { operation.run(); return false; } catch (IndexOutOfBoundsException expected) { return true; }
    }

    void run() {
        var root=new ItemWindow(8);
        var empty=root.range(8,0);
        check(empty.size()==0 && empty.signal()==0 && empty.isEmpty() && !empty.iterator().hasNext()
            && empty.insert(A,false)==0 && empty.take(1,null,null,false)==null,"zero slots");
        check(bounds(()->root.range(-1,1)) && bounds(()->root.range(2,-1)) && bounds(()->root.range(7,2))
            && bounds(()->root.range(1,Integer.MAX_VALUE)) && bounds(()->root.slot(8)),"range validation");
        var part=root.range(1,6).range(1,4).range(1,2);
        var slot=part.slot(1);
        check(part.size()==2 && slot.size()==1 && slot.get(0)==null
            && bounds(()->slot.get(-1)) && bounds(()->slot.set(1,A))
            && bounds(()->slot.insert(1,A,true)) && bounds(()->slot.extract(1,A,1,false)),"nested slot bounds");
        check(slot.set(0,A) && A.equals(root.get(4)) && A.equals(part.get(1)) && slot.signal()==1
            && !slot.isEmpty() && part.destination(A)==1 && slot.set(0,null) && root.isEmpty(),
            "direct set, lookup and clear across windows");
        check(part.set(0,PICK) && part.set(1,A.withQuantity(MAX)) && part.signal()==15
            && part.set(1,A.withQuantity(MAX/2)) && part.signal()==11 && part.slot(0).signal()==15,
            "fullness uses each item's capacity");
        var readonly=part.readOnly();
        check(!readonly.canInsert() && !readonly.canExtract() && !readonly.set(1,null) && readonly.insert(A,false)==0
            && readonly.extract(3,k->true,false)==null && part.get(1).getQuantity()==MAX/2,"read-only view");
        int arrangements=0;
        for (int a=0;a<=2;a++) for (int b=0;b<=2;b++) for (int c=0;c<=2;c++) {
            var tray=new ItemWindow(a+b+c+2);
            tray.set(a,A);
            tray.set(a+b+1,B);
            var it=tray.iterator();
            if (it.hasNext() && it.hasNext() && it.next().equals(A) && it.next().equals(B) && !it.hasNext()) arrangements++;
        }
        check(arrangements==27,"iteration ignores holes in all 27 arrangements");
        var input=new ItemWindow(3,i->i!=1);
        check(input.insert(ItemStack.EMPTY,false)==0 && input.isEmpty()
            && input.insert(A.withQuantity(2*MAX+1),true)==2*MAX && input.isEmpty()
            && input.insert(A.withQuantity(2*MAX+1),false)==2*MAX && input.get(1)==null
            && input.insert(A,false)==0,"spill, exact ceiling, and a locked middle slot");
        check(input.extract(0,A,MAX-1,false).getQuantity()==MAX-1 && input.extract(2,A,MAX,false).getQuantity()==MAX
            && input.insert(A.withQuantity(MAX),false)==MAX && input.get(0).getQuantity()==MAX
            && input.get(2).getQuantity()==1,"top up before opening another slot");
        var simulated=new ItemWindow(2);
        check(simulated.canInsertAll(List.of(A.withQuantity(MAX-1),B,A))
            && !simulated.canInsertAll(List.of(A.withQuantity(MAX-1),B,C)) && simulated.isEmpty(),
            "ordered preview reserves the final two slots once");
        var output=new ItemWindow(6);
        for (int i=0;i<4;i++) output.set(i,(i%2==0 ? B : A).withQuantity(10));
        output.set(4,PICK);
        output.set(5,PICK);
        var calls=new ArrayList<ItemStack>();
        var selected=output.take(15,null,key->{ calls.add(key); return A.isStackableWith(key); },true);
        check(A.withQuantity(15).equals(selected) && calls.equals(List.of(B.withQuantity(10),A.withQuantity(10),A.withQuantity(5)))
            && output.get(1).getQuantity()==10,"filtered preview offered only compatible portions after first acceptance");
        check(A.withQuantity(15).equals(output.take(15,A,null,false)) && output.get(1)==null
            && output.get(3).getQuantity()==5 && output.get(0).getQuantity()==10,"exact variant removal across slots");
        check(A.withQuantity(5).equals(output.take(100,A,null,false)) && output.take(1,A,null,false)==null,
            "extract available remainder and stop");
        calls.clear();
        var tools=output.take(2,PICK,portion->{ calls.add(portion); return true; },false);
        check(calls.equals(List.of(PICK,PICK)) && PICK.withQuantity(2).equals(tools),
            "two unstackable tools proposed one at a time");
        calls.clear();
        output.readOnly().take(50,null,key->{ calls.add(key); return true; },false);
        check(calls.isEmpty(),"locked items never offered to the destination");
        var changed=output.slot(0).take(2,null,k->{ output.set(0,C); return true; },false);
        check(changed==null && C.equals(output.get(0)),"filter replacement wins without an unintended withdrawal");
        check(output.extract(0,A,1,false)==null && output.extract(1,B,1,false)==null
            && B.withQuantity(2).equals(output.extract(2,B,2,false)) && output.get(2).getQuantity()==8,
            "exact indexed removal refuses mismatched and empty slots");
        transactions();
        layouts();
        allocation();
        withdrawal();
    }

    private static final ItemStack SINGLE=new ItemStack("Weapon_Bomb_Potion_Poison");
    private static final ItemStack NAMED=SINGLE.withMetadata("Label",Codec.STRING,"Reserved");
    private static final ItemStack BULK=new ItemStack("Lattice_Wireless_Booster");
    private static final ItemStack WORN=PICK.withDurability(499);

    private void layouts() {
        var one=new ItemWindow(1);
        var root=new ItemWindow(10);
        var view=root.range(1,8);
        root.set(0,PICK);
        root.set(9,WORN);
        root.set(1,A);
        root.set(8,C);
        check(bounds(()->one.range(0,2)) && bounds(()->one.range(-1,2)) && bounds(()->one.range(1,1))
            && bounds(()->one.range(1,-1)) && bounds(()->one.slot(-1)) && bounds(()->one.slot(2))
            && one.range(0,0).size()==0 && view.size()==8,"one-slot and eight-slot ranges");
        var entries=new ArrayList<ItemStack>();
        view.forEach(entries::add);
        check(entries.equals(List.of(A,C)) && view.get(0)==A && view.get(7)==C,
            "only the two enclosed endpoints are visible");
        for (int index:new int[]{-1,8})
            check(bounds(()->view.get(index)) && bounds(()->view.set(index,A))
                && bounds(()->view.insert(index,A,false)) && bounds(()->view.extract(index,A,1,false)),
                "reject every operation past boundary "+index);
        check(view.set(0,C) && view.set(7,A) && root.get(1)==C && root.get(8)==A
            && view.insert(0,C,false)==1 && C.withQuantity(2).equals(root.get(1))
            && view.set(0,A) && view.extract(0,A,1,false)==A && ItemStack.isEmpty(root.get(1))
            && root.get(0)==PICK && root.get(9)==WORN,"nested writes go only to absolute slots 1 and 8");
        var mid=new ItemWindow(3);
        var slot=mid.slot(1);
        check(view.range(7,1).get(0)==root.get(8) && view.slot(7).get(0)==root.slot(8).get(0)
            && slot.size()==1 && slot.set(0,A) && slot.range(0,1).get(0)==mid.get(1)
            && slot.slot(0).get(0)==mid.get(1),"slot of a range and range of a slot share storage");
        check(BULK.getItem().getMaxStack()==64 && SINGLE.getItem().getMaxStack()==16
            && one.signal()==0 && one.set(0,BULK) && one.signal()==1
            && one.set(0,BULK.withQuantity(64)) && one.signal()==15
            && one.set(0,SINGLE.withQuantity(16)) && one.signal()==15
            && mid.set(0,SINGLE.withQuantity(8)) && mid.set(1,BULK.withQuantity(64))
            && mid.range(0,2).signal()==11,"native 16 and 64 stack signals are 0, 1, 15, 15 and 11");
        check(!new ItemWindow(64).iterator().hasNext() && new ItemWindow(0).take(1,null,null,false)==null,
            "empty 64-slot iterator and zero-slot withdrawal");
        var locked=new ItemWindow(1,i->true,i->0,i->{});
        check(!locked.canInsert() && locked.canExtract() && !locked.set(0,A) && locked.setDirect(0,A)
            && locked.destination(A)==-1 && !locked.readOnly().setDirect(0,C)
            && locked.extract(0,A,1,false)==A,"withdrawal-only storage can load a saved slot");
    }

    private ItemWindow loaded(int size) {
        var bin=new ItemWindow(size,i->true,i->i==1 ? 10 : 16,i->{});
        bin.set(1,SINGLE.withQuantity(10));
        bin.set(2,NAMED);
        bin.set(3,SINGLE.withQuantity(15));
        bin.set(4,SINGLE.withQuantity(16));
        bin.set(6,SINGLE.withQuantity(14));
        return bin;
    }

    private boolean counts(ItemWindow bin,int... expected) {
        for (int i=0;i<bin.size();i++) {
            int count=i<expected.length ? expected[i] : 0;
            var stack=bin.get(i);
            if (count==0 ? !ItemStack.isEmpty(stack) : !(i==2 ? NAMED : SINGLE).withQuantity(count).equals(stack)) return false;
        }
        return true;
    }

    private void allocation() {
        for (int size:new int[]{36,54,55}) {
            var bin=loaded(size);
            var batch=SINGLE.withQuantity(16);
            boolean small=size<=54;
            check(bin.capacity(1,SINGLE)==10 && bin.capacity(2,SINGLE)==16 && bin.capacity(2,PICK)==1
                && bin.slot(1).capacity(0,SINGLE)==10 && !bin.set(1,batch)
                && bin.insert(ItemStack.EMPTY,false)==0 && bin.insert(1,SINGLE,false)==0
                && bin.destination(batch)==(small ? 3 : 0) && bin.insert(batch,true)==16
                && counts(bin,0,10,1,15,16,0,14) && bin.insert(batch,false)==16
                && (small ? counts(bin,13,10,1,16,16,0,16) : counts(bin,16,10,1,15,16,0,14)),
                "partial-stack policy and ten-item cap, size "+size);
            bin=loaded(size);
            var lot=SINGLE.withQuantity(64);
            check(bin.insert(lot,true)==64 && counts(bin,0,10,1,15,16,0,14) && bin.insert(lot,false)==64
                && counts(bin,16,10,1,16,16,16,16,16,13),"sixty-four spill into four gaps, size "+size);
            int space=16*(size-5)+3;
            for (int extra:new int[]{0,123}) {
                bin=loaded(size);
                var all=SINGLE.withQuantity(space+extra);
                int preview=bin.insert(all,true);
                boolean unchanged=counts(bin,0,10,1,15,16,0,14);
                boolean fits=bin.canInsertAll(List.of(all));
                int moved=bin.insert(all,false);
                check(preview==space && all.getQuantity()==space+extra && unchanged
                    && fits==(extra==0) && moved==space && bin.destination(SINGLE)==-1
                    && bin.insert(SINGLE,true)==0 && NAMED.equals(bin.get(2)),
                    "filled all "+size+" slots with remainder "+extra+" (input "+all.getQuantity()+", space "+space
                    +", preview "+preview+", intact "+unchanged+", fits "+fits+", moved "+moved
                    +", next "+bin.destination(SINGLE)+", free "+bin.insert(SINGLE,true)+", tagged "+NAMED.equals(bin.get(2))+")");
            }
        }
    }

    private ItemWindow stocked() {
        var bin=new ItemWindow(64);
        bin.set(1,A.withQuantity(10));
        bin.set(3,B.withQuantity(10));
        bin.setDirect(5,PICK.withQuantity(10));
        bin.set(7,WORN);
        bin.set(10,A.withQuantity(5));
        bin.set(11,B.withQuantity(5));
        bin.setDirect(12,PICK.withQuantity(5));
        bin.set(13,WORN);
        return bin;
    }

    private void withdrawal() {
        var bin=stocked();
        check(A.withQuantity(14).equals(bin.take(14,null,null,false)) && A.equals(bin.get(10))
            && B.withQuantity(10).equals(bin.get(3)) && PICK.withQuantity(10).equals(bin.get(5))
            && PICK.withQuantity(5).equals(bin.get(12)) && WORN.equals(bin.get(13)),
            "take fourteen leaves one plain bar and the tagged stacks");
        bin=stocked();
        check(A.withQuantity(15).equals(bin.take(30,null,null,false)) && bin.take(1,A,null,true)==null,
            "request thirty accepts only fifteen matching bars");
        bin=stocked();
        var offers=new ArrayList<ItemStack>();
        check(B.withQuantity(15).equals(bin.take(15,null,s->{ offers.add(s); return B.isStackableWith(s); },true))
            && offers.equals(List.of(A.withQuantity(10),B.withQuantity(10),B.withQuantity(5))),
            "destination sees plain ten, tagged ten and tagged five");
        offers.clear();
        check(PICK.withQuantity(2).equals(bin.take(2,null,s->{
            if (!PICK.isStackableWith(s)) return false;
            offers.add(s);
            return true;
        },true)) && offers.equals(List.of(PICK,PICK)) && bin.get(5).getQuantity()==10 && bin.get(12).getQuantity()==5,
            "destination sees just one per stored tool stack");
        boolean complete=A.withQuantity(15).equals(bin.take(15,null,null,false))
            && B.withQuantity(15).equals(bin.take(15,null,null,false));
        for (int i=0;i<10;i++) complete&=PICK.withQuantity(i<5 ? 2 : 1).equals(bin.take(15,null,null,false));
        check(complete && WORN.withQuantity(2).equals(bin.take(15,null,null,false)) && bin.isEmpty(),
            "ten pulls drain fresh tools, then two matching worn tools");
        var mask=new boolean[]{false};
        var guarded=new ItemWindow(64,i->!mask[0] || i!=1,i->{});
        guarded.set(1,A.withQuantity(10));
        guarded.set(3,B.withQuantity(10));
        guarded.set(10,A.withQuantity(5));
        guarded.set(11,B.withQuantity(5));
        mask[0]=true;
        check(B.withQuantity(15).equals(guarded.take(15,null,null,false))
            && A.withQuantity(10).equals(guarded.get(1)) && A.withQuantity(5).equals(guarded.get(10)),
            "protected leading slot skipped without consuming its plain bars");
        var exact=new ItemWindow(3);
        exact.set(0,A.withQuantity(5));
        try (var tx=exact.beginTransaction()) {
            check(exact.extract(0,C,2,false)==null && exact.extract(1,A,1,false)==null
                && A.withQuantity(5).equals(exact.get(0)) && A.withQuantity(2).equals(exact.extract(0,A,2,false)),
                "indexed empty and wrong key leave five before matching withdrawal");
            tx.commit();
        }
        check(A.withQuantity(3).equals(exact.get(0)),"indexed transaction committed three remaining");
    }



    private void transactions() {
        var events=new ArrayList<Integer>();
        var root=new ItemWindow(5,i->i!=1,events::add);
        var view=root.range(2,3);
        var inspect=view.readOnly();
        try (var tx=view.beginTransaction()) {
            check(view.insert(A,false)==1 && A.equals(root.get(2)) && events.isEmpty(),"insert defers notification");
            tx.commit();
        }
        check(events.equals(List.of(2)),"insert published once");
        events.clear();
        check(root.set(0,A) && events.equals(List.of(0)),"direct set reports immediately");
        root.set(0,null);
        events.clear();
        check(root.insert(0,A,false)==1 && events.equals(List.of(0)),"direct insert reports immediately");
        view.set(0,A.withQuantity(5));
        events.clear();
        try (var tx=root.beginTransaction()) {
            check(A.withQuantity(2).equals(view.extract(2,s->true,false))
                && A.withQuantity(3).equals(inspect.get(0)) && events.isEmpty(),"withdrawal defers notification");
            tx.commit();
        }
        check(events.equals(List.of(2)),"withdrawal published once");
        view.set(0,A.withQuantity(5));
        events.clear();
        try (var tx=view.beginTransaction()) {
            check(view.extract(0,C,2,false)==null && view.extract(0,B,2,false)==null,"wrong item and variant declined");
            tx.commit();
        }
        check(events.isEmpty() && A.withQuantity(5).equals(view.get(0)),"wrong item left five and no event");
        try (var tx=view.beginTransaction()) {
            check(view.extract(1,A,1,false)==null,"reject removal from empty");
            tx.commit();
        }
        check(events.isEmpty() && ItemStack.isEmpty(view.get(1)),"empty removal leaves no event");
        check(A.withQuantity(2).equals(view.extract(0,A,2,false)) && events.equals(List.of(2)),
            "direct withdrawal reports immediately");
        view.set(0,null);
        events.clear();
        try (var tx=view.beginTransaction()) {
            check(view.insert(A.withQuantity(5),false)==5 && A.withQuantity(5).equals(view.get(0)),
                "pending five visible");
        }
        check(view.isEmpty() && events.isEmpty(),"one slot restored silently");
        try (var tx=view.beginTransaction()) {
            view.insert(A,false);
            view.insert(C.withQuantity(2),false);
            view.insert(B.withQuantity(3),false);
            check(A.equals(view.get(0)) && C.withQuantity(2).equals(view.get(1))
                && B.withQuantity(3).equals(view.get(2)),"three pending counts visible");
        }
        check(view.isEmpty() && events.isEmpty(),"three slots restored silently");
        try (var outer=root.beginTransaction()) {
            view.insert(A,false);
            try (var inner=view.slot(1).beginTransaction()) {
                view.slot(1).insert(C.withQuantity(2),false);
            }
            check(A.equals(view.get(0)) && view.slot(1).isEmpty() && events.isEmpty(),"cancel only child");
            outer.commit();
        }
        check(A.equals(view.get(0)) && view.slot(1).isEmpty() && events.equals(List.of(2)),"only parent published");
        view.set(0,null);
        events.clear();
        try (var outer=view.beginTransaction()) {
            view.insert(A,false);
            check(events.isEmpty(),"parent quiet before child");
            try (var inner=root.beginTransaction()) {
                view.insert(C,false);
                check(events.isEmpty(),"child quiet");
                inner.commit();
            }
            check(events.isEmpty(),"child waits for parent");
            outer.commit();
        }
        check(events.equals(List.of(2,3)),"both scopes published together");
        view.set(0,null);
        view.set(1,null);
        events.clear();
        try (var tx=root.beginTransaction()) {
            view.insert(A,false);
            view.insert(C,false);
            view.insert(B,false);
            check(events.isEmpty(),"three writes staged");
            tx.commit();
        }
        check(events.equals(List.of(2,3,4)),"three absolute callbacks");
        events.clear();
        try (var outer=root.beginTransaction()) {
            view.set(1,null);
            root.set(0,null);
            try (var inner=view.beginTransaction()) {
                view.set(1,B);
                root.set(0,PICK);
                view.extract(2,B,1,false);
                inner.commit();
            }
            check(view.insert(B,true)==1 && view.canInsertAll(List.of(PICK)) && !root.set(1,C)
                && !inspect.set(0,C) && events.isEmpty(),"protected and simulated writes inside parent");
        }
        check(A.equals(root.get(0)) && C.equals(view.get(1)) && B.equals(view.get(2)) && events.isEmpty(),
            "cancel parent restores original metadata through committed child");
        try (var tx=root.beginTransaction()) {
            root.set(1,A);
            root.set(0,null);
            try (var inner=view.beginTransaction()) {
                root.set(0,C);
                view.set(0,null);
                view.set(0,A);
                inner.commit();
            }
            root.set(0,B);
            tx.commit();
        }
        check(events.equals(List.of(0)) && B.equals(root.get(0)),"coalesce repeated writes and skip unchanged slots");
    }
}
