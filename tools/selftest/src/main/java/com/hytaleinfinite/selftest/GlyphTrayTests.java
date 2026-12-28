package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.api.item.ItemPort;
import java.util.function.Predicate;
import static com.hytaleinfinite.api.world.Direction.*;

/** A Terminal sees both end trays of one machine on the same cable.
 * The trays must exchange the one fitted die without treating it as a self-transfer. */
record GlyphTrayTests(SelfTest test,World world,int x,int y,int z) {
    private GlyphNode pc(){return GlyphNode.at(world,x+7,y+2,z+4);}
    // Pack-independent adapter. Each face has a distinct storage key. Both
    // trays share the same die, so insert alone cannot predict a transfer.
    private static final class Press {
        final Tray upper = new Tray(), lower = new Tray();
        ItemStack die;
        Tray owner;

        final class Tray implements ItemPort {
            @Override public Object storageKey(long base) { return this; }
            @Override public int previewInsertFrom(ItemPort from, ItemStack offer) {
                return from == owner && owner != this && offer.equals(die) ? 1 : insert(offer, true);
            }
            @Override public int insert(ItemStack stack, boolean simulate) {
                if (owner != null || !stack.getItemId().equals("Glyph_Logic_Core")) return 0;
                if (!simulate) { die = stack.withQuantity(1); owner = this; }
                return 1;
            }
            @Override public ItemStack extract(int max, Predicate<ItemStack> filter, boolean simulate) {
                if (owner != this || max < 1 || !filter.test(die)) return null;
                var item = die;
                if (!simulate) { die = null; owner = null; }
                return item;
            }
        }
    }
    private void check(boolean ok,String msg){test.expect(ok,"Glyph / inscriber "+msg);}

    private static final String[] LABELS={"two named inventory faces","explicit self transfer ignored","push between ends",
        "source empty and die in receiving slot","second push empty","pull back","same physical die visible only once"};
    private static final String SCRIPT="""
        local function mark(i,v) if v then write("I"..i..". ") end end
        local ends={}
        for _,n in ipairs(peripheral.getNames()) do
            if peripheral.hasType(n,"inventory") then ends[#ends+1]=n end
        end
        mark(1,#ends==2 and ends[1]~=ends[2])
        print(table.concat(ends,","))
        if #ends==2 then
            local a,b=ends[1],ends[2]
            if not peripheral.call(a,"getItemDetail",1) then a,b=b,a end
            local from,to=peripheral.wrap(a),peripheral.wrap(b)
            local function die(t) return t and t.name=="Glyph_Logic_Core" and t.count==1 end
            mark(2,from.pushItems(a,1,1,1)==0 and die(from.list()[1]))
            local pushed=from.pushItems(b,1,1)
            mark(3,pushed==1)
            print("push",pushed)
            mark(4,next(from.list())==nil and die(to.list()[1]))
            mark(5,from.pushItems(b,1,1)==0)
            local pulled=from.pullItems(b,1,1,1)
            print("pull",pulled)
            mark(6,pulled==1)
            mark(7,die(from.list()[1]) and next(to.list())==nil)
        end
        print("finished")
        """;

    void run(Runnable done) {
        var press = new Press();
        test.place(x+4,y+2,z+4,"Rock_Stone",UP);
        ItemLookup.registerProvider((w, bx, by, bz, face) -> {
            if (w != world || bx != x+4 || by != y+2 || bz != z+4) return null;
            return face == UP ? press.upper : face == DOWN ? press.lower : null;
        });
        for(int i=1;i<=3;i++)test.place(x+5,y+i,z+4,"Glyph_Data_Cable",UP);
        for(int i:new int[]{1,3})test.place(x+4,y+i,z+4,"Glyph_Link_Port",UP);
        test.place(x+6,y+2,z+4,"Glyph_Link_Port",UP);
        test.place(x+7,y+2,z+4,"Glyph_Terminal",UP);
        test.when(()->pc()!=null,180,()->{
            var top=ItemLookup.find(world,x+4,y+2,z+4,UP);
            var bottom=ItemLookup.find(world,x+4,y+2,z+4,DOWN);
            if(top==null || bottom==null) {
                check(false,"both sided ports are present");
                done.run();
                return;
            }
            check(top.storageBase(1)==bottom.storageBase(1),"same block");
            check(!top.storageKey(1).equals(bottom.storageKey(1)),"different tray keys");
            var item=new ItemStack("Glyph_Logic_Core");
            check(top.insert(item,false)==1 && item.equals(top.extract(1,s->true,true)) &&
                ItemStack.isEmpty(bottom.extract(1,s->true,true)),"one die at top");
            pc().save(world,"startup.lua",SCRIPT);
            pc().boot(world,null);
            test.when(()->pc().screen().contains("finished") || pc().screen().contains("startup.lua:"),350,()->{
                var text=pc().screen().replaceAll("\\s+"," ");
                for(int i=0;i<LABELS.length;i++) {
                    boolean passed=text.contains("I"+(i+1)+".");
                    check(passed,LABELS[i]+(passed?"":" / "+text));
                }
                check(item.equals(top.extract(1,s->true,false)) && ItemStack.isEmpty(top.extract(1,s->true,true)) &&
                    ItemStack.isEmpty(bottom.extract(1,s->true,true)) && press.die==null && press.owner==null,"one die recovered");
                done.run();
            });
        });
    }
}
