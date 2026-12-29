package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.StockView;
import java.util.UUID;
import java.util.function.BiConsumer;
import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** I08 with a real Lua Terminal. The second Link Port targets a member of the first port's controller. */
final class StowageGlyphTests {
    private static final long PC = pack(2073,217,2071), HUB = offset(PC,0,0,4),
        DRAWER = offset(HUB,WEST), CHEST = offset(HUB,EAST), ROVER = offset(CHEST,UP),
        TANK = offset(PC,EAST), BARREL = offset(PC,WEST), SCREEN = offset(DRAWER,NORTH);
    // A separate operator. The services trial deliberately revokes player 44's rights.
    private static final UUID USER = new UUID(0,144);
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private final ItemStack bar = new ItemStack("Ingredient_Bar_Copper");
    private MachinePermissions.Registration deny;
    private final boolean limited = System.getProperty("infinite.test","").startsWith("stowageGlyphRestricted");

    StowageGlyphTests(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
    }
    private void test(boolean ok, String text) { check.accept(ok,"I08 / " + text); }

    private void place(long pos,String id) {
        if (y(pos) == y(PC)) test(Blocks.place(world,x(pos),y(pos)-1,z(pos),"Rock_Stone",UP),"Support " + id);
        test(Blocks.place(world,x(pos),y(pos),z(pos),id,UP),"Place " + id);
    }
    private GlyphNode node(long pos) { return GlyphNode.at(world,x(pos),y(pos),z(pos)); }
    private ItemPort port(long pos) { return ItemLookup.find(world,x(pos),y(pos),z(pos),NORTH); }
    private void boot(long pos,String script) {
        var node = node(pos);
        node.save(world,"startup.lua",script);
        node.boot(world,USER);
    }
    private void expect(long pos,String message) {
        var node = node(pos);
        test(node.screen().contains(message),message + " / " + node.screen() + " / " + node.status());
    }

    private long copper(long pos) {
        return StockView.read(world,pos,NORTH,null).members().stream().flatMap(m -> m.stock().stream())
            .filter(balance -> bar.isStackableWith(balance.example())).mapToLong(StockView.Balance::quantity).sum();
    }
    void play(int step) {
        switch (step) {
            case 0 -> {
                place(PC,"Glyph_Terminal");
                place(offset(PC,SOUTH),"Glyph_Link_Port");
                place(offset(PC,0,0,2),"Glyph_Data_Cable");
                place(offset(HUB,NORTH),"Glyph_Link_Port");
                place(offset(CHEST,NORTH),"Glyph_Link_Port");
                place(SCREEN,"Glyph_Display");
                place(HUB,Cabinet.CONTROLLER);
                place(CHEST,Cabinet.CHEST);
                place(DRAWER,"Stowage_Drawer");
                place(BARREL,"Stowage_Field_Barrel");
                place(TANK,"Stowage_Field_Cistern");
                place(ROVER,"Glyph_Rover");
            }
            case 8 -> {
                test(port(DRAWER).insert(bar.withQuantity(7),false)==7 && port(CHEST).insert(bar.withQuantity(4),false)==4,
                    "Seed eleven bars across two stores");
                for (int wear : new int[]{23,24}) {
                    var tool = new ItemStack("Tool_Pickaxe_Iron").withDurability(wear);
                    test(port(CHEST).insert(tool,false)==1,"Seed pickaxe " + wear);
                }
                var tank = FluidLookup.findAll(world,x(TANK),y(TANK),z(TANK),WEST).getFirst();
                test(tank.insert("Water",1750,false)==1750,"Fill visible tank");
                test(copper(HUB)==11,"Count two physical stores");
            }
            case 13 -> boot(PC,limited ? RESTRICTED : READ);
            case 136 -> {
                if (limited) {
                    expect(PC,"private listing");
                    node(PC).powerOff(world);
                    verify();
                    return;
                }
                expect(PC,"alarm ready");
                test(copper(HUB)==9 && copper(BARREL)==2,"Net two bars moved");
                test(node(SCREEN).screen().contains("LOW 9"),"Physical Display alert / " + node(SCREEN).screen());
                deny = MachinePermissions.register(contact -> {
                    long p = pack(contact.x(),contact.y(),contact.z());
                    return contact.world()==world && (p==CHEST || p==DRAWER)
                        ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS;
                });
            }
            case 190 -> {
                if (limited) return;
                try {
                    expect(PC,"zero denied");
                    test(copper(HUB)==0 && copper(BARREL)==2,"Denied member read or write");
                } finally {
                    deny.close();
                }
                node(PC).powerOff(world);
                test(copper(HUB)==9,"Claim removal restores the original stock");
                boot(ROVER,ROUND_TRIP);
            }
            case 286 -> {
                if (limited) return;
                expect(ROVER,"round trip");
                node(ROVER).powerOff(world);
                verify();
            }
            case 294 -> {
                if (!limited) boot(ROVER,RESTART);
            }
            case 354 -> {
                if (limited) return;
                expect(ROVER,"carrying one");
                test(copper(HUB)==8 && bar.equals(node(ROVER).inventory().getItemStack((short)0)),
                    "One real bar is in flight before shutdown");
            }
        }
    }

    void beforeShutdown() {
        if (limited) return;
        expect(ROVER,"carrying one");
        test(copper(HUB)==8 && bar.equals(node(ROVER).inventory().getItemStack((short)0)),
            "The same bar is still in the live Rover at shutdown");
    }

    void resumed() {
        if (!limited) {
            expect(ROVER,"delivered once");
            node(ROVER).powerOff(world);
        }
        verify();
    }

    private void verify() {
        test(copper(HUB)==(limited ? 11 : 9) && copper(BARREL)==(limited ? 0 : 2),"All eleven bars accounted for");
        test(node(ROVER).inventory().isEmpty(),"No extra payload in Rover");
        test(Cabinet.at(world,CHEST).contents().stream().filter(i->i.getItemId().equals("Tool_Pickaxe_Iron"))
            .map(ItemStack::getDurability).distinct().count()==2,"Both pickaxes keep their durability");
        test(FluidLookup.findAll(world,x(TANK),y(TANK),z(TANK),WEST).getFirst().amount()==1750,"Read-only fluid methods");
    }

    private static final String RESTRICTED = """
        local controller=assert(peripheral.find("Stowage_Store_Controller"), "controller")
        assert(controller.size()==1 and controller.list==nil and controller.getItemDetail(1), "generic policy")
        assert(not peripheral.find("stowage") and controller.getStockPage==nil and controller.getStockCount==nil)
        print("private listing")
        """;

    private static final String READ = """
        local controller=assert(peripheral.find("Stowage_Store_Controller"), "controller")
        local tray=assert(peripheral.find("Stowage_Field_Chest"), "member")
        local barrel=assert(peripheral.find("Stowage_Field_Barrel"), "barrel")
        local link=assert(peripheral.wrap("front"), "link")
        local screen=assert(peripheral.find("monitor"), "screen")
        local tank=assert(peripheral.find("fluid_storage"), "tank")
        local name=peripheral.getName(controller)
        assert(name:match("^inventory_%d+$") and peripheral.getType(name)=="inventory", "primary name")
        assert(link.isPresentRemote(name) and peripheral.hasType(name,"stowage"), "no remote catalogue")
        local raw="Ingredient_Bar_Copper"
        local tool="Tool_Pickaxe_Iron"
        print("found wall")
        local rows=controller.getStockPage(1,2)
        local tail=controller.getStockPage(2,2)
        assert(rows.variants==3 and rows.page==1 and rows.hasMore and #rows.rows==2, "first page")
        assert(tail.page==2 and not tail.hasMore and #tail.rows==1, "last page")
        assert(#controller.getStockPage(3,2).rows==0 and #controller.getStockPage().rows==3, "bounds")
        assert(not pcall(controller.getStockPage,0) and not pcall(controller.getStockPage,1,33), "size")
        assert(not pcall(controller.getStockPage,1.5) and not pcall(controller.getStockCount,4), "arguments")
        local copper=rows.rows[1]
        local a,b=rows.rows[2],tail.rows[1]
        assert(copper.name==raw and copper.count==11 and copper.nbt=="", "merged copper")
        assert(a.name==tool and b.name==tool and a.nbt~=b.nbt and a.count==1 and b.count==1, "tools")
        assert(controller.getStockCount(tool)==2 and controller.getStockCount(tool,a.nbt)==1, "variant")
        assert(controller.getStockCount(tool,"")==0 and controller.getStockCount(raw,"")==11, "ordinary")
        assert(controller.size()==1 and controller.getItemDetail(1).name==raw, "single output")
        print("variants ok")
        assert(controller.pushItems(peripheral.getName(tray),1,1)==0 and tray.pullItems(name,1,1)==0, "self")
        local other=peripheral.getName(barrel)
        assert(controller.pushItems(other,1,4)==4 and controller.getStockCount(raw)==7, "send")
        assert(controller.pullItems(other,1,2)==2 and controller.getStockCount(raw)==9, "take")
        assert(barrel.getStockCount(raw)==2 and tank.tanks()[1].amount==1750, "amount")
        if controller.getStockCount(raw)<10 then
            screen.clear()
            screen.setCursorPos(1,1)
            screen.write("LOW 9")
        end
        print("alarm ready")
        -- Keep the live wrapper while both physical stores become inaccessible.
        for i=1,120 do
            local ok,stock=pcall(controller.getStockCount,raw)
            if not ok or not stock or stock==0 then
                local moved=controller.pushItems(other,1,1)
                local stored=barrel.getStockCount(raw)
                assert(ok and stock==0 and moved==0 and stored==2,
                    "denied "..tostring(stock).."/"..tostring(moved).."/"..tostring(stored))
                print("zero denied")
                return
            end
            sleep(.1)
        end
        error("claim not rechecked")
        """;
    private static final String RESTART = """
        if turtle.getItemCount(1)==0 then
            assert(turtle.suckDown(1))
            print("carrying one")
            os.pullEvent("test_wait_until_server_restarts")
        else
            assert(turtle.getItemCount(1)==1 and turtle.dropDown(1))
            print("delivered once")
        end
        """;

    private static final String ROUND_TRIP = """
        assert(turtle.suckDown(1) and turtle.getItemCount(1)==1,"collect")
        assert(turtle.dropDown(1) and turtle.getItemCount(1)==0,"deposit")
        print("round trip")
        """;
}
