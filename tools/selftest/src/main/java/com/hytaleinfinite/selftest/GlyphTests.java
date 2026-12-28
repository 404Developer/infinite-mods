package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.ExplosionConfig;
import com.hypixel.hytale.server.core.entity.ExplosionUtils;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import org.bson.BsonDocument;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.npc.NPCPlugin;
import org.joml.Vector3d;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import org.joml.Vector3i;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachineUse;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalOutputs;
import com.hytaleinfinite.signals.SignalPlacement;
import com.hytaleinfinite.api.world.*;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.glyph.Handheld;
import com.hytaleinfinite.glyph.Modems;
import com.hytaleinfinite.glyph.Peripherals;
import com.hytaleinfinite.glyph.Details;
import com.hytaleinfinite.glyph.RoverTools;
import com.hytaleinfinite.api.fluid.FluidLookup;
import java.util.Set;
import java.util.stream.Collectors;

/** Run real programs against the loaded machines, save, then boot the same world again. */
record GlyphTests(SelfTest test, World world, int x, int y, int z) {
    private void put(int dx,int dz,String id) { test.place(x+dx,y,z+dz,id,Direction.UP); }
    private GlyphNode node(int dx,int dz) { return GlyphNode.at(world,x+dx,y,z+dz); }
    private void check(boolean ok,String message) { test.expect(ok,"Glyph / "+message); }

    /** Exercise the placed block's registered Use interaction, including live states. */
    private void use(PretendPlayer player,int dx,int dz) {
        var actor=player.ref().getReference();
        var bar=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var target=new Vector3i(x+dx,y,z+dz);
        var control=new BareControlTests(test,world,player,bar,bar.getActiveSlot(),target);
        check(control.use() && player.hasPage(),"Use opens "+Blocks.type(world,target.x,y,target.z).getId());
    }
    private static String report(GlyphNode d) {
        return d==null?"missing":d.status()+" "+d.screen().replaceAll("\\s+"," ").strip();
    }
    private void boot(int dx,int dz,String lua) {
        GlyphNode d=node(dx,dz);
        d.save(world,"startup.lua",GlyphContracts.script(lua));
        d.boot(world,null);
    }

    private String printed(int slot) {
        var item=node(4,14).inventory().getItemStack((short)(slot-1));
        if (ItemStack.isEmpty(item)) return null;
        return item.getFromMetadataOrNull(new com.hypixel.hytale.codec.KeyedCodec<>("GlyphPage",com.hypixel.hytale.codec.Codec.STRING));
    }

    private static String[] pageInks(ItemStack item) {
        return item.getFromMetadataOrNull(new com.hypixel.hytale.codec.KeyedCodec<>("GlyphPageInks",com.hypixel.hytale.codec.Codec.STRING_ARRAY));
    }

    private void oldTray() {
        var saved=GlyphNode.CODEC.encode(node(4,14),new ExtraInfo()).asDocument();
        saved.remove("PressPage");
        saved.remove("PressColour");
        var old=new SimpleItemContainer((short)8);
        old.setItemStackForSlot((short)0,new ItemStack("Glyph_Ink",6));
        old.setItemStackForSlot((short)1,new ItemStack("Glyph_Paper",5));
        for (short i=2;i<8;i++) old.setItemStackForSlot(i,new ItemStack("Glyph_Print").withMetadata(
            new com.hypixel.hytale.codec.KeyedCodec<>("GlyphPage",com.hypixel.hytale.codec.Codec.STRING),"Saved "+i));
        saved.put("Contents",SimpleItemContainer.CODEC.encode(old,new ExtraInfo()));
        var converted=GlyphNode.CODEC.decode(saved,new ExtraInfo());
        var tray=converted.inventory();
        boolean same=tray.getCapacity()==13 && old.getItemStack((short)0).equals(tray.getItemStack((short)0))
            && old.getItemStack((short)1).equals(tray.getItemStack((short)1));
        for (short i=2;i<7;i++) same&=ItemStack.isEmpty(tray.getItemStack(i));
        for (short i=2;i<8 && same;i++) same=old.getItemStack(i).equals(tray.getItemStack((short)(i+5)));
        check(same,"migrated eight-slot Press preserves both inputs and all six distinct Prints");
    }

    private void weatherRange() {
        var weather=world.getEntityStore().getStore().getResource(
            com.hypixel.hytale.builtin.weather.resources.WeatherResource.getResourceType());
        int forced=weather.getForcedWeatherIndex();
        String before=forced==0?null:com.hypixel.hytale.server.core.asset.type.weather.config.Weather.getAssetMap().getAsset(forced).getId();
        var range=new com.hytaleinfinite.glyph.RadioRange(64,384,16,85);
        long low=BlockPos.pack(x+8,64,z+14),high=BlockPos.pack(x+8,319,z+14);
        try {
            weather.setForcedWeather("Zone1_Storm");
            check(range.range(world,low)==16 && range.range(world,high)==85,"storm antenna settings");
            weather.setForcedWeather("Zone1_Rain");
            check(range.range(world,low)==64 && range.range(world,high)==384,"ordinary rain keeps clear radio range");
        } finally { weather.setForcedWeather(before); }
    }

    private void fuelOptions(Runnable done) {
        String key="infinite.glyph.roverFuel";
        String previous=System.setProperty(key,"false");
        boot(16,5,"""
            assert(turtle.getFuelLevel()=="unlimited" and turtle.getFuelLimit()=="unlimited")
            assert(turtle.getItemCount(1)==1 and turtle.refuel(1))
            assert(shell.run("refuel all") and turtle.getItemCount(1)==1)
            assert(shell.run("tunnel 1 narrow"))
            assert(shell.run("go BK") and shell.execute("turn","LT","rt"))
            print("free trip")
            """);
        test.when(()->node(16,5)!=null && node(16,5).screen().contains("free trip"),175,()->{
            if (previous==null) System.clearProperty(key); else System.setProperty(key,previous);
            var rover=node(16,5);
            check(rover!=null && rover.fuel()==79 && rover.screen().contains("free trip"),
                "unlimited fuel preserves the tank and cargo through a tunnel and return / "+report(rover));
            if (rover==null) { done.run(); return; }
            boot(16,5,"""
                assert(turtle.getFuelLevel()==79 and turtle.getFuelLimit()==20000 and turtle.getItemCount(1)==1)
                assert(not pcall(turtle.select) and not pcall(turtle.select,17) and not pcall(turtle.getItemCount,"1"))
                assert(not pcall(turtle.transferTo,0) and not pcall(turtle.compareTo))
                assert(not pcall(turtle.drop,-1) and not pcall(turtle.suckDown,-1) and not pcall(turtle.refuel,-1))
                assert(not pcall(turtle.dig,"top") and not pcall(turtle.place,42))
                assert(select("#",turtle.select(1))==1 and select("#",turtle.detect())==1)
                assert(turtle.transferTo(1) and turtle.transferTo(4,0) and turtle.getItemCount(1)==1)
                assert(turtle.select(4) and turtle.transferTo(1) and turtle.select(1))
                print("fuel restored")
                """);
            test.when(()->rover.screen().contains("fuel restored") || rover.status().equals("Ready"),125,()->{
                check(rover.screen().contains("fuel restored"),"stored fuel, slot and count checks / "+report(rover));
                rover.powerOff(world);
                openQuarry(done);
            });
        });
    }

    // Run above the cleared tunnel after restart. Its ceiling cells are now
    // available for the protected floor two blocks below this fresh Rover.
    private void openQuarry(Runnable done) {
        int bx=x+18,by=y+3,bz=z+12;
        for(int dx=-1;dx<=0;dx++) for(int dz=0;dz<=1;dz++) for(int h=-2;h<=0;h++)
            if(dx!=0 || dz!=0 || h!=0) test.place(bx+dx,by+h,bz+dz,"Rock_Stone",Direction.UP);
        test.place(bx,by-1,bz-1,"Rock_Stone",Direction.UP);
        test.place(bx,by,bz-1,"Furniture_Crude_Chest_Small",Direction.UP);
        test.place(bx,by,bz,"Glyph_Quarry_Rover",Direction.UP);
        var start=GlyphNode.at(world,bx,by,bz);
        start.inventory().setItemStackForSlot((short)0,new ItemStack("Ingredient_Charcoal",2));
        for(short i=1;i<16;i++) start.inventory().setItemStackForSlot(i,new ItemStack("Soil_Dirt"));
        var guard=MachinePermissions.register(c->c.world()==world && c.y()==by-2 && c.x()>=bx-1 && c.x()<=bx &&
            c.z()>=bz && c.z()<=bz+1 && c.kind()==MachinePermissions.Kind.BREAK?
            MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
        start.save(world,"startup.lua","assert(shell.run('excavate 2')) print('pit delivered')");
        start.boot(world,null);
        boolean[] obstructed={false};
        test.when(()->{
            if (!obstructed[0] && GlyphNode.at(world,bx,by,bz)==null) {
                for (int dx=-1;dx<=0;dx++) for (int dz=0;dz<=1;dz++) {
                    var down=GlyphNode.at(world,bx+dx,by-1,bz+dz);
                    if (down!=null && down.rover()) {
                        test.place(bx,by,bz,"Rock_Stone",Direction.UP);
                        obstructed[0]=true;
                    }
                }
            }
            var rover=GlyphNode.at(world,bx,by,bz);
            return rover!=null && rover.screen().contains("pit delivered");
        },1100,()->{
            guard.close();
            var rover=GlyphNode.at(world,bx,by,bz);
            check(rover!=null && rover.fuel()==70 && obstructed[0] && rover.screen().contains("Mined 24 items total.") &&
                Direction.SOUTH.toWorld(Blocks.rotation(world,bx,by,bz))==Direction.SOUTH,
                "surface quarry clears a new obstruction and returns facing forward / "+report(rover));
            boolean clear=true;
            for(int dx=-1;dx<=0;dx++) for(int dz=0;dz<=1;dz++) {
                clear&=Blocks.isClear(Blocks.type(world,bx+dx,by-1,bz+dz));
                if(dx!=0 || dz!=0) clear&=Blocks.isClear(Blocks.type(world,bx+dx,by,bz+dz));
                clear&="Rock_Stone".equals(Blocks.type(world,bx+dx,by-2,bz+dz).getId());
            }
            check(clear,"quarry cleared both layers and kept protected floor");
            var chest=ItemLookup.find(world,bx,by,bz-1,null);
            java.util.function.ToIntFunction<String> stored=id->{
                var stack=chest==null?null:chest.extract(64,item->item.getItemId().equals(id),true);
                return ItemStack.isEmpty(stack)?0:stack.getQuantity();
            };
            check(stored.applyAsInt("Rock_Stone_Cobble")==8 && stored.applyAsInt("Soil_Dirt")==15 &&
                stored.applyAsInt("Ingredient_Charcoal")==1,"full cargo quarry stores first drop and spare fuel");
            if(rover==null) {done.run();return;}
            checkDance(rover,bx,by,bz,done);
        });
    }

    private void checkDance(GlyphNode rover,int bx,int by,int bz,Runnable done) {
        rover.powerOff(world);
        rover.save(world,"startup.lua","""
            assert(shell.run("dance 4") and turtle.getFuelLevel()==70)
            print("four turns")
            local random=math.random
            math.random=function(lo,hi)
                if lo==1 and hi==9 then return 2 end
                return random(lo,hi)
            end
            assert(shell.run("dance"))
            print("key stopped")
            """);
        rover.boot(world,null);
        int serial=rover.id();
        test.when(()->GlyphNode.at(world,bx,by+1,bz)!=null,360,()->{
            var raised=GlyphNode.at(world,bx,by+1,bz);
            // The move commits before the next terminal refresh. Check the
            // position now and both printed markers once the key is handled.
            check(raised!=null && raised.id()==serial && raised.fuel()==69,
                "four free turns then one lift / "+report(raised));
            if(raised==null){rover.powerOff(world);done.run();return;}
            check(raised.event("key","32","false"),"dance accepts key in the air");
            test.when(()->raised.screen().contains("key stopped"),120,()->{
                check(raised.screen().contains("four turns") && raised.screen().contains("key stopped")
                    && raised==GlyphNode.at(world,bx,by+1,bz)
                    && raised.fuel()==69 && Direction.SOUTH.toWorld(Blocks.rotation(world,bx,by+1,bz))==Direction.SOUTH,
                    "dance stopped before next turn / "+report(raised));
                raised.powerOff(world);
                attachedTools(raised,done);
            });
        });
    }

    private void attachedTools(GlyphNode rover,Runnable done) {
        var registration=Peripherals.registerRover("Ingredient_Stick",(node,side,stack)->
            new Peripherals.Device("compass_sensor",java.util.Map.of("side",(id,args)->{
                var out=new com.google.gson.JsonArray();
                out.add(side); out.add(id); return out;
            })));
        rover.inventory().setItemStackForSlot((short)15,new ItemStack("Ingredient_Stick"));
        rover.save(world,"startup.lua","""
            assert(turtle.select(16) and turtle.equipRight())
            local sensor=assert(peripheral.find("compass_sensor"))
            local side,id=sensor.side()
            assert(side=="right" and id==os.getComputerID())
            assert(fs.isReadOnly("manuals") and fs.exists("manuals/help/tips.txt"))
            local f=assert(fs.open("manuals/help/tips.txt","r"))
            assert(f.readAll()=="mapped") f.close()
            assert(not fs.open("manuals/no","w"))
            fs.copy("manuals/help","notes")
            assert(fs.exists("notes/tips.txt"))
            print("add-ons ok")
            """);
        rover.boot(world,null);
        var mount=rover.mount("manuals",java.util.Map.of("help/tips.txt","mapped"));
        test.when(()->rover.screen().contains("add-ons ok") || rover.status().equals("Ready"),150,()->{
            check(rover.screen().contains("add-ons ok"),"Rover peripheral and read-only file mount / "+report(rover));
            registration.close(); mount.close();
            rover.powerOff(world); done.run();
        });
    }

    private void reducedQuota(Runnable done) {
        put(5,13,"Glyph_Disk_Dock");
        test.later(5,()->{
            // Mount a Terminal saved on a server with a higher allowance.
            var legacy=new org.bson.BsonDocument("Serial",new org.bson.BsonInt32(4831));
            legacy.put("Files",com.hypixel.hytale.codec.Codec.STRING_ARRAY.encode(
                new String[]{"legacy.bin","\u00ff".repeat(1_200_000)},new ExtraInfo()));
            node(5,13).inventory().setItemStackForSlot((short)0,new ItemStack("Glyph_Terminal").withMetadata("GlyphDrive",legacy));
            boot(5,14,"""
                local cap=fs.getCapacity("disk")
                local large="disk/legacy.bin"
                local f=assert(fs.open(large,"rb"))
                local contents=f.readAll() f.close()
                assert(#contents==1200000 and contents:byte(1)==255 and contents:byte(#contents)==255)
                assert(fs.getFreeSpace("disk")==math.max(0,cap-#contents))
                fs.move(large,"disk/recovery.bin")
                assert(not fs.exists(large) and fs.getSize("disk/recovery.bin")==#contents)
                if cap<#contents then
                    assert(not pcall(fs.writeFile,large,"x"))
                    fs.writeFile("disk/recovery.bin",contents:sub(1,-2))
                    assert(fs.getSize("disk/recovery.bin")==#contents-1)
                end
                fs.writeFile("disk/recovery.bin","saved")
                assert(fs.getFreeSpace("disk")==cap-500)
                fs.delete("disk/recovery.bin")
                assert(fs.getFreeSpace("disk")==cap)
                print("quota recovery")
                """);
            var unit=node(5,14);
            test.when(()->unit.screen().contains("quota recovery") || unit.status().equals("Ready"),200,()->{
                check(unit.screen().contains("quota recovery"),"read and shrink an older oversized drive / "+report(unit));
                unit.powerOff(world);
                fuelOptions(done);
            });
        });
    }

    private void addon(Runnable done) {
        var unit=node(5,14);
        unit.powerOff(world);
        test.place(x+5,y-1,z+14,"Rock_Stone",Direction.UP);
        var tick=Thread.currentThread();
        var methods=new java.util.HashMap<String,Peripherals.Method>();
        methods.put("echo",(computer,values)->{
            if (computer!=unit.id() || Thread.currentThread()!=tick) throw new IllegalArgumentException("Wrong caller or thread");
            return values;
        });
        methods.put("reject",(computer,values)->{ throw new IllegalArgumentException("Gauge is busy"); });
        methods.put("functions",Peripherals.references((computer,values)->{
            var reply=new com.google.gson.JsonArray();
            reply.add("echo");
            var fields=new com.google.gson.JsonObject();
            fields.addProperty("sample","echo");
            fields.addProperty("blocked","reject");
            reply.add(fields);
            reply.add(fields);
            reply.add(com.google.gson.JsonNull.INSTANCE);
            return reply;
        }));
        methods.put("missing",Peripherals.references((computer,values)->values));
        for (int i=0;i<40;i++) {
            int reading=i;
            methods.put("channel_"+i,(computer,values)->{
                var reply=new com.google.gson.JsonArray();
                reply.add(reading);
                return reply;
            });
        }
        var device=new Peripherals.Device("gauge",methods);
        var hub=Peripherals.Device.hub(java.util.Map.of("gauge_1",device));
        var attachment=Peripherals.register((w,i,j,k,face)->
            w==world && i==x+5 && j==y-1 && k==z+14 && face==Direction.UP?hub:null);
        boot(5,14,"""
            local h=assert(peripheral.find("peripheral_hub"))
            local env=setmetatable({peripheral=peripheral},{__index=_G})
            assert(loadfile("rom/apis/peripheral.lua","t",env))()
            env.peripheral=env
            local wrapped=assert(env.wrap("gauge_1"))
            assert(env.hasType(wrapped,"gauge") and env.getName(wrapped)=="gauge_1")
            assert(wrapped.channel_0()==0 and wrapped.channel_0~=env.wrap("gauge_1").channel_0)
            local virtual={getType=function(n) if n=="test" then return "drive" end end,
                call=function(n,k) assert(n=="test" and k=="getDiskLabel") return "Example" end}
            local mock=setmetatable({peripheral=virtual},{__index=_G})
            assert(loadfile("rom/apis/disk.lua","t",mock))()
            assert(mock.getLabel("test")=="Example" and mock.getLabel("missing")==nil)
            assert(h.isPresentRemote("gauge_1") and h.getTypeRemote("gauge_1")=="gauge")
            local g=assert(peripheral.find("gauge"))
            assert(peripheral.getName(g)=="gauge_1" and #peripheral.getMethods("gauge_1")==44)
            assert(g.channel_0()==0 and peripheral.call("gauge_1","channel_39")==39)
            local methods=table.pack(h.callRemote("gauge_1","functions"))
            local read,a,view=table.unpack(methods,1,methods.n)
            assert(methods.n==4 and methods[4]==nil and type(read)=="function" and type(a.sample)=="function")
            assert(read(123)==123 and a~=view)
            a.sample=false
            local list=view.sample({"first",true,12345})
            assert(#list==3 and list[1.0]=="first" and list[2] and list[3]==12345)
            assert(select("#",view.sample())==0 and not pcall(view.blocked))
            assert(g.echo("@echo")=="@echo" and g.echo({sample="echo"}).sample=="echo")
            assert(not pcall(g.missing,"not_registered") and not pcall(g.missing,{sample="unknown"}))
            print("gauge bindings")
            local b=string.char(0,128,255)
            local t=table.pack(h.callRemote("gauge_1","echo",false,nil,4.5,{items={b,true}},nil))
            assert(t.n==5 and t[1]==false and t[2]==nil and t[3]==4.5 and t[4].items[1]==b and t[4].items[2] and t[5]==nil)
            local ok,why=pcall(g.reject)
            assert(not ok and tostring(why):find("Gauge is busy"))
            local called,reason=pcall(function() view.blocked() end)
            assert(not called and tostring(reason):match("startup%.lua:%d+: Gauge is busy"),reason)
            print("gauge connected")
            local function await(kind)
                repeat local _,id=os.pullEvent(kind) until id=="gauge_1"
            end
            local function absent(...) return select("#",...)==1 and (...)==nil end
            await("peripheral_detach")
            assert(not peripheral.isPresent("gauge_1") and absent(g.echo(1)))
            assert(not pcall(read,1) and not pcall(view.sample,2))
            print("gauge protected")
            await("peripheral")
            assert(peripheral.call("gauge_1","echo",42)==42)
            assert(read(321)==321 and view.sample(456)==456)
            print("gauge returned")
            await("peripheral_detach")
            assert(not peripheral.find("gauge") and absent(g.echo(1)))
            assert(not pcall(read,1) and not pcall(view.sample,2))
            print("gauge removed")
            """);
        test.when(()->unit.screen().contains("gauge connected"),125,()->{
            check(unit.screen().contains("gauge connected"),"add-on methods, nested data, nil and byte values / "+report(unit));
            check(unit.screen().contains("gauge bindings"),"world thread, 44 methods, checked callables and independent tables / "+report(unit));
            var claim=MachinePermissions.register(c->c.world()==world && c.x()==x+5 && c.y()==y-1 && c.z()==z+14
                ?MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
            test.when(()->unit.screen().contains("gauge protected"),50,()->{
                claim.close();
                check(unit.screen().contains("gauge protected"),"claim blocks access to add-on / "+report(unit));
                test.when(()->unit.screen().contains("gauge returned"),50,()->{
                    attachment.close();
                    check(unit.screen().contains("gauge returned"),"add-on visible after access restored / "+report(unit));
                    test.when(()->unit.screen().contains("gauge removed"),50,()->{
                        check(unit.screen().contains("gauge removed"),"unregistered add-on detaches / "+report(unit));
                        unit.powerOff(world);
                        reducedQuota(done);
                    });
                });
            });
        });
    }

    void run(boolean resume,Runnable done) {
        if (resume) {
            new GlyphNumberTests(test,world,x+22,y-26,z+21).resume();
            var savedDock=GlyphNode.at(world,x+16,y-24,z+17);
            check(savedDock!=null && "Loaded15".equals(Blocks.state(world,x+16,y-24,z+17)) &&
                "Glyph_Red_Disk".equals(savedDock.inventory().getItemStack((short)0).getItemId()),
                "red Disk and matching tray after restart");
            var savedBands=GlyphNode.at(world,x+21,y-10,z+24);
            check(savedBands!=null && "Coat17Rig0".equals(Blocks.state(world,x+21,y-10,z+24)) &&
                "return 723".equals(savedBands.file("keep.lua")),"rainbow bands and saved drive after restart");
            check(node(2,19)!=null && "Coat4Rig0".equals(Blocks.state(world,x+2,y,z+19)),
                "Azure finish survives workshop restart");
            boot(5,14,"""
                local p=assert(peripheral.wrap("left"))
                local x,y=p.getCursorPos()
                assert(x==5 and y==3 and not p.endPage())
                assert(p.getInkColor()==colors.green)
                p.write("y")
                assert(p.pushItems("right",9,1,5)==1 and p.endPage())
                assert(p.getInkLevel()==1 and p.getPaperLevel()==1 and p.newPage())
                assert(p.getPaperLevel()==0 and p.getInkLevel()==0 and not p.newPage())
                assert(p.pushItems("right",10,1,6)==1 and p.endPage())
                print("page restored")
                """);
            boot(14,3,"""
                assert(not peripheral.find("speaker") and peripheral.find("monitor"))
                local f=assert(fs.open("wiring","r"))
                local port=peripheral.wrap("front")
                assert(port.getNameLocal()==f.readLine())
                assert(peripheral.getName(peripheral.find("monitor"))==f.readLine())
                f.close()
                print("privacy restored")
                """);
            boot(17,17,"""
                local relay = assert(peripheral.find("command"))
                assert(relay.getCommand()=="testforblock ~-1 ~ ~ Glyph_Runic_Terminal")
                assert(relay.runCommand())
                print("relay restored")
                """);
            boot(16,5,"""
                assert(turtle.getEquippedLeft().name=="Glyph_Rift_Radio")
                assert(turtle.getEquippedRight().name=="Tool_Pickaxe_Iron")
                assert(peripheral.wrap("left").isWireless() and not peripheral.hasType("left","peripheral_hub"))
                assert(turtle.getItemCount(2)==0)
                print("equipped")
                """);
            test.when(()->node(3,3)!=null && node(3,3).screen().contains("restored")
                && node(16,5).screen().contains("equipped") && node(17,17).screen().contains("relay restored")
                && node(14,3).status().equals("Ready") && node(5,14).status().equals("Ready")
                && node(12,11).status().equals("Ready"),300,()->{
                var pigment=pageInks(node(4,14).inventory().getItemStack((short)8));
                check(node(5,14).screen().contains("page restored") && "Saved\n\n\n   xy".equals(printed(9))
                    && pigment!=null && pigment[0].endsWith("44"),
                    "unfinished page, cursor, ink and paper restored / "+report(node(5,14))+" / "+printed(9));
                check(node(14,3).screen().contains("privacy restored"),"Link Port remembers specific hidden faces and numeric names / "+report(node(14,3)));
                var d=node(3,3);
                check(node(17,17).screen().contains("relay restored"),"Rune Relay command survived restart / "+report(node(17,17)));
                check(d!=null && d.screen().contains("restored"),"saved startup / "+report(d));
                check(d!=null && "persist".equals(d.file("programs/test.txt")),"hard drive persisted");
                check(node(4,3)!=null && node(4,3).screen().contains("Workshop"),"display persisted");
                check(node(11,23)!=null && node(11,23).screen().equals("\nEast gate\nOpen\n"),
                    "edited Copper Sign persisted");
                check(node(25,13)!=null && node(25,13).screen().startsWith("ight") &&
                    node(25,13).palette().startsWith("1945c7"),"joined display text and custom colour persisted");
                check(node(20,21).screen().contains("dates restored"),"file timestamps survived restart / "+report(node(20,21)));
                check(node(12,11).screen().contains("marks restored"),"internal and Disk read-only paths survived restart / "+report(node(12,11)));
                check(node(3,2)!=null && !ItemStack.isEmpty(node(3,2).inventory().getItemStack((short)7)),"print persisted");
                check(node(13,23)!=null && node(13,23).screen().startsWith("B"),"framed Journal reopens on second page");
                new GlyphArchiveTests(test,world,x+3,y-24,z+2).resume();
                var cases=GlyphNode.at(world,x+4,y-24,z+14);
                check(cases!=null && cases.screen().contains("both recovered"),"both fitted Field Cases and contents persisted / "+report(cases));
                var wallPort=GlyphNode.at(world,x+25,y-21,z+26);
                check(wallPort!=null && Blocks.state(world,x+25,y-21,z+27).startsWith("Join")
                    && Blocks.state(world,x+26,y-21,z+26).startsWith("Join"),"both mounted cables retained on restart");
                check(node(16,5)!=null && node(16,5).fuel()==79,"rover position and fuel persisted");
                check(node(16,5).screen().contains("equipped"),"fitted tools and radio persisted / "+report(node(16,5)));
                check("Rig7".equals(Blocks.state(world,x+16,y,z+5)) && BlockFrames.of(world).frame(x+16,y,z+5)==256+63,
                    "loaded Rover displays left Rift Radio and right pick");
                new GlyphStandTests(test,world,x+7,y-13,z+8).resume(()->
                    new GlyphPanelMemoryTests(test,world,x+7,y-13,z+13).resume(()->
                        new GlyphBoundaryTests(test,world,x+29,y+4,z+29).start(true,()->addon(done))));
            });
            return;
        }
        Set<String> recipes=MachineRecipes.automatic(BenchType.Crafting).stream().filter(r->r.getPrimaryOutput()!=null)
            .map(r->r.getPrimaryOutput().getItemId()).filter(id->id!=null && id.startsWith("Glyph_")).collect(Collectors.toSet());
        check(recipes.size()==42 && recipes.containsAll(Set.of("Glyph_Copper_Sign","Glyph_Link_Plate","Glyph_Print_Frame","Glyph_Field_Case","Glyph_Script_Stand")),
            "42 workbench recipes / "+recipes);
        put(3,3,"Glyph_Gilded_Terminal");
        new GlyphBoundaryTests(test,world,x+29,y+4,z+29).start(false,()->{});
        new GlyphSharedFiles(test,world,x+9,y+3,z+15).run();
        new GlyphNumberTests(test,world,x+22,y-26,z+21).run();
        put(4,3,"Glyph_Gilded_Display");
        put(2,3,"Glyph_Disk_Dock");
        put(3,2,"Glyph_Press");
        put(4,14,"Glyph_Press");
        put(5,14,"Glyph_Terminal");
        put(6,14,"Glyph_Rover");
        put(8,14,"Glyph_Radio");
        put(9,14,"Glyph_Terminal");
        put(10,14,"Glyph_Radio");
        put(11,14,"Glyph_Display");
        put(12,14,"Glyph_Gilded_Terminal");
        put(3,4,"Glyph_Radio");
        test.place(x+3,y-1,z+3,"Signals_Constant",Direction.UP);
        put(8,3,"Glyph_Terminal");
        put(8,4,"Glyph_Rift_Radio");
        put(9,3,"Glyph_Signal_Relay");
        put(3,7,"Glyph_Terminal");
        put(7,7,"Glyph_Terminal");
        for (int i=4;i<=6;i++) {
            test.place(x+i,y-1,z+7,"Rock_Stone",Direction.UP);
            put(i,7,"Signals_Bundled_Wire");
        }
        put(7,3,"Glyph_Signal_Relay");
        put(16,4,"Glyph_Quarry_Rover");
        put(16,5,"air");
        put(16,6,"air");
        put(14,3,"Glyph_Terminal");
        put(14,4,"Glyph_Link_Port");
        put(14,5,"Glyph_Data_Cable");
        put(14,6,"Glyph_Link_Port");
        put(13,6,"Glyph_Display");
        put(14,7,"Glyph_Chime");
        put(13,3,"Circuitry_Battery");
        put(15,3,"Kinetic_Fluid_Tank");
        put(8,11,"Glyph_Terminal");
        put(7,11,"Glyph_Rover");
        put(9,11,"Glyph_Rover");
        put(8,12,"Circuitry_Battery");
        put(4,11,"Glyph_Terminal");
        put(12,11,"Glyph_Terminal");
        put(11,11,"Glyph_Disk_Dock");
        put(18,12,"Glyph_Quarry_Rover");
        put(16,8,"Glyph_Quarry_Rover");
        put(16,9,"Rock_Stone");
        put(15,9,"Rock_Stone");
        test.place(x+16,y+1,z+9,"Rock_Stone",Direction.UP);
        for (int i=17;i<=19;i++) for (int j=12;j<=13;j++) {
            if (i!=18 || j!=12) put(i,j,"Rock_Stone");
            test.place(x+i,y+1,z+j,"Rock_Stone",Direction.UP);
        }
        put(16,12,"Rock_Stone");
        put(18,14,"Rock_Stone");
        test.place(x+18,y+1,z+14,"Rock_Stone",Direction.UP);
        put(20,3,"Glyph_Quarry_Rover");
        put(20,4,"Rock_Stone");
        put(19,4,"Glyph_Rover");
        test.place(x+19,y-1,z+5,"Soil_Dirt",Direction.UP);
        put(19,5,"Plant_Grass_Lush");
        put(19,6,"Rock_Stone");
        test.place(x+19,y+1,z+4,"air",Direction.UP);
        test.place(x+19,y+2,z+4,"Rock_Stone",Direction.UP);
        put(21,9,"Glyph_Gilded_Rover");
        put(21,10,"air");
        put(4,17,"Glyph_Terminal");
        put(3,17,"Kinetic_Fluid_Tank");
        put(5,17,"Circuitry_Fluid_Tank");
        put(4,18,"Kinetic_Basin");
        put(9,17,"Glyph_Display");
        put(10,17,"Glyph_Terminal");
        put(10,18,"Glyph_Radio");
        put(13,17,"Glyph_Terminal");
        put(13,18,"Glyph_Radio");
        put(20,17,"Glyph_Terminal");
        put(20,18,"Glyph_Rift_Radio");
        put(24,3,"Glyph_Rover");
        put(24,4,"Rock_Stone");
        put(24,8,"Glyph_Rover");
        put(26,8,"Glyph_Rover");
        test.place(x+26,y-1,z+8,"Glyph_Press",Direction.UP);
        test.place(x+26,y-2,z+8,"Glyph_Rover",Direction.UP);
        put(23,10,"Glyph_Rover");
        put(23,11,"Glyph_Press");
        put(22,10,"Glyph_Chime");
        put(23,9,"Glyph_Terminal");
        put(24,10,"Glyph_Disk_Dock");
        put(23,13,"Glyph_Gilded_Terminal");
        put(24,13,"Glyph_Gilded_Display");
        put(25,13,"Glyph_Gilded_Display");
        put(26,13,"Glyph_Display");
        put(18,21,"Glyph_Gilded_Terminal");
        put(17,17,"Glyph_Runic_Terminal");
        put(18,17,"Glyph_Rune_Relay");
        put(22,17,"Glyph_Runic_Terminal");
        put(26,17,"Glyph_Terminal");
        put(26,10,"Glyph_Terminal");
        put(25,15,"Glyph_Press");
        put(26,15,"Glyph_Gilded_Terminal");
        put(27,15,"Glyph_Gilded_Display");
        put(19,8,"Glyph_Quarry_Rover");
        put(19,9,"Glyph_Terminal");
        put(18,8,"air");
        test.place(x+19,y+1,z+8,"air",Direction.UP);
        test.place(x+19,y-1,z+9,"Rock_Stone",Direction.UP);
        put(25,6,"Glyph_Terminal");
        put(24,6,"Glyph_Disk_Dock");
        put(26,6,"Glyph_Disk_Dock");
        put(23,17,"Glyph_Disk_Dock");
        put(10,24,"Glyph_Terminal");
        put(10,25,"Glyph_Link_Port");
        put(9,25,"Glyph_Data_Cable");
        put(8,25,"Glyph_Link_Port");
        put(7,25,"Glyph_Signal_Relay");
        put(6,25,"Glyph_Terminal");
        put(23,24,"Glyph_Terminal");
        put(23,25,"Glyph_Radio");
        put(26,24,"Glyph_Orchard_Rover");
        put(26,25,"air");
        test.place(x+26,y-1,z+25,"Soil_Dirt",Direction.UP);
        for (int col=19;col<=23;col++) put(col,21,"Glyph_Terminal");
        put(24,21,"Glyph_Gilded_Terminal");
        put(25,21,"Glyph_Gilded_Terminal");
        put(14,13,"Glyph_Terminal");
        put(15,13,"Glyph_Chime");
        put(16,13,"Glyph_Terminal");
        put(13,13,"Glyph_Disk_Dock");
        put(26,21,"Glyph_Terminal");
        put(16,23,"Glyph_Quarry_Rover");
        for (int dx:new int[]{18,20}) {
            put(dx,23,dx==18?"Glyph_Disk_Dock":"Glyph_Press");
            test.place(x+dx,y-1,z+24,"Rock_Stone",Direction.UP);
            check(Blocks.place(world,x+dx,y,z+24,"Signals_Comparator",SignalPlacement.along(0,1)),
                "mounted comparator behind "+dx);
            put(dx,25,"Glyph_Terminal");
        }
        put(17,23,"Glyph_Terminal");
        put(11,22,"Glyph_Quarry_Rover");
        put(5,20,"Glyph_Quarry_Rover");
        put(5,21,"air");
        test.place(x+5,y-1,z+20,"air",Direction.UP);
        test.place(x+5,y+1,z+20,"air",Direction.UP);
        put(8,20,"Glyph_Orchard_Rover");
        put(8,21,"Soil_Dirt");
        put(7,20,"air");
        put(6,20,"Soil_Dirt");
        test.place(x+8,y-1,z+20,"air",Direction.UP);
        test.place(x+8,y-2,z+20,"Soil_Dirt",Direction.UP);
        put(11,20,"Glyph_Rover");
        put(11,21,"Rock_Stone");
        put(15,20,"Glyph_Rover");
        put(15,21,"Rock_Stone");
        put(14,20,"Rock_Stone");
        put(16,20,"Rock_Stone");
        test.place(x+15,y-1,z+20,"Rock_Stone",Direction.UP);
        put(11,23,"air");
        put(13,22,"Glyph_Rover");
        put(13,23,"Glyph_Print_Frame");
        test.place(x+11,y+1,z+22,"air",Direction.UP);
        test.place(x+11,y-1,z+22,"air",Direction.UP);
        for (int i=15;i<=16;i++) for (int j=23;j<25;j++) test.place(x+i,y-1,z+j,"Rock_Stone",Direction.UP);
        test.place(x+16,y-2,z+23,"Rock_Stone",Direction.UP);
        for (int[] p:STATIONS) {
            test.place(x+p[0],y+p[1],z+p[2],"Glyph_Terminal",Direction.UP);
            test.place(x+p[0],y+p[1],z+p[2]+1,"Glyph_Radio",Direction.UP);
        }
        test.later(12,()->exercise(done));
    }

    private void insert(int dx,int dz,String key,int n) {
        var port=ItemLookup.find(world,x+dx,y,z+dz,null);
        ItemStack stack=new ItemStack(key,n);
        check(port!=null && port.insert(stack,true)==n && port.insert(stack,false)==n,"insert "+key);
    }

    private static final int[][] STATIONS={{3,0,20},{13,0,20},{3,0,26},{13,3,26},{7,2,23}};
    private GlyphNode station(int index) {
        var p=STATIONS[index];
        return GlyphNode.at(world,x+p[0],y+p[1],z+p[2]);
    }
    private void trayLevels() {
        insert(18,23,"Glyph_Disk",1);
        insert(20,23,"Glyph_Ink",1);
        insert(20,23,"Glyph_Paper",1);
        test.later(8,()->{
            float frame=BlockFrames.of(world).frame(x+18,y,z+23);
            check(frame>0 && frame<31,"Dock latch moves on insertion / "+frame);
        });
        test.later(28,()->{
            int disk=SignalInputs.level(world,x+18,y,z+25,Direction.NORTH);
            int paper=SignalInputs.level(world,x+20,y,z+25,Direction.NORTH);
            check(disk==15 && paper==1,"Signals comparators read a Disk and one sheet with ink / "+disk+" / "+paper);
            check("Loaded".equals(Blocks.state(world,x+18,y,z+23)) &&
                "Paper".equals(Blocks.state(world,x+20,y,z+23)),"media and stock appear on their devices");
            node(18,23).inventory().setItemStackForSlot((short)0,new ItemStack("Ingredient_Bar_Copper"),false);
            node(20,23).inventory().setItemStackForSlot((short)7,new ItemStack("Glyph_Print"),false);
        });
        test.later(32,()->{
            check("Both".equals(Blocks.state(world,x+20,y,z+23)) &&
                "Invalid".equals(Blocks.state(world,x+18,y,z+23)),"both Press trays and red Dock indicator");
            node(20,23).inventory().removeItemStackFromSlot((short)1);
            boot(17,23,"""
                local dock=assert(peripheral.wrap("right"))
                assert(dock.isDiskPresent() and not dock.hasData() and not dock.hasAudio())
                assert(not dock.getMountPath() and not dock.getDiskID())
                assert(dock.getAudioTitle()==false and disk.getAudioTitle("right")==false)
                assert(select("#",dock.getDiskLabel())==0 and select("#",disk.getLabel("right"))==0)
                assert(not pcall(dock.setDiskLabel,false))
                dock.ejectDisk()
                assert(not dock.isDiskPresent())
                print("unreadable ejected")
                """);
        });
        test.later(40,()->{
            check("Printed".equals(Blocks.state(world,x+20,y,z+23)),"printed output without stock");
            node(20,23).inventory().removeItemStackFromSlot((short)7);
            node(20,23).inventory().removeItemStackFromSlot((short)0);
        });
    }

    private void exercise(Runnable done) {
        trayLevels();
        pressFaces();
        splitDisplay();
        gildedArmour();
        new GlyphBreakTests(test,world,x+21,y-15,z+6).run();
        new GlyphCircuitTests(test,world,x+3,y-21,z+12).run();
        new GlyphSupplyTests(test,world,x+4,y-21,z+20).run();
        new GlyphPlateTests(test,world,x+4,y-24,z+6).run();
        new GlyphMediaTests(test,world,x+13,y-24,z+17).run();
        new GlyphReachTests(test,world,x+4,y-24,z+23).run();
        new GlyphFieldCaseTests(test,world,x+4,y-24,z+14).run();
        new GlyphCraftTests(test,world,x+8,y-24,z+12).run();
        new GlyphArchiveTests(test,world,x+3,y-24,z+2).run();
        new GlyphVehicleTests(test,world,x+6,y-18,z+2).run();
        new GlyphFaceTests(test,world,x+14,y-18,z+12).run();
        new GlyphUpgradeTests(test).run();
        new GlyphPanelTests(test,world,x+18,y-18,z+17).run();
        // Keep the drop collection box clear of both explosion columns above.
        new GlyphMakerTests(test,world,x+12,y-18,z+24).run();
        exhibit();
        roverEnamel();
        refitHardware();
        gildCases();
        compostAndUpgrades();
        largeChest();
        apiary();
        livestock();
        new GlyphBlastTests(test,world,x+6,y-11,z+24).run();
        launchBoat();
        insert(11,22,"Glyph_Copper_Sign",3);
        boot(11,22,"""
            assert(turtle.place("East gate\\nClosed"))
            assert(not turtle.place("overwritten") and turtle.getItemCount()==2)
            assert(turtle.placeUp("1234567890123456789\\nb\\nc\\nd\\ne"))
            assert(turtle.placeDown("Below"))
            assert(turtle.getItemCount()==0 and not peripheral.isPresent("front"))
            assert(turtle.digDown("right") and turtle.getItemDetail().name=="Glyph_Copper_Sign")
            assert(turtle.placeDown("Lower gate"))
            print("signs ready")
            """);
        boot(23,9,"rs.setAnalogOutput('front',12)");
        boot(23,10,"""
            local compass={"printer","speaker","computer","drive"}
            local function facing(i)
                assert(peripheral.getType("front")==compass[i])
                assert(peripheral.getType("right")==compass[i%4+1])
                assert(peripheral.getType("left")==compass[(i+2)%4+1])
                assert(rs.getAnalogOutput("right")==11 and rs.getAnalogOutput("top")==7)
                assert(rs.getBundledOutput("left")==0x8001 and rs.getBundledOutput("bottom")==4)
            end
            rs.setAnalogOutput("right",11)
            rs.setAnalogOutput("top",7)
            rs.setBundledOutput("left",0x8001)
            rs.setBundledOutput("bottom",4)
            while rs.getAnalogInput("back")~=12 do os.pullEvent("redstone") end
            sleep(.1)
            for i=1,4 do
                facing(i)
                assert(turtle.turnRight())
                os.pullEvent("redstone")
                assert(rs.getAnalogInput(({ "right","front","left","back" })[i])==12)
            end
            facing(1)
            for i=4,2,-1 do assert(turtle.turnLeft()) facing(i) end
            print("facing west")
            """);
        insert(26,24,"Plant_Seeds_Wheat",2);
        boot(26,24,"""
            assert(not turtle.place() and turtle.getItemCount(1)==2)
            assert(turtle.select(2))
            assert(turtle.place())
            print("tilled")
            assert(turtle.select(1) and turtle.place())
            assert(not turtle.place() and turtle.getItemCount(1)==1)
            local ok,crop=turtle.inspect()
            assert(ok and crop.tags.Farming and crop.name=="Plant_Crop_Wheat_Block")
            assert(not turtle.dig("right"))
            print("wheat planted")
            os.pullEvent("ripened")
            assert(turtle.dig("right"))
            print("picked")
            for i=1,16 do
                local stack=turtle.getItemDetail(i)
                if stack then print(stack.count,stack.name) end
                if stack and stack.name=="Plant_Crop_Wheat_Item" then print("wheat collected") end
            end
            """);
        boot(23,24,"""
            local radio=assert(peripheral.find("modem"))
            local ok,reason=pcall(radio.open,-1)
            assert(not ok and reason:find("Expected number in range 0-65535",1,true) and not pcall(radio.open,65536))
            radio.open(20.75)
            assert(radio.isOpen(20))
            radio.close(20)
            assert(not pcall(radio.transmit,0,-1,"bad") and not pcall(radio.transmit,65536,1,"bad"))
            for i=0,126 do radio.open(i) end
            radio.open(65535)
            radio.open(0)
            ok,reason=pcall(radio.open,127)
            assert(radio.isOpen(0) and radio.isOpen(65535) and not ok and reason:find("Too many open channels",1,true))
            radio.close(0)
            radio.open(127)
            assert(not radio.isOpen(0) and radio.isOpen(127))
            radio.closeAll()
            assert(not radio.isOpen(65535) and not radio.isOpen(127))
            print("channels ok")
            """);
        boot(6,25,"""
            while rs.getAnalogInput("right")~=4 do os.pullEvent("redstone") end
            rs.setAnalogOutput("right",11)
            print("sent level")
            while rs.getAnalogInput("right")~=6 do os.pullEvent("redstone") end
            rs.setBundledOutput("right",colors.black)
            print("sent colour")
            while rs.getAnalogInput("right")~=9 do os.pullEvent("redstone") end
            rs.setAnalogOutput("right",0)
            rs.setBundledOutput("right",0)
            print("cleared")
            """);
        boot(10,24,"""
            local relay=assert(peripheral.find("redstone_relay"))
            assert(peripheral.getName(relay):match("^redstone_relay_"))
            relay.setAnalogOutput("right",4)
            repeat os.pullEvent("redstone") until relay.getAnalogInput("right")==11
            print("level edge")
            relay.setAnalogOutput("right",6)
            repeat os.pullEvent("redstone") until relay.testBundledInput("right",colors.black)
            print("colour edge")
            relay.setAnalogOutput("right",9)
            repeat os.pullEvent("redstone") until not relay.getInput("right") and relay.getBundledInput("right")==0
            relay.setOutput("right",false)
            print("relay edges ok")
            """);
        insert(23,17,"Glyph_Disk",1);
        insert(25,15,"Glyph_Ink",1);
        insert(25,15,"Glyph_Paper",1);
        boot(26,15,"""
            local function key(k) os.queueEvent("key",k,false) end
            os.queueEvent("paste","local a=6\\n_G.edited=a*7")
            key(keys.leftCtrl) key(keys.right) key(keys.right) key(keys.enter)
            key(keys.leftCtrl) key(keys.right) key(keys.enter)
            key(keys.f2)
            key(keys.f5)
            key(keys.enter)
            key(keys.leftCtrl) os.queueEvent("char","p")
            key(keys.escape)
            assert(shell.run("edit --screen check") and edited==42 and fs.exists("check.lua"))
            edited=nil
            dofile("check.lua")
            assert(edited==42)
            os.queueEvent("paste","pr")
            key(keys.tab)
            os.queueEvent("paste","'oak')")
            peripheral.wrap("right").setFineGrid(true)
            os.queueEvent("monitor_touch","right",2,12)
            key(keys.escape)
            assert(shell.run("monitor right edit label.lua"))
            local f=assert(fs.open("label.lua","r"))
            assert(f.readAll()=="print('oak')")
            f.close()
            os.queueEvent("paste","pri")
            key(keys.down) key(keys.right)
            os.queueEvent("paste","'test')")
            key(keys.numPadEnter) key(keys.tab) key(keys.backspace)
            key(keys.f2) key(keys.escape)
            assert(shell.run("edit --screen cycle.lua"))
            local cycled=assert(fs.open("cycle.lua","r"))
            assert(cycled.readAll()=="printError('test')\\n")
            cycled.close()
            print("editor saved")
            """);
        insert(19,8,"Glyph_Disk_Dock",1);
        insert(19,8,"Glyph_Disk",1);
        insert(19,8,"Ingredient_Bar_Copper",3);
        insert(19,8,"Glyph_Pocket_Terminal",1);
        insert(19,8,"Glyph_Quarry_Rover",1);
        node(19,9).save(world,"startup.lua","os.setComputerLabel('Replanted') print('Workshop restored')");
        int original=node(19,9).id();
        boot(19,8,"""
            local serial=peripheral.wrap("front").getID()
            assert(turtle.select(16) and turtle.dig("right"))
            assert(turtle.getItemDetail().name=="Glyph_Terminal" and not turtle.detect())
            assert(turtle.turnRight() and turtle.place() and turtle.getItemCount()==0)
            local terminal=assert(peripheral.wrap("front"))
            assert(terminal.getID()==serial and not terminal.isOn())
            terminal.turnOn()
            for n=1,20 do if terminal.getLabel()=="Replanted" then break end sleep(.1) end
            assert(terminal.getLabel()=="Replanted")
            print("program moved")
            assert(turtle.turnLeft() and turtle.select(1) and turtle.placeUp())
            assert(turtle.select(3))
            local accepted,why=turtle.dropUp(1)
            assert(not accepted and why=="No space for items" and turtle.getItemCount()==3)
            assert(turtle.turnRight() and turtle.select(16))
            terminal.shutdown()
            assert(turtle.dig() and turtle.dropUp())
            assert(disk.hasData("top") and disk.getID("top")==nil and disk.getLabel("top")=="Replanted")
            assert(disk.getMountPath("top")=="disk" and fs.getCapacity("disk")==1000000)
            local data=assert(fs.open("large","wb"))
            data.write(("a"):rep(130000)) data.close()
            fs.copy("large","disk/large")
            assert(fs.getSize("disk/large")==130000)
            fs.delete("disk/large")
            disk.setLabel("top","Survey")
            local start=assert(fs.open("disk/startup.lua","w"))
            start.write("print('Workshop restored') print('Provisioned')")
            start.close()
            assert(turtle.suckUp() and turtle.place())
            local rebuilt=assert(peripheral.wrap("front"))
            assert(rebuilt.getID()==serial and rebuilt.getLabel()=="Survey" and not rebuilt.isOn())
            rebuilt.turnOn()
            assert(turtle.turnLeft())
            for i=4,5 do
                assert(turtle.select(i) and turtle.dropUp())
                assert(disk.hasData("top") and not disk.getID("top"))
                disk.setLabel("top","Assigned")
                assert(disk.getLabel("top")=="Assigned" and turtle.suckUp())
            end
            print("computer media ok")
            assert(turtle.select(2) and turtle.dropUp())
            assert(disk.isPresent("top"))
            assert(turtle.select(12) and turtle.suckUp(1))
            assert(turtle.getItemDetail().name=="Glyph_Disk" and not disk.isPresent("top"))
            assert(turtle.dropUp(1) and turtle.select(16) and turtle.digUp())
            assert(turtle.getItemDetail().name=="Glyph_Disk_Dock")
            assert(turtle.getItemDetail(1).name=="Glyph_Disk")
            print("dock collected")
            assert(turtle.select(3) and turtle.drop(2))
            assert(turtle.getItemCount()==1 and turtle.select(8))
            sleep(.2)
            assert(turtle.suck(1) and turtle.getItemCount()==1)
            assert(turtle.suck(1) and turtle.getItemCount()==2)
            local more,reason=turtle.suck(1)
            assert(not more and reason=="No items to take")
            print("loose goods ok")
            """);
        insert(24,6,"Glyph_Disk",1);
        insert(26,6,"Glyph_Disk",1);
        boot(25,6,"""
            local a,b=assert(peripheral.wrap("left")),assert(peripheral.wrap("right"))
            assert(a.getMountPath()=="disk" and b.getMountPath()=="disk2")
            assert(disk.isPresent("left") and disk.getAudioTitle("left")==nil)
            assert(select("#",disk.getAudioTitle("left"))==1 and select("#",a.getDiskLabel())==1)
            assert(not disk.isPresent("top") and disk.getID("top")==nil and disk.getAudioTitle("top")==nil)
            disk.setLabel("right","Library")
            assert(disk.getLabel("right")=="Library")
            assert(not pcall(b.setDiskLabel,123) and disk.getLabel("right")=="Library")
            b.setDiskLabel("")
            assert(disk.getLabel("right")=="" and select("#",b.getDiskLabel())==1)
            disk.setLabel("right",nil)
            assert(disk.getLabel("right")==nil)
            local f=assert(fs.open("disk2/notes","w+b"))
            local sample="A\\r\\nB\\nC\\r"
            f.write(sample) f.flush()
            assert(f.seek("set")==0 and f.readLine()=="A" and f.readLine(true)=="B\\n")
            assert(f.readLine()=="C\\r" and f.seek()==#sample and f.readLine()==nil)
            assert(f.seek("end",3)==#sample+3 and f.readAll()=="" and f.seek()==#sample+3)
            f.seek("end")
            local first=assert(fs.open("disk/temp","w"))
            first.write("pending")
            local reader=assert(fs.open("disk/temp","r"))
            assert(reader.read(3)=="pen")
            disk.eject("left")
            assert(not a.isDiskPresent() and a.getAudioTitle()==false)
            assert(select("#",a.getDiskLabel())==0 and select("#",a.getDiskID())==0)
            assert(select("#",a.getMountPath())==1 and a.getMountPath()==nil)
            local ok,why=pcall(reader.readAll)
            assert(not ok and why:find("attempt to use a closed file",1,true))
            assert(not pcall(first.flush) and not pcall(first.write,"late") and not fs.exists("temp"))
            print("old handles closed")
            assert(b.getMountPath()=="disk2" and fs.getDrive("disk2/notes")=="disk2")
            f.write("!") f.close()
            local again=assert(io.open("disk2/notes","rb"))
            assert(again:read("*a")==sample.."!") again:close()
            print("stable drives")
            local numbers=assert(io.open("data","w+"))
            numbers:write(" -.25e2  0xFF 6.02e+2 word")
            numbers:seek("set")
            local x,y,z,tail=numbers:read("*n","n","n","*l")
            assert(x==-25 and y==255 and z==602 and tail==" word")
            numbers:close()
            local read=io.lines("data","*a")
            assert(read():find("word") and read()==nil)
            print("file handles ok")
            local timer=os.startTimer(2)
            repeat local e,k=os.pullEvent()
                if e=="disk_eject" and k=="left" then print("ejected left") break end
            until e=="timer" and k==timer
            fs.makeDir("source") fs.makeDir("disk2/backups") fs.makeDir("downloads")
            for _,name in ipairs({"glass.lua","door 2.lua","beacon.lua","notes"}) do
                local f=assert(io.open("source/"..name,"w"))
                f:write("return '"..name.."'") f:close()
            end
            assert(shell.run("cp source/*.lua disk2/backups"))
            assert(#fs.list("disk2/backups")==3 and not fs.exists("disk2/backups/notes"))
            assert(shell.run("cp source/*.lua disk2/backups"))
            assert(#fs.list("disk2/backups")==3 and dofile("disk2/backups/glass.lua")=="glass.lua")
            assert(shell.run('mkdir jobs/north jobs/south "old logs"'))
            assert(fs.isDir("jobs/north") and fs.isDir("jobs/south") and fs.isDir("old logs"))
            assert(shell.run('mv "disk2/backups/door 2.lua" disk2/backups/glass.lua downloads'))
            assert(dofile("downloads/door 2.lua")=="door 2.lua" and not fs.exists("disk2/backups/glass.lua"))
            assert(shell.run("rename downloads/glass.lua panel.lua"))
            assert(shell.run("rm source/?????.lua source/beacon.lua"))
            assert(#fs.list("source")==2 and fs.exists("source/notes") and fs.exists("source/door 2.lua"))
            assert(shell.run("type downloads") and shell.run("cat panel.lua"))
            assert(shell.run("label set right Archive") and shell.run("id right") and shell.run("label get right"))
            local pane=window.create(term.current(),1,1,64,9,false)
            local parent=term.redirect(pane)
            local original=os.getComputerLabel()
            os.setComputerLabel("")
            assert(os.computerLabel()=="" and not pcall(os.setComputerLabel,false))
            assert(os.getComputerLabel()=="")
            assert(shell.run('label set "North Gate"') and os.getComputerLabel()=="North Gate")
            assert(shell.run('label set rigt "Slip"') and os.getComputerLabel()=="North Gate")
            assert(shell.run('label set right One Two') and disk.getLabel("right")=="Archive")
            assert(shell.run("label clear extra words") and os.getComputerLabel()=="North Gate")
            assert(shell.run("label clear") and os.getComputerLabel()==nil)
            os.setComputerLabel(original)
            assert(shell.complete("clr pal")[1]=="ette" and shell.complete("label set ri")[1]=="ght")
            term.clear() term.setCursorPos(1,1) term.write("Archive")
            term.setPaletteColour(colors.red,0,0,0)
            assert(shell.run("clear palette") and pane.getLine(1):sub(1,7)=="Archive" and term.getCursorPos()==8)
            local function red() return term.getPaletteColour(colors.red) end
            assert(red()==term.nativePaletteColour(colors.red))
            term.setPaletteColour(colors.red,0,0,0)
            assert(shell.run("clear screen") and red()==0 and not pane.getLine(1):find("%S"))
            term.write("Archive")
            assert(shell.run("clr all") and red()==term.nativePaletteColour(colors.red) and term.getCursorPos()==1)
            assert(not pane.getLine(1):find("%S"))
            term.redirect(parent)
            print("wildcards ok")
            assert(shell.complete("redstone pu")[1]=="lse")
            assert(shell.run("redstone probe top") and shell.run("redstone set right 12") and rs.getAnalogOutput("right")==12)
            assert(shell.run("redstone set right blue true"))
            assert(shell.run("redstone set right red true"))
            assert(rs.getBundledOutput("right")==colors.combine(colors.blue,colors.red))
            assert(shell.run("redstone set right blue false"))
            assert(rs.getBundledOutput("right")==colors.red)
            local on=false
            parallel.waitForAll(function() assert(shell.run("redstone pulse right blue 2 0.1")) end,
                function() on=colors.test(rs.getBundledOutput("right"),colors.blue) end)
            assert(on and rs.getBundledOutput("right")==colors.red and rs.getAnalogOutput("right")==12)
            assert(shell.run("redstone right 0") and not rs.getOutput("right"))
            local clock,phases=os.startTimer,{}
            os.startTimer=function(seconds)
                phases[#phases+1]={seconds,rs.getAnalogOutput("right")}
                return clock(seconds)
            end
            assert(shell.run("redstone pulse right 2 0.1"))
            os.startTimer=clock
            assert(#phases==4 and rs.getBundledOutput("right")==colors.red)
            for step,phase in ipairs(phases) do
                assert(phase[1]==0.05 and phase[2]==(step%2==1 and 15 or 0))
            end
            assert(shell.complete("redstone probe a")[1]=="ll")
            assert(shell.run("redstone set right 16") and rs.getAnalogOutput("right")==0)
            print("pulses ok")
            """);
        boot(22,17,"""
            -- exports CommandAPI commands
            -- exports FSAPI fs
            -- exports HTTPAPI http
            -- exports OSAPI os
            -- exports PeripheralAPI peripheral
            -- exports RedstoneAPI rs
            -- exports RedstoneMethods redstone
            -- exports TermAPI term
            -- exports TermMethods term.native()
            local w=assert(fs.open("mode","wb"))
            -- exports AbstractHandle w
            -- exports WriteHandle w
            w.write(19)
            w.close()
            local r=assert(fs.open("mode","rb"))
            -- exports ReadHandle r
            assert(r.read()==19)
            r.close()
            local rw=assert(fs.open("mode","r+b"))
            -- exports ReadWriteHandle rw
            rw.close()
            print("methods checked")
            -- exports Globals _G
            -- exports Colors colors
            -- exports Disk disk
            -- exports Files fs
            -- exports Gps gps
            -- exports Help help
            -- exports Web http
            -- exports IO io
            -- exports Keys keys
            -- exports Paint paintutils
            -- exports Parallel parallel
            -- exports Peripheral peripheral
            -- exports Rednet rednet
            -- exports Settings settings
            -- exports Redirect term
            -- exports Text textutils
            -- exports Vectors vector
            -- exports Window window
            -- exports System os
            -- exports Multi multishell
            -- exports Shell shell
            -- exports Codec require("cc.audio.dfpwm")
            -- exports Base64 require("cc.base64")
            -- exports Completion require("cc.completion")
            -- exports Expect require("cc.expect")
            -- exports Nft require("cc.image.nft")
            -- exports Pretty require("cc.pretty")
            -- exports Require require("cc.require")
            -- exports ShellCompletion require("cc.shell.completion")
            -- exports Strings require("cc.strings")
            assert(io.type(io.stdin)=="file" and io.type(io.stdout)=="file" and io.type(io.stderr)=="file")
            assert(fs.isDriveRoot("/") and fs.isDriveRoot("/rom/") and fs.isDriveRoot("disk"))
            assert(not fs.isDriveRoot("rom/apis") and not fs.isDriveRoot("mode"))
            assert(fs.isDriveRoot("missing")==false and select("#",fs.getDrive("rom/nonexistent"))==0)
            local scope=setmetatable({},{__index=_G})
            assert(loadfile("rom/apis/settings.lua",scope))()
            scope.set("local-only",43)
            assert(scope.get("local-only")==43 and settings.get("local-only")==nil)
            print("libraries checked")
            -- rom regular advanced runic
            for i=0,12 do assert(fs.exists("rom/programs/fun/advanced/levels/"..i..".dat")) end
            print("rom checked")
            fs.copy("rom/apis/fs.lua","backup/api.lua")
            fs.makeDir("backup/empty")
            assert(not pcall(fs.copy,"backup","backup/nested") and not fs.exists("backup/nested"))
            assert(not pcall(fs.move,"rom/apis/fs.lua","moved"))
            local big=assert(fs.open("disk/full.bin","wb"))
            big.write(("z"):rep(fs.getCapacity("disk")-500))
            big.close()
            assert(fs.getFreeSpace("disk")==500)
            assert(not pcall(fs.move,"backup","disk/partial"))
            assert(not fs.exists("disk/partial") and fs.exists("backup/api.lua") and fs.isDir("backup/empty"))
            -- The existing image fits in the last allocation. Extending it must
            -- leave all original pixels intact if the drive refuses the write.
            local original=(("e"):rep(40).."\\n"):rep(12)
            fs.writeFile("disk/old.nfp",original)
            os.queueEvent("mouse_click",1,20,14)
            for _,k in ipairs({keys.s,keys.q,keys.d}) do os.queueEvent("key",k,false) end
            -- Paint clears its surface on exit. Keep the other test results
            -- on the main Terminal while this test uses its own hidden window.
            local output=term.redirect(window.create(term.current(),1,1,51,19,false))
            assert(shell.run("paint disk/old.nfp"))
            term.redirect(output)
            local old=assert(fs.open("disk/old.nfp","r"))
            assert(old.readAll()==original)
            old.close()
            fs.delete("disk/old.nfp")
            local last=assert(fs.open("disk/end","w"))
            last.write("end")
            last.close()
            local created=fs.attributes("disk/full.bin").created
            fs.move("disk/full.bin","disk/new.bin")
            assert(fs.getFreeSpace("disk")==0 and not fs.exists("disk/full.bin"))
            assert(fs.attributes("disk/new.bin").created==created)
            fs.move("disk/new.bin","new.bin")
            assert(not fs.exists("disk/new.bin") and fs.getSize("new.bin")==124500)
            fs.copy("backup","disk/archive")
            fs.move("disk/archive","restored")
            assert(not fs.exists("disk/archive") and fs.isDir("restored/empty") and fs.exists("restored/api.lua"))
            fs.delete("new.bin")
            print("transfers checked")
            """);
        boot(26,10,"""
            -- rom internal
            local S=require("cc.internal.syntax")
            assert(S.parse_program("local x='!=' -- &&\\nerror('no execution')"))
            assert(S.parse_repl("1+2,3"))
            assert(S.inspect("local x='!=' -- &&\\nif x != 'yes' then end","t:2: bad").column==6)
            assert(S.inspect("if true print(3) end","t:1: 'then' expected near 'print'").hint:find("then"))
            local block=S.inspect("if ok then\\n  print(1)","t:2: 'end' expected")
            assert(block.code=="expected_end" and #block.spans==2)
            assert(block.spans[1].line==1 and block.spans[1].column==1)
            assert(block.spans[2].line==2 and block.spans[2].column==11)
            assert(S.inspect("return {a=4 b=8}","t:1: missing comma").code=="missing_table_comma")
            local p=require("cc.internal.syntax.parser")
            local l=require("cc.internal.syntax.lexer")
            local ctx={report=function(m) error(m.hint or m.text) end}
            local text="print([=[ok]=],0x11,4.5e-2)"
            local i=1
            assert(p.parse(ctx,function()
              local k,a,j,x=l.lex_one(ctx,text,i)
              if not k then return p.tokens.EOF,#text+1,#text+1 end
              i=j+1
              return k,a,j,x
            end,p.program))
            local E=require("cc.internal.exception")
            local ok,why=E.try(function() error("captured",0) end)
            assert(not ok and why=="captured")
            local j=require("cc.internal.json").parse('[1,2]')
            local n=require("cc.internal.snbt").parse('{n:2b}')
            assert(j[1]==1 and n.n==2)
            local tiny=require("cc.internal.tiny_require")
            assert(tiny("cc.strings").wrap("hey",8)[1]=="hey")
            local M=require("cc.internal.menu")
            local m=M.create({"Save","Run","Exit"})
            M.handle_event(m,"key",keys.right)
            assert(M.handle_event(m,"key",keys.enter)=="Run" and m.selected==2)
            assert(M.handle_event(m,"key",keys.numPadEnter)=="Run")
            assert(M.handle_event(m,"key",keys.leftCtrl)==false)
            assert(M.handle_index(m,"char","s")==1)
            assert(l.lex_one(ctx,"goto edge",1)==p.tokens.GOTO)
            for _,kind in pairs(p.symbols) do assert(kind<p.tokens.COMMENT) end
            local jump=S.inspect("goto 2","t:1: unexpected number")
            assert(jump.code=="standalone_name" and jump.column==6)
            assert(S.parse_program("goto edge ::edge:: return 3"))
            assert(S.parse_program("local goto=4 return goto"))
            assert(type(require("cc.internal.event").discard_char)=="function")
            local run=require("cc.internal.edit_runner")
            assert(run("OK","a.lua","assert(...==8)",8))
            local visits={0}
            local capture=window.create(term.current(),1,1,51,10,false)
            local back=term.redirect(capture)
            local good=run("Store","stores.lua",[=[
                local count=...
                local bins={setmetatable({items=1},{
                    __index=function() count[1]=count[1]+1 end
                })}
                for i=1,#bins do bins[i].itesm() end
            ]=],visits)
            term.redirect(back)
            local saw=false
            for i=1,10 do
                if capture.getLine(i):find("Did you mean items?",1,true) then saw=true end
            end
            assert(not good and visits[1]==1 and saw,"nested lookup hint")
            print("nested hint ok")
            print("helpers ok")
            assert(not run("Test","typo.lua","local x=5\\nprnit(x)"))
            assert(not run("Test","test.lua","if x != 3 then print(x) end"))
            assert(not shell.run("peripherlas"))
            print("diagnostics ok")
            """);
        boot(26,17,"""
            assert(#help.topics()>=114 and help.lookup("speaker")=="rom/help/speaker.md" and help.lookup("motd"))
            assert(help.lookup("operators")=="rom/help/operators.txt")
            assert(help.lookup("plate") and help.lookup("case") and help.lookup("archive"))
            assert(help.lookup("dye") and help.lookup("refit"))
            assert(help.lookup("orchard") and help.lookup("commandsapi"))
            assert(help.completeTopic("modem")[1]=="s")
            local parent=term.current()
            local pane=window.create(parent,1,1,32,7,false)
            term.redirect(pane)
            local reader=coroutine.create(function() return shell.run("help whatsnew") end)
            assert(coroutine.resume(reader))
            assert(pane.getLine(1):find("# Workshop notes",1,true))
            assert(coroutine.resume(reader,"key",keys.right))
            assert(pane.getLine(1):find("# Chat rooms",1,true))
            pane.reposition(1,1,25,5)
            assert(coroutine.resume(reader,"term_resize"))
            assert(coroutine.resume(reader,"key",keys.home))
            assert(coroutine.resume(reader,"mouse_scroll",1,5,3))
            assert(pane.getLine(1):byte()==7)
            assert(coroutine.resume(reader,"terminate"))
            assert(coroutine.status(reader)=="dead" and not pane.getLine(1):match("%S"))
            term.redirect(parent)
            assert(shell.run("help index mod") and shell.run("help modems"))
            print("handbook ok")
            """);
        var guide=node(26,17);
        test.when(()->guide.screen().contains("1/2") && guide.screen().contains("north gate"),330,()->{
            check(guide.screen().contains("1/2") && guide.screen().contains("north gate"),
                "first modem help page shows both radio programs / "+report(guide));
            guide.event("key","262","false");
            test.when(()->guide.screen().contains("2/2"),45,()->{
                check(guide.screen().contains("128 KiB"),"second modem help page shows packet limit");
                guide.event("key","263","false");
                test.when(()->guide.screen().contains("1/2"),45,()->{
                    check(guide.screen().contains("north gate"),"Left returns to both radio programs after the handbook controls test");
                    guide.event("key","81","false");
                    guide.event("char","q");
                });
            });
        });
        // Setting a fluid leaves any terrain in its cell intact. This probe needs just the source.
        var over=Blocks.type(world,x+17,y+1,z+17);
        test.place(x+17,y+1,z+17,"air",Direction.UP);
        check(Fluids.set(world,x+17,y+1,z+17,"Water_Source",1) &&
            Fluids.isSource(Fluids.fluid(world,x+17,y+1,z+17)) && Blocks.type(world,x+17,y+1,z+17)==BlockType.EMPTY,
            "place Water above Runic Terminal / previously "+(over==null?"unloaded":over.getId()));
        boot(17,17,"""
            local x,y,z=commands.getBlockPosition()
            assert(term.isColor() and multishell and #commands.list()>=4)
            local dim=commands.getDimension()
            assert(commands.getBlockInfo(x,y,z,dim).name=="Glyph_Runic_Terminal")
            local fields=commands.getBlockInfos(x,y,z,x+1,y,z)
            assert(#fields==2 and fields[2].name=="Glyph_Rune_Relay")
            assert(fields[2].state.facing=="south" and fields[2].tags[fields[2].material])
            local back=commands.getBlockInfos(x+1,y,z,x,y,z,dim)
            assert(#back==2 and back[1].name==fields[1].name and back[2].name==fields[2].name)
            assert(not pcall(commands.getBlockInfo,0/0,y,z))
            assert(not pcall(commands.getBlockInfos,x,y,z,math.huge,y,z))
            assert(not pcall(commands.getBlockInfo,x,y,z,false))
            assert(not pcall(commands.getBlockInfos,x,y,z,x,y,z,7))
            print("corners ok")
            local water=commands.getBlockInfo(x,y+1,z,dim)
            assert(water.name=="Water" and water.state.level==0 and water.fluid and water.fluid.source and water.tags.Fluid,
                textutils.serialize(water,{compact=true}))
            local column=commands.getBlockInfos(x,y,z,x,y+1,z)
            assert(column[1].name=="Glyph_Runic_Terminal" and not column[1].fluid)
            assert(column[2].fluid.variant=="Water_Source")
            local present,names=commands.exec("testforblock ~ ~1 ~ Water")
            assert(present and names[1]=="Water")
            print("source read")
            local large=commands.getBlockInfos(x-15,y,z-15,x,y,z)
            assert(#large==256 and large[256].name==fields[1].name and large[256].state.rotation==fields[1].state.rotation)
            assert(not pcall(commands.getBlockInfos,0,0,0,16,16,16))
            local find=commands.getEntities
            local nearby=find("@e[distance=..4,sort=nearest,limit=2]")
            assert(type(nearby)=="table" and #nearby<=2)
            for _,e in ipairs(nearby) do
                assert(e.name:match("^hytale:") and e.displayName~="" and type(e.tags)=="table" and #e.Pos==3)
            end
            assert(next(find("@a[name=NoSuchPlayer]"))==nil)
            assert(not pcall(find,"@e[distance=5..1]") and not pcall(find,"@p[limit=0]"))
            local ok,output,count=commands.getblock("~","~","~")
            assert(ok and output[1]=="Glyph_Runic_Terminal" and count==1)
            local task=commands.async.dimension()
            local _,id,worked,success,log,n=os.pullEvent("task_complete")
            assert(id==task and worked and success and log[1]==dim and n==1)
            local forbidden,msg,affected=commands.exec("not-enabled")
            assert(not forbidden and msg[1]=="Command not permitted" and affected==nil)
            assert(shell.run("exec testforblock ~1 ~ ~ Glyph_Rune_Relay"))
            print("runic ok")
            local port=assert(peripheral.find("command"))
            -- exports CommandBlockPeripheral port
            port.setCommand("not-enabled")
            assert(not port.runCommand())
            port.setCommand("testforblock ~-1 ~ ~ Glyph_Runic_Terminal")
            assert(port.getCommand():find("testforblock") and port.runCommand())
            print("relay ok")
            """);
        boot(18,21,"""
            local function key(k) os.queueEvent("key",k,false) end
            key(keys.down) key(keys.p) key(keys.p) key(keys.q)
            assert(shell.run("worm"))
            key(keys.s) key(keys.numPadEnter) key(keys.w) key(keys.q)
            assert(shell.run("worm classic"))
            os.queueEvent("mouse_click",1,35,3)
            key(keys.space)
            assert(shell.run("redirection 1"))
            assert(fs.exists(".arcade/redirection"))
            local cmds={"west","punch tree","craft planks","east","take stone","take stone",
                "craft sword","craft pickaxe","north","mine coal with pickaxe","craft lamp",
                "save","restart","load","south","east","mine copper","south","mine sunstone",
                "west","craft coil","north","north","east","fight moth","take lens","east","repair relay","quit"}
            for _,line in ipairs(cmds) do os.queueEvent("line",line) end
            assert(shell.run("adventure"))
            print("games ok")
            """);
        var web=new GlyphWebFixture();
        boot(19,21,"""
            local base="@origin"
            local function milestone(name)
                local file=assert(fs.open("network.test","a"))
                file.writeLine(name)
                file.close()
            end
            assert(http.checkURL(base) and not http.checkURL("https://denied.invalid/"))
            do
                local alias=base:gsub("127%.0%.0%.1","localhost")
                assert(http.checkURL(alias) and not http.checkURL("http://localhost/"))
                local r=assert(http.get(alias.."/redirect"))
                assert(r.readAll()=="workshop") r.close()
                local ws=assert(http.websocket(alias:gsub("http:","ws:").."/echo"))
                ws.send("resolved") assert(ws.receive(2)=="resolved") ws.close()
                milestone("address port ok")
                for _,ip in ipairs({"0.0.0.0","[::]","127.0.0.1","[::1]","172.17.0.1","192.168.1.114",
                        "10.0.0.1","[::ffff:c0a8:172]","[2002:7f00:1::]","224.0.0.1","[ff02::1]",
                        "100.64.0.0","100.127.255.255","[64:ff9b::c0a8:101]","[64:ff9b:1::c0a8:101]",
                        "100.100.100.200","192.0.0.192","169.254.169.254","[fd00::1]","[fe80::1]"}) do
                    local yes,why=http.checkURL("http://"..ip.."/")
                    assert(yes==false and why=="Domain not permitted",ip.." "..tostring(why))
                end
                milestone("private addresses ok")
                for _,ip in ipairs({"100.63.255.255","100.128.0.0","[::ffff:104.20.23.154]",
                        "[2002:6814:179a::]","[2606:4700::1111]"}) do
                    local url="http://"..ip.."/"
                    assert(http.checkURLAsync(url))
                    local _,which,yes,why=os.pullEvent("http_check")
                    assert(which==url and yes==true and why==nil,ip.." "..tostring(why))
                end
                milestone("public addresses ok")
            end
            assert(http.checkURLAsync(base))
            local _,url,ok=os.pullEvent("http_check")
            assert(url==base and ok)
            local denied,reason=http.get("https://denied.invalid/")
            assert(not denied and reason=="Domain not permitted")
            local response=assert(http.get(base.."/redirect",{["X-Glyph"]="checked"}))
            -- exports HttpResponseHandle response
            assert(response.getResponseCode()==200 and response.getResponseHeaders()["X-Glyph"]=="checked")
            assert(response.readAll()=="workshop")
            response.close()
            local bad,err,body=http.get(base.."/gone")
            assert(not bad and err=="Not Found" and body.getResponseCode()==404 and body.readAll()=="workshop")
            body.close()
            assert(not http.get(base.."/outside"))
            local invalid,why=http.checkURLAsync("nowhere")
            assert(not invalid and why=="Must specify http or https")
            assert(not pcall(http.get,{url=base,body="x"}) and not pcall(http.post,{url=base}))
            assert(not pcall(http.get,{url=base,method="CONNECT"}) and not pcall(http.get,{url=base,method="X2"}))
            assert(not pcall(http.get,{url=base,timeout=-1}) and not pcall(http.get,{url=base,timeout=61}))
            local slow,wait=http.get{url=base.."/slow",timeout=0.1}
            assert(not slow and wait=="Timed out",wait)
            local function expect(path,method,redirect,code,value)
                local r=assert(http.get{url=base..path,method=method,redirect=redirect,timeout=0})
                assert(r.getResponseCode()==code and r.readAll()==value)
                r.close()
            end
            expect("/redirect","GET",false,302,"workshop")
            expect("/stay","GET",true,302,"workshop")
            expect("/method","glYPH_work-shop",true,200,"GLYPH_WORK-SHOP")
            expect("/return","POST",true,200,"POST")
            expect("/see","POST",true,200,"GET")
            local zip=assert(http.get(base.."/compressed"))
            local code,label=zip.getResponseCode()
            assert(code==219 and label=="Glyph ready" and zip.getResponseHeaders()["X-Ink"]=="ruby,lime")
            assert(zip.readAll()=="a page of ink")
            zip.close()
            local large=assert(http.get(base.."/large",nil,true))
            assert(large.read()==0 and large.read()==255 and large.seek("end",-2)==16777214)
            assert(large.read()==127 and large.read()==255 and not large.read())
            assert(large.seek("set",0)==0 and #large.readAll()==16777216)
            large.close()
            local over,message=http.get(base.."/overflow")
            assert(not over and message=="Response is too large",message)
            local data=string.char(255):rep(4193792)
            local big=assert(http.post(base.."/post",data,nil,true))
            assert(big.readAll()==data)
            big.close()
            local over,why=http.post(base.."/post",data..("a"):rep(512))
            assert(not over and why=="Request body is too large",why)
            local over,why=http.post(base.."/post",data..("x"):rep(513))
            assert(not over and why=="Request body is too large",why)
            data=nil
            milestone("limits ok")
            local post=assert(http.post({url=base.."/post",body=string.char(0,129,255),binary=true}))
            assert(post.read()==0 and post.read()==129 and post.read()==255 and not post.read())
            post.close()
            assert(http.request(base.."/bytes",nil,nil,true))
            local _,where,data=os.pullEvent("http_success")
            assert(where==base.."/bytes" and data.seek("set",3)==3 and data.read()==255)
            data.close()
            milestone("web ok")
            local endpoint=base:gsub("http:","ws:").."/echo"
            local socket=assert(http.websocket(endpoint))
            -- exports WebsocketHandle socket
            local headers=socket.getResponseHeaders()
            assert(headers.Upgrade:lower()=="websocket" and headers.Connection:lower()=="upgrade")
            assert(headers["X-Workshop"]=="red, blue" and headers["Set-Cookie"]==nil)
            milestone("headers ok")
            socket.send("origin")
            assert(socket.receive(3)=="absent")
            socket.send("Workshop")
            local text,binary=socket.receive(3)
            assert(text=="Workshop" and not binary)
            socket.send(string.char(127,0,255),true)
            text,binary=socket.receive(3)
            assert(text==string.char(127,0,255) and binary)
            socket.send(string.char(255))
            text,binary=socket.receive(3)
            assert(text==string.char(239,191,189) and not binary)
            socket.send(344)
            assert(socket.receive(3)=="344")
            local value,why=socket.receive(0.1)
            assert(value==nil and why=="Timed out")
            local packet=string.char(0,128,255,1):rep(32768)
            assert(not pcall(socket.send,packet.."!",true))
            socket.send(packet,true)
            text,binary=socket.receive(3)
            assert(text==packet and binary)
            local other={}
            for i=1,3 do other[i]=assert(http.websocket{url=endpoint,timeout=0}) end
            local ok,why=pcall(http.websocket,endpoint)
            assert(not ok and why:find("Too many websockets already open",1,true))
            for i=1,17 do assert(http.request{url=base.."/batch/"..i,timeout=8}) end
            local seen={}
            for i=1,17 do
                local name,url,reply=os.pullEvent()
                assert(name=="http_success" and not seen[url] and reply.readAll()=="",tostring(reply))
                seen[url]=true
                reply.close()
            end
            for i=1,17 do assert(seen[base.."/batch/"..i]) end
            milestone("queue ok")
            other[1].send("finish")
            local value,why=other[1].receive(3)
            assert(value==nil and why=="Workshop closed",why)
            local function closed(reason,status)
                local _,url,message,code=os.pullEvent("websocket_closed")
                assert(url==endpoint and message==reason and code==status,tostring(message).."/"..tostring(code))
            end
            other[2].send("too long")
            closed("Received a too-large message",nil)
            assert(not pcall(other[2].send,"late"))
            other[3].send("cut")
            closed("Connection closed",nil)
            socket.close()
            socket.close()
            closed(nil,1000)
            assert(not pcall(socket.send,"late"))
            local quiet=assert(http.websocket(endpoint))
            quiet.send("quiet")
            assert(quiet.receive(3)=="quiet")
            quiet.close()
            closed(nil,1006)
            milestone("closes ok")
            assert(fs.exists("rom/apis/http/http.lua"))
            milestone("socket ok")
            settings.set("pastebin.url",base.."/notes")
            assert(shell.execute("wget",base.."/hello","web.txt"))
            assert(not pcall(shell.execute,"wget",base.."/bytes","web.txt"))
            assert(shell.execute("pastebin","put","web.txt"))
            assert(shell.execute("pastebin","get","page42","page.lua"))
            assert(shell.execute("page.lua","61") and webValue==61)
            assert(shell.execute("wget","run",base.."/notes/page42","77") and webValue==77)
            assert(shell.execute("pastebin","run","page42","41") and webValue==41)
            print("transfer commands ok")
            """.replace("@origin",web.origin));
        boot(3,7,"""
            local mask=colors.combine(colors.white,colors.black)
            rs.setBundledOutput("right",mask)
            assert(rs.getBundledOutput("right")==mask and rs.getBundledOutput("left")==0)
            repeat os.pullEvent("redstone") until rs.testBundledInput("right",colors.red)
            assert(not rs.getInput("right"))
            rs.setBundledOutput("right",colors.lime)
            print("reply ok")
            """);
        boot(7,7,"""
            while rs.getBundledInput("left")==0 do os.pullEvent("redstone") end
            assert(rs.getBundledInput("left")==32769)
            assert(rs.getBundledInput("right")==0 and rs.getAnalogInput("left")==0)
            rs.setBundledOutput("left",colors.red)
            repeat os.pullEvent("redstone") until rs.testBundledInput("left",colors.lime)
            assert(rs.getBundledInput("left")==colors.combine(colors.red,colors.lime))
            rs.setBundledOutput("left",0)
            print("bundle ok")
            """);
        node(26,21).save(world,"startup/20-check.lua","assert(order=='a.b') print('boot order ok')");
        node(26,21).save(world,"startup/10-start.lua","_G.order=order..'b'");
        node(26,21).save(world,"startup/.first.lua","_G.order=order..'.'");
        boot(26,21,"""
            _G.order="a"
            do
                for _,fn in ipairs({os.startTimer,os.setAlarm,os.cancelTimer,os.cancelAlarm}) do
                    assert(not pcall(fn,"5") and not pcall(fn,0/0) and not pcall(fn,math.huge))
                end
                assert(not pcall(os.setAlarm,-0.01) and not pcall(os.setAlarm,24))
                local start=os.clock()
                assert(math.abs(start*20-math.floor(start*20+.5))<.00001)
                local epoch=os.epoch()
                local target=(os.time()+.02)%24
                local first=os.startTimer(.5)
                local bell=os.setAlarm(target)
                assert(first==0 and bell==first)
                os.cancelTimer(first)
                local second=os.startTimer(.6)
                local silent=os.setAlarm(target)
                assert(second==1 and silent==second)
                os.cancelAlarm(silent)
                local timeout=os.startTimer(6)
                local heard,elapsed=false,false
                repeat
                    local event,num=os.pullEvent()
                    if event=="alarm" then assert(num==bell and not heard) heard=true end
                    if event=="timer" then assert(num==second and not elapsed) elapsed=true end
                until heard and elapsed
                os.cancelTimer(timeout)
                assert(os.clock()-start>=.55 and os.epoch()-epoch>=71999)
                print("alarm ok")
                for i=1,32 do
                    local deadline=os.startTimer(.1)
                    local first=os.startTimer(0)
                    local _,id=os.pullEvent("timer")
                    assert(id==first,"timer order "..i.." got "..id.." expected "..first)
                    -- Make the world service several requests during the same
                    -- Lua turn before the losing timeout can be cancelled.
                    if i==1 then for j=1,5 do assert(fs.exists("startup.lua")) end end
                    os.cancelTimer(deadline)
                end
                print("timers ok")
            end
            local paths=fs.complete("start","",{include_files=false})
            assert(#paths==2)
            assert(#fs.complete("start","",{include_files=false,include_dirs=false})==1)
            assert(#fs.complete("startup/","",{include_hidden=false})==2)
            local suggestions=fs.complete("","startup",{include_hidden=false})
            assert(#suggestions==4 and suggestions[1]=="." and suggestions[2]=="..")
            assert(fs.complete("","startup",true,false)[1]=="../")
            assert(fs.complete(".","startup",true,false)[1]=="./")
            assert(#fs.complete("..","startup",true,false)==0)
            assert(not pcall(fs.complete,"","",{include_hidden="yes"}))
            local v={99}
            settings.set('temp', v)
            v[1]=55
            local q=settings.get('temp')
            q[1]=66
            assert(settings.get('temp')[1]==99)
            local pane=window.create(term.current(),1,1,74,21,false)
            local parent=term.redirect(pane)
            for _,line in ipairs({
                "function price() return cost+5 end","price()","cost=37","exit",
                "_G.answer=price()","prcie()","exit()"
            }) do os.queueEvent("line",line) end
            assert(shell.run("lua"))
            term.redirect(parent)
            local transcript={}
            for n=1,21 do transcript[n]=pane.getLine(n) end
            local text=table.concat(transcript)
            assert(answer==42 and text:find("lua[1]:1:",1,true))
            assert(text:find("1 | function price() return cost+5 end",1,true))
            assert(text:find("Did you mean price?",1,true))
            print("prompt ok")
            local t=textutils
            local rows=t.unserialize("{name='test', [8]=true, 1,2; 3, ['end'] = false, }")
            assert(rows.name=='test' and rows[8] and rows[3]==3 and not rows['end'])
            assert(not t.unserialize("{fn = function() end}") and not t.unserialize("return 3"))
            local compact=t.serialise(rows,{compact=true})
            assert(not compact:find("\\n") and t.unserialize(compact).name=="test")
            local special=t.unserialize(t.serialize({math.huge, -math.huge, 0/0, string.char(0,10,200)}))
            assert(special[1]==math.huge and special[2]==-math.huge and special[3]~=special[3] and #special[4]==3)
            local a={x=4}
            local packet={a,a}
            assert(not pcall(t.serialize,packet) and not pcall(t.serializeJSON,packet))
            assert(t.unserialize(t.serialize(packet,{allow_repetitions=true}))[2].x==4)
            assert(t.unserializeJSON(t.serializeJSON(packet,{allow_repetitions=true}))[1].x==4)
            a.self=a
            assert(not pcall(t.serialize,packet,{allow_repetitions=true}))
            assert(not pcall(t.serializeJSON,packet,{allow_repetitions=true}))
            assert(t.serializeJSON({a="a",23})=='{"a":"a"}' and t.serializeJSON({[2]=3})=="[null,3]")
            assert(t.serializeJSON(string.char(254))=='"\\\\u00FE"')
            assert(t.serializeJSON(utf8.char(128578),{unicode_strings=true})=='"\\\\uD83D\\\\uDE42"')
            local tag=assert(t.unserializeJSON("{items:[I;3,6],name:'note',size:5b,x:-0.5f,kind:quarry}",{nbt_style=true}))
            assert(tag.items[2]==6 and tag.size==5 and tag.x==-.5 and tag.kind=="quarry")
            local typed=assert(t.unserializeJSON("{bytes:[B;1,2,],mask:0b10_01,byte:240Ub}",{nbt_style=true}))
            assert(typed.bytes[2]==2 and typed.mask==9 and typed.byte==-16)
            assert(t.unserializeJSON("0123")==nil)
            assert(t.serializeJSON({red=1},{nbt_style=true})=="{red:1}")
            assert(t.complete("thing.p",{thing={place=function() end}})[1]=="lace(")
            local w=window.create(term.current(),1,1,16,3,false)
            local old=term.redirect(w)
            t.tabulate(colors.red,{"one","two"},{"a","b"})
            local row,fg=w.getLine(1)
            assert(row:sub(1,7)=="one two" and fg:sub(1,1)=="e")
            local pager=coroutine.create(function()
                t.pagedTabulate({},{"next"})
                assert(w.getLine(2):sub(1,4)=="next")
                t.pagedTabulate({"first column","second row"})
                return "finished"
            end)
            local ok=coroutine.resume(pager)
            assert(ok and coroutine.status(pager)=="suspended" and w.getLine(3):find("Press a key"))
            local resumed,result=coroutine.resume(pager,"key",keys.space,false)
            assert(resumed and result=="finished")
            assert(t.pagedPrint("tail",1)==1)
            term.redirect(old)
            print("text ok")
            local now=os.date("!*t",0)
            assert(now.year==1970 and now.month==1 and now.day==1 and now.hour==0 and now.wday==5)
            assert(os.date("!%F %T",951782400)=="2000-02-29 00:00:00")
            assert(os.time(os.date("*t",1700000000))==1700000000)
            assert(_HOST=="Infinite Glyph "..os.glyphVersion() and os.glyphVersion():match("^%d+%.%d+%.%d+") and os.version()=="CraftOS 1.9")
            do
                local screen=window.create(term.current(),1,1,60,5,false)
                local parent=term.redirect(screen)
                assert(shell.run("about") and screen.getLine(1):find(os.version().." on ".._HOST,1,true))
                assert(screen.getLine(2):find(os.glyphVersion(),1,true) and term.getTextColor()==colors.white)
                term.redirect(parent)
            end
            assert(os.day()>=1 and os.day()==math.floor(os.epoch()/86400000))
            local cycle={} cycle.self=cycle
            os.queueEvent("copy",cycle,cycle) cycle.later=true
            local _,a,b=os.pullEvent("copy")
            assert(a~=cycle and a.self==a and not a.later and a~=b and b.self==b)
            assert(os.difftime(20,12)==8 and not pcall(os.epoch,"not-a-clock"))
            local d=require("cc.audio.dfpwm")
            local test=string.rep(string.char(170),256)
            local decode=d.make_decoder()
            local all=d.decode(test)
            local first,second=decode(test:sub(1,80)),decode(test:sub(81))
            assert(#first==640 and #second==1408 and #d.encode(all)==256)
            for i,n in ipairs(second) do assert(n==all[i+640]) end
            print("calendar ok")
            """);
        insert(16,23,"Ingredient_Stick",1);
        boot(16,23,"""
            local quick=turtle.getItemDetail()
            local info=turtle.getItemDetail(nil,true)
            assert(quick.tags==nil and quick.maxCount==nil and info.maxCount>=1)
            assert(info.name==quick.name and quick.count==1 and info.tags.Fuel and turtle.getFuelValue(1)==53)
            assert(not pcall(turtle.getItemDetail,1,"bad"))
            assert(turtle.refuel(0) and turtle.getItemCount()==1)
            assert(shell.run("refuel all") and turtle.getFuelLevel()==53)
            assert(shell.run("dance 4") and turtle.getFuelLevel()==53)
            assert(shell.run("excavate 2 1") and turtle.getFuelLevel()==47)
            print("quarry returned")
            """);
        boot(24,21,"""
            assert(multishell.getCurrent()==1 and multishell.getFocus()==1)
            local peer=assert(fs.open("agent.lua","w"))
            peer.write([[
              assert(multishell.getCurrent()==2 and argValue==13)
              multishell.setTitle(2,"Assistant")
              local _,p=os.pullEvent("go")
              print("in the second tab")
              os.queueEvent("answer",p*2)
              os.pullEvent("finish")
            ]]) peer.close()
            local t=multishell.launch({argValue=13},"agent.lua")
            assert(t==2 and multishell.getCount()==2)
            os.queueEvent("go",21)
            local _,v=os.pullEvent("answer")
            assert(v==42 and multishell.getTitle(2)=="Assistant")
            assert(multishell.setFocus(2))
            sleep(.4)
            shell.switchTab(1)
            os.queueEvent("finish")
            sleep(.2)
            assert(multishell.getCount()==1 and multishell.getFocus()==1)
            fs.writeFile("brief.lua","_G.greeting=arg[1]..arg[2] shell.setDir('rom')")
            local screen,folder=term.current(),shell.dir()
            assert(shell.openTab("brief","hi there") and greeting=="hithere")
            assert(term.current()==screen and shell.dir()==folder)
            sleep(.1)
            assert(multishell.getCount()==1)
            local seen=0
            local function count() local _,v=os.pullEvent("fanout") seen=seen+v end
            os.queueEvent("fanout",3)
            parallel.waitForAll(count,count)
            assert(seen==6)
            local called,after=0
            parallel.waitForAll(function(spawn)
                after=spawn
                for i=1,3 do spawn(function(k)
                    local name=coroutine.yield("fanout_again")
                    assert(name=="fanout_again" and fs.exists("startup.lua"))
                    called=called+k
                end,i) end
                os.queueEvent("fanout_again")
            end)
            assert(called==6 and not pcall(after,count))
            local wrapped=coroutine.wrap(function()
                assert(fs.exists("startup.lua"))
                local key=coroutine.yield("pause")
                return key,os.getComputerID()
            end)
            assert(wrapped()=="pause")
            local key,serial=wrapped("continue")
            assert(key=="continue" and serial==os.getComputerID())
            print("tabs ok")
            """);
        for (int i=0;i<4;i++) {
            station(i).save(world,"startup.lua","shell.run('gps host')");
            station(i).boot(world,null);
        }
        station(4).save(world,"startup.lua","""
            local modem=peripheral.wrap("front")
            local x,y,z=modem.getPosition()
            local sx,sy,sz=gps.locateLocal()
            assert(x==sx and y==sy and z==sz+1 and not modem.isOpen(gps.CHANNEL_GPS))
            local a,b,c=gps.locate(3,true)
            assert(a==x and b==y and c==z and not modem.isOpen(gps.CHANNEL_GPS))
            modem.open(gps.CHANNEL_GPS)
            assert(gps.locate()==x and modem.isOpen(gps.CHANNEL_GPS))
            modem.close(gps.CHANNEL_GPS)
            -- For a distant receiver, both mirror points are within .02 of the
            -- last range. Verify the fourth beacon resolves the correct side.
            local points={{0,0,0},{16,0,0},{0,0,16},{0,16,0}}
            local n,height
            local virtual={isOpen=function() return true end,isWireless=function() return true end,
                transmit=function() n=-1 end}
            local env=setmetatable({
                peripheral={getNames=function() return {"top"} end,getType=function() return "modem" end,
                    wrap=function() return virtual end},
                os={startTimer=function() return 1 end,cancelTimer=function() end,pullEvent=function()
                    -- Neither unrelated traffic nor an oversized payload is a
                    -- beacon, even at zero distance on the correct Radio.
                    if n==-1 then n=0 return "modem_message","top",65534,867,{1,2,3},0 end
                    if n==0 then n=1 return "modem_message","top",65534,65534,{1,2,3,4},0 end
                    local p=points[n]
                    if not p then return "timer",1 end
                    n=n+1
                    local r=math.sqrt((8673.12-p[1])^2+(height-p[2])^2+(9225.05-p[3])^2)
                    return "modem_message","top",65534,65534,p,r
                end}
            },{__index=_G})
            local virtualGPS=assert(loadfile("rom/apis/gps.lua","t",env))()
            for _,side in ipairs({2,-2}) do
                height=side
                local px,py,pz=virtualGPS.locate()
                assert(py==side and math.abs(px-8673.12)<.001 and math.abs(pz-9225.05)<.001)
            end
            -- Without the fourth beacon, two mirror solutions remain.
            table.remove(points)
            local log={}
            env.print=function(line) log[#log+1]=line end
            assert(virtualGPS.locate(1,true)==nil)
            assert(log[#log-1]=="Ambiguous position" and log[#log]:find("Could be ",1,true))
            print("signed height")
            print("fixed twice")
            """);
        test.when(()->java.util.stream.IntStream.range(0,4).allMatch(i->station(i).screen().contains("GPS host")),170,()->{
            check(java.util.stream.IntStream.range(0,4).allMatch(i->station(i).screen().contains("GPS host")),
                "four GPS host channels open before first query");
            station(4).boot(world,null);
        });
        boot(20,21,"""
            assert(fs.getDrive("/rom")=="rom" and fs.isReadOnly("rom"))
            assert(fs.getCapacity("rom")==nil and fs.getFreeSpace("rom")==0)
            assert(not fs.open("rom/programs/list.lua","w") and not pcall(fs.delete,"rom"))
            assert(fs.attributes("rom/apis/fs.lua").isReadOnly)
            assert(shell.resolveProgram("ls")=="rom/programs/list.lua")
            assert(help.lookup("rednet")=="rom/help/rednet.txt")
            assert(shell.run("help monitor"))
            local f=assert(fs.open("data.bin","w+b"))
            f.write(255) f.write(0) f.seek("set") assert(f.read()==255 and f.read()==0) f.close()
            local a=fs.attributes("data.bin")
            assert(a.created>0 and a.modified>=a.created and a.size==2)
            local save=assert(fs.open("startup.lua","w"))
            save.write("assert(fs.attributes('data.bin').created=="..a.created..") print('dates restored')")
            save.close()
            print("files ok")
            """);
        boot(21,21,"""
            local str=require("cc.strings")
            assert(str==require("cc.strings") and str.ensure_width("Glyph",7)=="Glyph  ")
            assert(str.split("a.b.c",".",true,2)[2]=="b.c")
            assert(#str.wrap("abc def",3)==2)
            local b=require("cc.base64")
            assert(b.encode("terminal")=="dGVybWluYWw=" and b.decode("/wA=")==string.char(255,0))
            local e=require("cc.expect")
            assert(e(1,"a","string")=="a" and e.field({a=5},"a","number")==5 and not pcall(e.range,3,0,2))
            local p=require("cc.pretty")
            local d=p.group(p.text("A")..p.space_line..p.text("B"))
            assert(p.render(d,20)=="A B" and p.render(d,2)=="A"..string.char(10).."B")
            local function job(heading,...) end
            assert(p.render(p.pretty(job,{function_args=true})):find("(heading, ...)",1,true))
            assert(p.render(p.pretty(job,{function_source=true})):find("startup.lua",1,true))
            assert(p.render(p.pretty({["and"]=true}))=='{ ["and"] = true }')
            local invalid,why=b.decode("abc=".."!")
            assert(invalid==nil and why=="input is not valid base64")
            print("modules ok")
            """);
        boot(22,21,"""
            local n=require("cc.image.nft")
            local w=window.create(term.current(),1,1,3,1,false)
            n.draw(n.parse(string.char(30).."e"..string.char(31).."0abc"),1,1,w)
            local a,b,c=w.getLine(1)
            assert(a=="abc" and b=="000" and c=="eee")
            local old=term.redirect(w)
            paintutils.drawFilledBox(2,1,3,1,colors.blue)
            term.redirect(old)
            local line,fg,bg=w.getLine(1)
            assert(line=="a  " and fg=="0bb" and bg=="ebb")
            local picture=n.parse("abc")
            assert(picture[1].text=="abc" and picture[1].foreground=="000" and picture[1].background=="fff")
            local complete=require("cc.shell.completion")
            local fn=complete.build({complete.choice,{"red","blue"},true},complete.side)
            assert(fn(shell,1,"b",{})[1]=="lue " and fn(shell,2,"lef",{})[1]=="t")
            assert(shell.execute("set","test.mode","false") and settings.get("test.mode")==false)
            assert(settings.getDetails("list.show_hidden").default==false)
            assert(settings.getDetails("edit.default_extension").default=="lua")
            assert(settings.getDetails("paint.default_extension").default=="nfp")
            settings.set("bios.strict_globals",true)
            fs.writeFile("guard.lua","newName=1")
            fs.writeFile("local.lua","local n=41 _G.total=n+1")
            assert(not os.run({},"guard.lua") and not shell.run("guard"))
            assert(shell.run("local") and total==42)
            settings.unset("bios.strict_globals")
            assert(shell.run("guard"))
            settings.define("test.mode",{type="boolean",default=true})
            assert(settings.getDetails("test.mode").changed and not pcall(settings.set,"test.mode",4))
            local key="test.reset"
            assert(select("#",settings.get(key))==1)
            settings.define(key)
            assert(not settings.getDetails(key).changed)
            settings.define(key,{type="boolean",default=false})
            -- Skip events from previous commands on this Terminal.
            os.queueEvent("begin_reset") os.pullEvent("begin_reset")
            settings.set(key,true)
            settings.set(key,true)
            settings.unset(key)
            os.queueEvent("end_reset")
            local first=table.pack(os.pullEvent())
            local last=table.pack(os.pullEvent())
            assert(first.n==4 and first[1]=="setting_changed" and first[2]==key and first[3]==true and first[4]==false)
            assert(last.n==4 and last[1]=="setting_changed" and last[2]==key and last[3]==nil and last[4]==true)
            assert(os.pullEvent()=="end_reset" and settings.get(key)==false)
            settings.define(key,{type="table",default={n=0}})
            local def=settings.getDetails(key)
            assert(def.value==def.default)
            def.value.n=1
            assert(settings.get(key).n==0)
            local x={n=2}
            assert(not pcall(settings.set,key,{x,x}))
            settings.set(key,x)
            x.n=3
            assert(settings.get(key).n==2)
            settings.getDetails(key).value.n=4
            assert(settings.get(key).n==4)
            settings.unset(key) settings.undefine(key)
            assert(shell.execute("set",key,"{3}","ignored") and settings.get(key)=="{3}")
            assert(shell.execute("set",key,"nil") and settings.get(key)==nil)
            fs.writeFile("mixed.settings","{x=7, skip=(function() _G.ran=true return {} end)(), msg='gate'}")
            assert(settings.load("mixed.settings") and settings.get("x")==7 and settings.get("msg")=="gate")
            assert(not _G.ran and not settings.get("skip") and not pcall(settings.set,"x",nil))
            print("image ok")
            """);
        boot(23,21,"""
            local make=require("cc.require").make
            local env=setmetatable({v=7},{__index=_G})
            env.require,env.package=make(env,"lib")
            local f=assert(fs.open("lib/example.lua","w")) f.write("return v * 6") f.close()
            assert(env.require("example")==42 and env.package.loaded.example==42)
            env.package.preload.loop=function() return env.require("loop") end
            assert(not pcall(env.require,"loop"))
            local prog=assert(fs.open("say.lua","w")) prog.write("assert(arg[1]=='two words' and not arg[2])") prog.close()
            assert(shell.execute("say","two words"))
            assert(shell.run('say "two words"'))
            -- Only ROM is immutable. New files and renamed folders must appear
            -- on the next keypress, even when the ROM command was used first.
            assert(shell.resolveProgram("hello")=="rom/programs/fun/hello.lua")
            fs.writeFile("hello.lua","return 7")
            assert(shell.resolveProgram("hello")=="hello.lua")
            fs.delete("hello.lua")
            assert(shell.resolveProgram("hello")=="rom/programs/fun/hello.lua")
            fs.makeDir("bay")
            fs.writeFile("bay.lua","return 1")
            assert(table.concat(fs.complete("ba","",true,false),";")=="y/;y.lua")
            assert(shell.resolveProgram("bay")=="bay.lua")
            fs.move("bay","yard")
            assert(table.concat(fs.complete("ba","",true,false))=="y.lua")
            assert(table.concat(fs.complete("ya","",true,false))=="rd/")
            assert(#fs.complete("bay/","",true,false)==0)
            local child=setmetatable({},{__index=shell})
            local old,folder,seen=shell.dir()
            child.execute=function()error("recursive launch",0)end
            child.setDir=function(path)folder=path end
            child.setAlias=function(k,v)seen=k.."="..v end
            assert(os.run({shell=child},"rom/programs/cd.lua","lib") and folder=="lib" and shell.dir()==old)
            assert(os.run({shell=child},"rom/programs/alias.lua","gate","say") and seen=="gate=say" and shell.aliases().gate==nil)
            print("import ok")
            """);
        boot(23,13,"""
            local m=assert(peripheral.wrap("right"))
            local w,h=m.getSize()
            assert(w==18 and h==5 and not m.getFineGrid())
            for _,out in ipairs({term.native(),m}) do
                local oldX,oldY=out.getCursorPos()
                local fg,bg=out.getTextColor(),out.getBackgroundColor()
                local r,g,b=out.getPaletteColor(4)
                out.setCursorPos(4294967298,-4294967293)
                local x,y=out.getCursorPos()
                assert(x==2 and y==3)
                out.setCursorPos(2147483647,1) out.write("x")
                assert(out.getCursorPos()==-2147483648)
                out.setCursorPos(oldX,oldY)
                out.setTextColour(4294967300)
                out.setBackgroundColor(4294967304)
                assert(out.getTextColour()==4 and out.getBackgroundColour()==8)
                out.setPaletteColour(4294967300,-0.1)
                assert(colors.packRGB(out.getPaletteColor(4))==0)
                out.setPaletteColor(4,r,g,b)
                out.setTextColor(fg) out.setBackgroundColor(bg)
            end
            print("cursor ok")
            m.setFineGrid(true)
            w,h=m.getSize()
            assert(w==58 and h==12)
            assert(term.nativePaletteColor(colors.white)==term.getPaletteColour(colors.white))
            m.setTextScale(2)
            w,h=m.getSize()
            assert(w==28 and h==6)
            m.setPaletteColor(colors.white,0x1945c7)
            local pane=window.create(m,10,1,10,1)
            assert(colors.packRGB(pane.getPaletteColour(colors.white))==0x1945c7)
            pane.write("leftRight")
            m.setCursorBlink(true)
            print("joined ok")
            local _,side,a,b=os.pullEvent("monitor_touch")
            assert(side=="right" and a==15 and b==1)
            print("offset ok")
            repeat
                local _,s=os.pullEvent("monitor_resize")
                w,h=m.getSize()
                assert(s=="right")
            until h==12
            assert(w==28 and m.getTextScale()==2)
            m.setCursorPos(10,1) m.write("leftRight")
            m.setCursorPos(1,12) m.write("low")
            print("resize ok")
            """);
        insert(2,3,"Glyph_Disk",1);
        insert(11,11,"Glyph_Disk",1);
        insert(18,12,"Ingredient_Charcoal",1);
        boot(16,8,"""
            assert(shell.run("tunnel 1 narrow"))
            assert(not turtle.detectUp() and turtle.getFuelLevel()==79)
            print("end of lane")
            """);
        boot(18,12,"""
            assert(shell.run("tunnel 2 return"))
            assert(not turtle.detectUp() and turtle.getFuelLevel()==74)
            assert(turtle.getItemCount(1)>=11 and not turtle.detect())
            assert(turtle.select(16) and turtle.getItemCount()==0)
            assert(shell.run("tunnel 2") and turtle.getFuelLevel()==69 and turtle.detect())
            assert(turtle.back() and turtle.getFuelLevel()==68)
            print("tunnel ok")
            """);
        insert(3,2,"Glyph_Ink",2);
        insert(3,2,"Glyph_Paper",2);
        insert(6,14,"Glyph_Ink",10);
        oldTray();
        insert(6,14,"Glyph_Paper",9);
        boot(5,14,"""
            local p=assert(peripheral.wrap("left"))
            assert(p.size()==13 and not pcall(p.getPageSize) and not pcall(p.endPage))
            assert(p.getInkColour()==colors.black and not pcall(p.setInkColor,3))
            p.setInkColour(colors.red)
            assert(p.pullItems("right",1,10,1)==10 and p.getInkLevel()==10)
            assert(p.pullItems("right",2,1,8)==0 and p.pullItems("right",2,1,1)==0)
            assert(p.pullItems("right",2,2,6)==2 and p.pullItems("right",2,7,7)==7)
            assert(p.getPaperLevel()==9 and p.getItemDetail(6).name=="Glyph_Paper")
            assert(p.list()[7].count==7 and p.getItemLimit(8)==1 and p.newPage())
            local w,h=p.getPageSize()
            assert(w==25 and h==21 and p.getInkLevel()==9 and p.getPaperLevel()==8)
            p.setPageTitle("Notes") p.write("Oak")
            for i=2,7 do assert(p.newPage()) p.write(i) end
            assert(not p.newPage() and not p.endPage() and p.getInkLevel()==3 and p.getPaperLevel()==2)
            assert(p.pushItems("right",8,1,3)==1 and p.endPage())
            assert(p.pullItems("right",3,1,2)==1 and p.getPaperLevel()==3)
            p.setInkColor(colors.blue)
            assert(p.pushItems("right",8,1,4)==1 and p.newPage())
            p.setInkColour(colors.yellow)
            p.setCursorPos(4,1) p.write(" gate")
            assert(p.endPage() and p.newPage())
            p.setPageTitle("Saved") p.setCursorPos(4,3) p.write("x")
            assert(p.getInkLevel()==1 and p.getPaperLevel()==1)
            print("tray ready")
            """);
        insert(16,4,"Ingredient_Charcoal",2);
        insert(16,4,"Glyph_Rift_Radio",1);
        insert(24,3,"Tool_Pickaxe_Iron",1);
        insert(24,3,"Glyph_Chime",1);
        insert(24,3,"Ingredient_Bar_Iron",1);
        insert(24,3,"Bench_WorkBench",1);
        boot(24,3,"""
            -- exports TurtleAPI turtle
            -- rom rover
            assert(not turtle.dig())
            assert(turtle.equipRight() and turtle.getItemCount(1)==0)
            assert(turtle.getEquippedRight().name=="Tool_Pickaxe_Iron")
            assert(not turtle.dig("left") and turtle.dig("right"))
            assert(turtle.select(2) and turtle.equipRight())
            assert(turtle.getItemDetail(2).name=="Tool_Pickaxe_Iron")
            assert(peripheral.wrap("right").playNote("harp",1,12))
            assert(turtle.select(3) and not turtle.equipRight())
            assert(turtle.getEquippedRight().name=="Glyph_Chime")
            assert(shell.run("equip left 4"))
            assert(peripheral.getType("left")=="workbench")
            -- exports CraftingTablePeripheral peripheral.wrap("left")
            assert(shell.run("unequip left 4"))
            assert(turtle.getSelectedSlot()==4 and turtle.getItemDetail(4).name=="Bench_WorkBench")
            assert(shell.run("equip 4 left"))
            assert(turtle.select(12))
            local empty=1
            while turtle.getItemCount(empty)>0 do empty=empty+1 end
            assert(shell.run("unequip left"))
            assert(turtle.getSelectedSlot()==empty and turtle.getItemDetail(empty).name=="Bench_WorkBench")
            assert(shell.run("equip "..empty.." left") and turtle.select(4))
            assert(shell.run("unequip left selected"))
            assert(turtle.getSelectedSlot()==4 and turtle.getEquippedLeft()==nil and turtle.getItemDetail(4).name=="Bench_WorkBench")
            assert(table.concat(shell.complete("unequip left sel"))=="ected")
            print("tools ok")
            """);
        var full=node(24,8).inventory();
        for (short i=0;i<16;i++) full.setItemStackForSlot(i,new ItemStack("Ingredient_Charcoal"));
        full.setItemStackForSlot((short)0,new ItemStack("Glyph_Radio"));
        full.setItemStackForSlot((short)1,new ItemStack("Ingredient_Charcoal",2));
        boot(24,8,"""
            local timer=os.startTimer(0.1)
            repeat
                local name,id=os.pullEvent()
                assert(name~="turtle_inventory","unchanged cargo signalled during boot")
            until name=="timer" and id==timer
            assert(turtle.equipLeft())
            local event=table.pack(os.pullEvent("turtle_inventory"))
            assert(event.n==1 and turtle.getItemCount(1)==0)
            assert(turtle.select(2) and turtle.transferTo(1,1))
            assert(turtle.unequipLeft() and not turtle.getEquippedLeft())
            assert(turtle.select(1) and turtle.transferTo(2))
            print("waiting for Radio")
            os.pullEvent("recovered")
            assert(turtle.getItemDetail(1).name=="Glyph_Radio")
            assert(turtle.equipLeft() and turtle.getEquippedLeft().name=="Glyph_Radio")
            assert(turtle.equipLeft() and not turtle.getEquippedLeft())
            assert(turtle.getItemCount(2)==2 and turtle.getItemDetail(1).name=="Glyph_Radio")
            os.setComputerLabel("Grumm")
            print("return ok")
            """);
        test.when(()->node(24,8).screen().contains("waiting for Radio"),240,()->{
            int taken=DroppedItems.collect(world,new Vector3d(x+23.8,y-.5,z+7.8),new Vector3d(x+25.2,y+2,z+9.2),
                ContainerPort.of(full));
            var module=full.getItemStack((short)0);
            check(taken==1 && !ItemStack.isEmpty(module) && module.getItemId().equals("Glyph_Radio"),
                "a full Rover releases one real Radio above its tracks");
            node(24,8).event("recovered");
        });
        insert(7,11,"Ingredient_Bar_Iron",7);
        insert(21,9,"Ingredient_Bar_Copper",4);
        insert(21,9,"Ingredient_Crystal_Cyan",2);
        var tank=FluidLookup.find(world,x+3,y,z+17,Direction.EAST);
        check(tank!=null && tank.insert("Water",1500,false)==1500,"filled Kinetic tank");
        boot(4,17,"""
            local a,b=peripheral.wrap("left"),peripheral.wrap("right")
            assert(a.pushFluid("right",500,"Lava")==0 and next(b.tanks())==nil)
            assert(a.pushFluid("right",500,"Water")==500)
            assert(b.tanks()[1].amount==500)
            assert(a.pullFluid("right",100)==100)
            local basin=assert(peripheral.wrap("front"))
            assert(next(basin.tanks())==nil and a.pushFluid("front",1100,"Water")==1100)
            local both=basin.tanks()
            assert(both[1].amount==1000 and both[2].amount==100 and both[2].capacity==1000)
            assert(a.pullFluid("front",nil,"Lava")==0 and basin.tanks()[2].amount==100)
            assert(a.pullFluid("front",1000)==1000)
            local last=basin.tanks()
            assert(not last[1] and last[2].name=="Water" and last[2].amount==100)
            assert(a.pullFluid("front",nil,"Water")==100 and next(basin.tanks())==nil)
            assert(not pcall(a.pushFluid,"front",0) and not pcall(basin.pullFluid,"fake"))
            print("basin ok")
            print("flow ok")
            """);
        boot(20,3,"""
            local ok,block=turtle.inspect()
            assert(ok and block.name=="Rock_Stone")
            assert(not turtle.compare() and not block.fluid)
            assert(block.tags[block.material] and block.tags[block.opacity] and type(block.state.rotation)=="number")
            assert(type(block.state.facing)=="string" and type(block.group)=="string")
            print("inspected "..block.material.." "..block.opacity.." "..block.group)
            assert(turtle.dig(),"dig")
            sleep(0.2)
            assert(not turtle.detect(),"detect")
            assert(turtle.getItemCount(1)>0,"mined block dropped nothing")
            assert(not turtle.compare() and turtle.select(16) and turtle.compare())
            assert(not turtle.inspect() and turtle.select(1))
            print("mined")
            """);
        boot(21,9,"""
            assert(not turtle.attack())
            assert(turtle.craft(0,"Glyph_Logic_Core"))
            assert(shell.run("craft 0 Glyph_Logic_Core"))
            assert(turtle.getLastCraftCount()==0)
            assert(shell.run("craft all Glyph_Logic_Core"))
            assert(turtle.getLastCraftCount()==4)
            local count=0
            for i=1,16 do
                local item=turtle.getItemDetail(i)
                if item then
                    assert(item.name=="Glyph_Logic_Core")
                    count=count+item.count
                end
            end
            assert(count==4)
            assert(not turtle.craft(1,"Glyph_Logic_Core"))
            assert(turtle.getLastCraftCount()==0)
            print("crafted")
            """);
        boot(10,17,"""
            local m=peripheral.find("modem")
            -- exports ModemPeripheral m
            m.open(173)
            print("listening 173")
            local _,_,testChannel,testReply,large=os.pullEvent("modem_message")
            assert(testChannel==173 and testReply==44 and large==string.rep("x",200000))
            local event,side,ch,reply,payload,distance=os.pullEvent("modem_message")
            assert(ch==173 and reply==44 and payload[1]==91 and distance==3)
            assert(payload.self==payload and payload.left==payload.right and payload[payload.left]==true)
            assert(payload.left.v==7 and payload.left.f==nil and getmetatable(payload.left)==nil)
            assert(payload[false]==math.huge and payload.ratio==1/3 and payload.nan~=payload.nan)
            assert(#payload.bytes==65536)
            for i=1,#payload.bytes do assert(payload.bytes:byte(i)==(i-1)%256) end
            local tail=payload
            for i=1,500 do tail=tail.child end
            assert(tail.head==payload)
            local blank=table.pack(os.pullEvent("modem_message"))
            assert(blank.n==6 and blank[5]==nil and blank[6]==3)
            print("snapshot ok")
            print("channel ok")
            """);
        test.when(()->node(10,17).screen().contains("listening 173"),135,()->boot(13,17,"""
            local radio=peripheral.find("modem")
            radio.transmit(173,44,string.rep("x",200000))
            local shared=setmetatable({v=7,f=print},{__index=function() return 9 end})
            local bytes={}
            for i=0,255 do bytes[i+1]=string.char(i) end
            local frame={91,left=shared,right=shared,[shared]=true,ratio=1/3,[false]=math.huge,nan=0/0,
                         bytes=table.concat(bytes):rep(256)}
            frame.self=frame
            local tail=frame
            for i=1,500 do tail.child={} tail=tail.child end
            tail.head=frame
            radio.transmit(173,44,frame)
            shared.v=8
            radio.transmit(173,44,nil)
            """));
        check("Join12".equals(Blocks.state(world,x+14,y,z+5)),"cable joined north and south");
        boot(8,3,"""
            -- exports RedstoneMethods peripheral.find("redstone_relay")
            rednet.open("front")
            rs.setAnalogOutput("left",4)
            rs.setAnalogOutput("right",12)
            local sender,message=rednet.receive("demo",15)
            assert(sender and message.n==42 and message.text=="hi" and message.self==message)
            print("wireless ok")
            """);
        boot(3,3,"""
            assert(io.popen==nil and os.execute==nil and luajava==nil)
            assert(type(debug.setlocal)=="function" and type(debug.setupvalue)=="function")
            local registry=debug.getregistry()
            registry.test=487
            assert(debug.getregistry().test==487 and registry._LOADED==nil)
            local function configured() return fixtureValue end
            local env={fixtureValue=231}
            debug.setfenv(configured,env)
            assert(debug.getfenv(configured)==env and configured()==231)
            local function change()
              local a=1
              assert(debug.setlocal(1,1,7)=="a" and a==7)
              return function() return a end
            end
            local f=change()
            assert(debug.setupvalue(f,1,9)=="a" and f()==9)
            assert(debug.getupvalue(fs.open,1)==nil and debug.getinfo(1,"S").source=="@startup.lua")
            local variable="hello"
            local function fn(param) return variable..param end
            assert(debug.getlocal(fn,1)=="param" and select(2,debug.getupvalue(fn,1))==variable)
            assert(vector.new(3,4,0):length()==5)
            local packet={a={1,true,"quote"..string.char(34,10)},n=textutils.json_null,e=textutils.empty_json_array}
            local parsed=assert(textutils.unserialiseJSON(textutils.serializeJSON(packet),{parse_null=true}))
            assert(parsed.n==textutils.json_null and parsed.e==textutils.empty_json_array and parsed.a[3]==packet.a[3])
            assert(textutils.unserializeJSON("[3.5e2,-0.1]")[1]==350)
            assert(not textutils.unserializeJSON("[1,]") and not textutils.unserializeJSON("true trailing"))
            assert(textutils.urlEncode("a@ b")=="a%40+b")
            local sub=window.create(term.current(),1,1,10,2,false)
            local old=term.redirect(sub)
            paintutils.drawPixel(1,1,colors.red)
            sub.setCursorPos(2,1) sub.write("test")
            local text,fg,bg=sub.getLine(1)
            assert(text:sub(2,5)=="test" and bg:sub(1,1)=="e")
            term.redirect(old)
            assert(rs.getInput("bottom"))
            local f=assert(fs.open("programs/test.txt","w"))
            f.write("persist") f.close()
            local input=assert(io.open("programs/test.txt"))
            assert(input:read("*a")=="persist")
            input:close()
            assert(fs.find("programs/*.txt")[1]=="programs/test.txt")
            local api=assert(fs.open("programs/pulse.lua","w"))
            api.write("function readLevel() return 12 end") api.close()
            assert(os.loadAPI("programs/pulse.lua") and pulse.readLevel()==12)
            os.unloadAPI("pulse")
            assert(pulse==nil)
            assert(fs.combine("..","../outside")=="../../outside" and not fs.exists("../../outside"))
            assert(not fs.open("../outside","w") and not pcall(fs.makeDir,"../../outside"))
            assert(fs.getName("/")=="root" and fs.getDir("/")== "..")
            assert(fs.combine("work/./dir","../ example ")=="work/example")
            assert(select("#",fs.getDrive("missing.file"))==0 and not fs.isDriveRoot("missing.file"))
            parallel.waitForAll(function() sleep(0.05) end,function() sleep(0.10) end)
            local drive=peripheral.find("drive")
            -- exports DiskDrivePeripheral drive
            assert(drive.hasData() and drive.getMountPath()=="disk")
            drive.setDiskLabel("Workshop")
            local disk=assert(fs.open("disk/hello.lua","w"))
            disk.write("return 6*7") disk.close()
            assert(dofile("disk/hello.lua")==42)
            local screen=peripheral.find("monitor")
            -- exports MonitorPeripheral screen
            -- exports TermMethods screen
            assert(screen.isColor())
            assert(not screen.getFineGrid() and screen.getSize()==7 and select(2,screen.getSize())==5)
            screen.setFineGrid(true)
            local side=peripheral.getName(screen)
            assert(shell.execute("monitor","scale",side,"0.5") and screen.getTextScale()==.5)
            assert(shell.execute("monitor","scale",side,"1") and screen.getTextScale()==1)
            local touch=assert(fs.open("touch.lua","w"))
            touch.write([[
                local side=peripheral.getName(term.current())
                local _,port,tx,ty=os.pullEvent("monitor_touch")
                assert(port==side and tx==7 and ty==9)
                local _,b,x,y=os.pullEvent("mouse_click")
                assert(b==1 and x==tx and y==ty)
                -- A queued resize can arrive between the press and release.
                assert(select(2,os.pullEvent("monitor_resize"))==side)
                os.pullEvent("term_resize")
                local _,button,u,v=os.pullEvent("mouse_up")
                assert(button==1 and u==x and v==y)
                term.setCursorPos(1,1) term.write("Workshop")
                _G.released=true
            ]])
            touch.close()
            local console=term.current()
            os.queueEvent("monitor_touch",side,7,9)
            os.queueEvent("monitor_resize",side)
            assert(shell.execute("monitor",side,"touch.lua"))
            assert(released and term.current()==console)
            _G.released=nil
            screen.setCursorPos(1,1) screen.setTextColor(colors.yellow) screen.write("Workshop")
            local p=peripheral.find("printer")
            -- exports PrinterPeripheral p
            assert(p.getPaperLevel()==2 and p.newPage())
            p.setPageTitle("first")
            p.setPageTitle()
            assert(not pcall(p.setPageTitle,false))
            assert(not pcall(p.setCursorPos,1,"2"))
            p.setCursorPos(-12000.5,50000)
            p.write(true)
            local x,y=p.getCursorPos()
            assert(x==-11996 and y==50000)
            p.setCursorPos(1.9,1)
            p.setPageTitle("Log") p.write("Line one")
            p.setCursorPos(1,2)
            p.write(string.char(3,10,13,26,233,149,129,9))
            assert(p.endPage())
            local ok,reason=pcall(p.getPageSize)
            assert(not ok and reason:find("Page not started",1,true),reason)
            rednet.open("front")
            sleep(0.15)
            local greeting={n=42,text="hi"}
            greeting.self=greeting
            rednet.broadcast(greeting,"demo")
            print("main ok")
            """);
        boot(16,4,"""
            assert(turtle.getItemCount(1)==2 and turtle.refuel(1))
            assert(turtle.select(2) and turtle.equipLeft() and turtle.select(1))
            peripheral.wrap("left").open(111)
            shell.setAlias("driveahead","go")
            assert(shell.run("driveahead forward 1"))
            assert(shell.run("turn right") and turtle.turnLeft())
            assert(peripheral.wrap("left").isOpen(111))
            assert(turtle.getFuelLevel()==79 and turtle.getItemCount()==1)
            print("rover ok")
            """);
        boot(14,3,"""
            local port=peripheral.wrap("front")
            -- exports WiredModemPeripheral port
            -- exports AbstractEnergyMethods peripheral.find("energy_storage")
            -- exports AbstractFluidMethods peripheral.find("fluid_storage")
            -- exports SpeakerPeripheral peripheral.find("speaker")
            assert(not port.isWireless() and port.getNameLocal():match("^computer_%d+$"))
            port.transmit(900,901,"pulse")
            assert(not port.isPresentRemote("left") and not pcall(port.callRemote,"left","getEnergy"))
            local ports=port.getNamesRemote()
            local found=false
            for _,name in ipairs(ports) do
                if port.hasTypeRemote(name,"speaker") then
                    assert(port.getTypeRemote(name)=="speaker" and #port.getMethodsRemote(name)>0)
                    found=true
                end
            end
            assert(found)
            local screen=assert(peripheral.find("monitor"))
            local address=peripheral.getName(screen)
            assert(address:match("^monitor_%d+$"))
            local f=assert(fs.open("wiring","w"))
            f.writeLine(port.getNameLocal()) f.writeLine(address) f.close()
            screen.write("Wired")
            assert(peripheral.find("speaker").playNote("harp",1,12))
            assert(peripheral.find("energy_storage").getEnergyCapacity()>0)
            assert(type(peripheral.find("fluid_storage").tanks())=="table")
            print("ports ok")
            """);
        boot(8,11,"""
            local a,b=peripheral.wrap("left"),peripheral.wrap("right")
            -- exports ComputerPeripheral a
            -- exports AbstractInventoryMethods b
            -- exports TurtleStorage a
            assert(a.size()==16 and a.list()[1].count==7)
            assert(a.pushItems("right",1,3,4)==3)
            assert(b.getItemDetail(4).count==3 and a.getItemDetail(1).count==4)
            assert(b.list()[4].name==b.getItemDetail(4).name and type(a.getItemDetail(1).tags)=="table")
            assert(peripheral.wrap("front").getEnergyCapacity()>0)
            print("transfer ok")
            """);
        weatherRange();
        new GlyphWeatherTests(test,world,x+7,y,z+7).run();
        boot(12,14,"""
            local function has(t,s) for _,v in ipairs(t) do if v==s then return true end end end
            local function fails(fn,...) assert(not pcall(fn,...)) end
            fails(shell.run,true) fails(shell.openTab,false) fails(shell.switchTab,nil)
            fails(shell.setDir,nil) fails(shell.setPath,{}) fails(shell.setAlias,"bad",nil)
            fails(shell.complete,nil) fails(shell.setCompletionFunction,"bad",nil)
            assert(shell.resolveProgram("/rom/programs/edit/")=="rom/programs/edit.lua")
            assert(shell.aliases().rs=="redstone" and shell.aliases().dir=="list" and shell.aliases().background=="bg")
            local rules=shell.getCompletionInfo()
            assert(rules["rom/programs/monitor.lua"] and rules["rom/programs/advanced/fg.lua"])
            assert(shell.complete("rs pu")[1]=="lse" and shell.complete("rs set left blue t")[1]=="rue")
            assert(shell.complete("set shell.allow_startup f")[1]=="alse")
            assert(shell.complete("monitor le")[1]=="ft " and shell.complete("monitor left help mod")[1]=="ems")
            assert(shell.complete("monitor sc")[1]=="ale " and shell.complete("monitor scale le")[1]=="ft ")
            assert(shell.complete("monitor scale left 0")[1]==".5")
            assert(shell.complete("bg pastebin ")[1]=="put ")
            assert(has(shell.completeProgram("rom/"),"autorun/") and has(shell.completeProgram("rom/"),"motd.txt"))
            fs.makeDir("local tools")
            fs.writeFile("local tools/hello.lua",[[
              _G.launchPath=shell.getRunningProgram()
              _G.launchTitle=multishell.getTitle(multishell.getCurrent())
              assert(rawget(_ENV,"shell")==shell and rawget(_ENV,"multishell")==multishell)
              _G.launch=arg
            ]])
            fs.writeFile(".secret","")
            assert(not has(shell.complete("edit " ),".secret") and has(shell.complete("edit ."),"secret"))
            local original=shell.path()
            shell.setPath("local tools:"..original)
            assert(not shell.run() and not shell.run("  "))
            fails(shell.execute,"hello",2)
            assert(shell.execute("hello","two words") and launch[0]=="hello" and launch[1]=="two words")
            assert(launchPath=="local tools/hello.lua" and launchTitle=="hello")
            assert(shell.run('hello a"two words"b""',3) and table.concat(launch,"/")=="a/two words/b//3")
            shell.setAlias("guide","hello")
            shell.setCompletionFunction("local tools/hello.lua",function(sh,i,part,args)
                assert(sh==shell and i==2 and args[2]=="two words" and part=="ga")
                return {"te"}
            end)
            assert(shell.complete('guide "two words" ga')[1]=="te")
            assert(shell.complete("guid")[1]=="e " and shell.completeProgram("guid")[1]=="e")
            assert(shell.complete("unknown_program anything")==nil)
            local tab=multishell.getCurrent()
            assert(select("#",shell.switchTab(tab))==0 and multishell.getFocus()==tab)
            local parent,title=shell.getRunningProgram(),multishell.getTitle(tab)
            fs.writeFile("gate",'#!hello "north path"\\nentry')
            fs.writeFile("outer","#!gate")
            assert(shell.execute("outer","one two"))
            assert(launch[0]=="hello" and launchPath=="outer" and launchTitle=="outer")
            assert(shell.getRunningProgram()==parent and multishell.getTitle(tab)==title)
            assert(launch[1]=="north path" and launch[2]=="/gate" and launch[3]=="/outer" and launch[4]=="one two")
            fs.writeFile("gate","#!shell hello")
            -- A shell used as the interpreter parses its own command line again.
            assert(shell.run('gate "a b"',3) and table.concat(launch,"/")=="/gate/a/b/3")
            assert(shell.execute("gate",'"a b"',"3") and launch[1]=="/gate" and launch[2]=="a b" and launch[3]=="3")
            assert(launchPath=="local tools/hello.lua" and launchTitle=="hello")
            fs.writeFile("gate","#!shell")
            assert(not shell.run("gate"))
            fs.writeFile("gate","#!gate")
            assert(not shell.run("gate"))
            shell.setPath(original)
            assert(shell.run("sh cd rom") and shell.dir()=="" and shell.run("motd"))
            print("shell paths ok")
            """);
        boot(9,14,"""
            local a,b=assert(peripheral.wrap("left")),assert(peripheral.wrap("right"))
            a.open(3741) b.open(3741)
            a.transmit(3741,4,"nearby")
            local _,side,ch,reply,value,distance=os.pullEvent("modem_message")
            assert(side=="right" and ch==3741 and reply==4 and value=="nearby" and distance==2)
            rednet.open("right")
            assert(b.getRange()~=math.huge and rednet.isOpen("right"))
            print("change radio")
            repeat _,side=os.pullEvent("peripheral_detach") until side=="right"
            repeat _,side=os.pullEvent("peripheral") until side=="right"
            b=assert(peripheral.wrap("right"))
            assert(not b.isOpen(3741) and not rednet.isOpen("right") and b.getRange()==math.huge)
            assert(a.isOpen(3741))
            b.transmit(3741,5,"across")
            _,side,ch,reply,value,distance=os.pullEvent("modem_message")
            assert(side=="left" and ch==3741 and reply==5 and value=="across" and distance==2)
            print("radio replaced")
            """);
        boot(4,11,"while true do end");
        var frames=BlockFrames.of(world);
        boolean[] seen=new boolean[15];
        test.when(()->{
            seen[12]|=frames.frame(x+8,y,z+3)>0;
            seen[13]|=frames.frame(x+3,y,z+3)>0;
            seen[14]|=frames.frame(x+17,y,z+17)>0;
            if (!seen[11] && node(9,14).screen().contains("change radio")) {
                seen[11]=true;
                put(10,14,"Glyph_Rift_Radio");
            }
            if (!seen[10] && node(16,8)!=null && node(16,8).screen().contains("Add fuel")) {
                seen[10]=true;
                insert(16,8,"Ingredient_Charcoal",1);
            }
            if (!seen[6] && node(26,24).screen().contains("wheat planted")) {
                seen[6]=true;
                check(Blocks.setState(world,x+26,y,z+25,"StageFinal"),"advance test wheat to harvest");
                node(26,24).event("ripened");
            }
            float hoe=frames.frame(x+26,y,z+24);
            seen[7]|=hoe>576 && hoe<607;
            seen[5]|=frames.frame(x+18,y,z+17)>0;
            if (!seen[4] && node(18,21).screen().contains("Lit!")) {
                seen[4]=true;
                node(18,21).event("key","81","false");
            }
            float travel=frames.frame(x+16,y,z+5);
            seen[0]|=travel>256 && travel<287;
            seen[1]|=frames.frame(x+3,y,z+2)>0;
            seen[2]|=frames.frame(x+14,y,z+7)>0;
            seen[8]|=frames.frame(x+14,y,z+4)>0;
            seen[9]|=frames.frame(x+13,y,z+18)>0;
            float mining=frames.frame(x+20,y,z+3);
            seen[3]|=mining>320 && mining<351;
            return node(3,3).screen().contains("main ok") && node(8,3).screen().contains("wireless ok")
                && node(16,5)!=null && node(16,5).screen().contains("rover ok")
                && node(21,9).screen().contains("crafted") && node(4,11).status().equals("Ready")
                && node(20,21).status().equals("Ready") && node(21,21).status().equals("Ready")
                && node(22,21).status().equals("Ready") && node(23,21).status().equals("Ready")
                && station(4).status().equals("Ready") && node(24,21).status().equals("Ready")
                && node(17,17).status().equals("Ready") && node(22,17).status().equals("Ready")
                && node(26,17).status().equals("Ready")
                && node(26,10).status().equals("Ready")
                && node(26,15).status().equals("Ready")
                && node(5,14).status().equals("Ready")
                && node(9,14).status().equals("Ready")
                && node(12,14).status().equals("Ready")
                && node(19,8).status().equals("Ready")
                && node(16,9)!=null && node(16,9).status().equals("Ready")
                && node(18,12)!=null && node(18,12).status().equals("Ready")
                && node(25,6).status().equals("Ready")
                && node(23,24).status().equals("Ready") && node(10,24).status().equals("Ready")
                && node(26,24).status().equals("Ready") && node(23,10).status().equals("Ready")
                && node(11,22).status().equals("Ready")
                && node(18,21).status().equals("Ready") && node(19,21).status().equals("Ready") && node(26,21).status().equals("Ready")
                && node(3,7).status().equals("Ready") && node(7,7).status().equals("Ready")
                && node(16,23)!=null && node(16,23).status().equals("Ready");
        },750,()->{
            web.close();
            check(node(17,23).screen().contains("unreadable ejected"),"detect unreadable media and eject / "+report(node(17,23)));
            node(17,23).powerOff(world);
            check(SignalInputs.level(world,x+18,y,z+25,Direction.NORTH)==0 &&
                SignalInputs.level(world,x+20,y,z+25,Direction.NORTH)==0 &&
                Blocks.DEFAULT_STATE.equals(Blocks.state(world,x+18,y,z+23)) &&
                Blocks.DEFAULT_STATE.equals(Blocks.state(world,x+20,y,z+23)),"empty tray models and comparator reset");
            var above=GlyphNode.at(world,x+11,y+1,z+22);
            var below=GlyphNode.at(world,x+11,y-1,z+22);
            check(node(11,22).screen().contains("signs ready") && node(11,23)!=null &&
                node(11,23).screen().equals("\nEast gate\nClosed\n"),"Rover writes centre rows without overwriting / "+report(node(11,22)));
            check(above!=null && above.screen().equals("123456789012345\nb\nc\nd") &&
                below!=null && below.screen().equals("\nLower gate\n\n"),"Copper Sign row limits, pickup and vertical placement");
            node(11,22).powerOff(world);
            var driver=node(23,10);
            var outputs=SignalOutputs.source(Blocks.type(world,x+23,y,z+10)).sample(world,x+23,y,z+10);
            check(driver.screen().contains("facing west"),"right and left turns, local peripheral faces and input edges / "+report(driver));
            check(outputs.toward(Direction.NORTH)==11 && outputs.toward(Direction.UP)==7 &&
                outputs.bundled(Direction.SOUTH)==0x8001 && outputs.bundled(Direction.DOWN)==4,
                "analogue and bundled outputs follow the Rover into world coordinates");
            driver.powerOff(world);
            node(23,9).powerOff(world);
            check(seen[6] && node(26,24).screen().contains("picked"),"Orchard till, plant once and harvest only ripe wheat / "+report(node(26,24)));
            check(node(26,24).screen().contains("wheat collected"),"Orchard collected crop in cargo / "+report(node(26,24)));
            check(seen[7],"Orchard hoe stroke");
            node(26,24).powerOff(world);
            check(node(23,24).screen().contains("channels ok"),"Radio limits, reuse and closeAll / "+report(node(23,24)));
            check(node(10,24).screen().contains("relay edges ok") && node(6,25).screen().contains("cleared"),
                "wired relay level, bundled and clearing events / "+report(node(6,25))+" / "+report(node(10,24)));
            for (var device:new GlyphNode[]{node(23,24),node(6,25),node(10,24)}) device.powerOff(world);
            check(node(22,17).screen().contains("methods checked"),"core Lua method signatures / "+report(node(22,17)));
            check(node(22,17).screen().contains("libraries checked"),"Lua helpers, nine modules, stdio and mount roots / "+report(node(22,17)));
            check(node(22,17).screen().contains("rom checked"),"public ROM files compile and 13 puzzle routes exist / "+report(node(22,17)));
            check(node(22,17).screen().contains("transfers checked"),"full Disk rename, rejected partial folder and cross-volume transfer / "+report(node(22,17)));
            check(node(26,17).screen().contains("handbook ok") && !node(26,17).screen().contains("north gate") &&
                    !node(26,17).screen().contains("> q"),
                "handbook quit clears modem example and consumes shortcut / "+report(node(26,17)));
            node(26,17).powerOff(world);
            var feedback=node(26,10).screen();
            check(feedback.contains("nested hint ok"),"editor suggests a nested field without a second lookup / "+report(node(26,10)));
            check(feedback.contains("helpers ok") && feedback.contains("diagnostics ok"),
                "private library paths, syntax, JSON, editor, menu and exception handling / "+report(node(26,10)));
            check(feedback.contains("2 | prnit(x)") && feedback.contains("Did you mean print?")
                && feedback.contains("Use ~= for unequal values.") && feedback.contains("Did you mean peripherals?"),
                "line coordinates, operator, global and shell command suggestions / "+report(node(26,10)));
            node(26,10).powerOff(world);
            check(seen[10] && node(16,9)!=null && node(16,9).screen().contains("end of lane")
                && !Blocks.isClear(Blocks.type(world,x+15,y,z+9)),
                "narrow tunnel waits for cargo fuel, leaves wall and ends ahead / "+report(node(16,9)));
            if (node(16,9)!=null) node(16,9).powerOff(world);
            check(node(5,14).screen().contains("tray ready") && "Notes\nOak gate".equals(printed(8)),
                "Press tray, reprint and full output retry / "+report(node(5,14))+" / "+printed(8));
            var inks=pageInks(node(4,14).inventory().getItemStack((short)7));
            check(inks!=null && "eeebbbbb".equals(inks[0]),"red lettering retained under second blue pass");
            check(node(9,14).screen().contains("radio replaced"),"two Radios on one Terminal, replacement resets channels / "+report(node(9,14)));
            check("Listening".equals(Blocks.state(world,x+8,y,z+14)) && "Listening".equals(Blocks.state(world,x+8,y,z+4))
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world,x+10,y,z+14))
                && Blocks.DEFAULT_STATE.equals(Blocks.state(world,x+23,y,z+25)),
                "Radio and Rift Radio lights follow open channels, replacement and closeAll");
            node(9,14).powerOff(world);
            check(node(12,14).screen().contains("shell paths ok"),
                "aliases, typed completions, nested command, interpreter directives, path priority / "+report(node(12,14)));
            node(12,14).powerOff(world);
            node(5,14).powerOff(world);
            var sheet=node(25,15).inventory().getItemStack((short)7);
            check(node(26,15).screen().contains("editor saved"),"editor paste, undo, redo, run and touch Display save / "+report(node(26,15)));
            check(!ItemStack.isEmpty(sheet) && sheet.getItemId().equals("Glyph_Print"),"editor prints source with attached Press");
            node(26,15).powerOff(world);
            var builder=node(19,8);
            var placed=node(18,8);
            check(builder.screen().contains("program moved") && node(19,9)==null && placed!=null
                && placed.id()==original && placed.screen().contains("Workshop restored"),
                "Rover moves programmed Terminal with serial and boot file / "+report(builder)+" / "+report(placed));
            check(builder.screen().contains("dock collected"),"pick up Dock with Disk, fill selected slot and wrap / "+report(builder));
            check(builder.screen().contains("computer media ok") && placed!=null && placed.screen().contains("Provisioned"),
                "program a Terminal in a Dock, mount Pocket and Rover, retain full drive capacity / "+report(builder));
            check(builder.screen().contains("loose goods ok"),"drop and collect one loose item at a time / "+report(builder));
            builder.powerOff(world);
            if (placed!=null) placed.powerOff(world);
            check(node(25,6).screen().contains("stable drives") && node(25,6).screen().contains("ejected left"),
                "two Docks retain distinct paths, invalidate lost writes and report eject / "+report(node(25,6)));
            check(node(25,6).screen().contains("file handles ok"),"line endings, seek, mixed numeric reads / "+report(node(25,6)));
            check(node(25,6).screen().contains("old handles closed"),"Disk eject closes readers, writers and flush before the next handle access / "+report(node(25,6)));
            check(node(25,6).screen().contains("wildcards ok") && node(25,6).screen().contains("directory")
                && node(25,6).screen().contains("return 'glass.lua'") && node(25,6).screen().contains("Archive"),
                "copy, move, delete wildcards, spaced paths, type, cat and Disk ID / "+report(node(25,6)));
            check(node(25,6).screen().contains("pulses ok"),
                "signal probe, level, bundled channels and timed pulses / "+report(node(25,6)));
            node(25,6).powerOff(world);
            node(22,17).powerOff(world);
            check(node(17,17).screen().contains("runic ok"),"runic block queries, tasks and denied command / "+report(node(17,17)));
            check(node(17,17).screen().contains("corners ok"),"Runic area accepts reversed corners and rejects invalid arguments");
            check(node(17,17).screen().contains("source read"),"single, column and testforblock queries agree on Water / "+report(node(17,17)));
            check(node(17,17).screen().contains("relay ok") && seen[5],"Rune Relay command and spinning dial / "+report(node(17,17)));
            node(17,17).powerOff(world);
            var arcade=node(18,21);
            check(seen[4] && "1".equals(arcade.file(".arcade/redirection")),"Beacon Run launch and checkpoint / "+report(arcade));
            check(arcade.screen().contains("Relay restored") && arcade.screen().contains("games ok"),
                "Lantern Garden and complete Dawn Relay with save and reload / "+report(arcade));
            arcade.powerOff(world);
            var webResults=String.valueOf(node(19,21).file("network.test"));
            check(webResults.contains("address port ok"),"resolved localhost and port rules for HTTP, redirect and WebSocket / "+report(node(19,21)));
            check(webResults.contains("private addresses ok"),"public web rule excludes 20 local, translated and special-use addresses");
            check(webResults.contains("public addresses ok"),"public web rule accepts five addresses including shared-space boundaries and 6to4");
            var webReport=webResults.replace('\n',' ')+" / "+report(node(19,21));
            check(webResults.contains("limits ok"),"16 MiB binary response, oversized reply, upload limits, timeouts, methods and redirects / "+webReport);
            check(webResults.contains("web ok"),"allowlisted HTTP, responses, redirect and size limits / "+webReport);
            check(webResults.contains("queue ok"),"four open sockets, 128 KiB echo, sixteen simultaneous requests and one queued / "+webReport);
            check(webResults.contains("closes ok"),"peer close, oversized frame, lost link, polite close and five-second unanswered close / "+webReport);
            check(webResults.contains("headers ok") && webResults.contains("socket ok"),
                "WebSocket upgrade headers, text and binary echo / "+webReport);
            check(node(19,21).screen().contains("transfer commands ok") && node(19,21).screen().contains("page42")
                && "workshop".equals(node(19,21).file("web.txt")),"download, paste and run arguments / "+report(node(19,21)));
            node(19,21).powerOff(world);
            check(node(3,7).screen().contains("reply ok"),"bundled return signal / "+report(node(3,7)));
            check(node(7,7).screen().contains("bundle ok"),"bundled cable and colour edges / "+report(node(7,7)));
            check(SignalInputs.bundled(world,BlockPos.pack(x+7,y,z+7),Direction.WEST)==32,
                "clearing a channel leaves just lime");
            check(seen[0],"rover movement animation");
            check(seen[12] && seen[13] && seen[14],"power switch and vent animation on all three Terminals");
            check(frames.frame(x+8,y,z+3)<0 && frames.frame(x+3,y,z+3)<0 && frames.frame(x+17,y,z+17)<0,
                "Terminal startup releases animation frames");
            check(seen[1],"press feed animation");
            check(seen[2],"chime vibration animation");
            check(seen[8] && seen[9],"Link Port contact and Radio transmission animations / "+seen[8]+" / "+seen[9]);
            check(seen[3],"right pick digging animation");
            verify(done);
        });
    }

    private void verify(Runnable done) {
        check(node(26,21).screen().contains("prompt ok"),"interactive Lua, file completion and setting copies / "+report(node(26,21)));
        check(node(26,21).screen().contains("boot order ok"),"startup folder order / "+report(node(26,21)));
        check(node(26,21).screen().contains("text ok"),"data literals, JSON, tags, paging and completion / "+report(node(26,21)));
        check(node(26,21).screen().contains("calendar ok"),"local and UTC dates, streaming codec / "+report(node(26,21)));
        check(node(26,21).screen().contains("alarm ok"),"live game minute, independent alarm and timer IDs and cancellation / "+report(node(26,21)));
        check(node(26,21).screen().contains("timers ok"),"32 zero timers beat their 0.1 second timeouts / "+report(node(26,21)));
        var digger=node(16,23);
        boolean clear=true;
        for (int i=15;i<=16;i++) for (int j=23;j<25;j++)
            clear&=Blocks.isClear(Blocks.type(world,x+i,y-1,z+j));
        check(clear && !Blocks.isClear(Blocks.type(world,x+16,y-2,z+23)) && digger!=null &&
            digger.screen().contains("quarry returned"),"limited excavation, native fuel, turns, return / "+report(digger)+
            " / clear="+clear+" fuel="+(digger==null?"?":digger.fuel()));
        if (digger!=null) digger.powerOff(world);
        check(node(24,21).screen().contains("tabs ok") && !node(24,21).screen().contains("in the second tab"),
            "task titles, buffers, focus, background events, exit and parallel delivery / "+report(node(24,21)));
        check(station(4).screen().contains("fixed twice"),"four radio GPS hosts and channel cleanup / "+report(station(4)));
        check(station(4).screen().contains("signed height"),"GPS distinguishes distant mirror positions");
        for (int i=0;i<5;i++) station(i).powerOff(world);
        String[] output={"files ok","modules ok","image ok","import ok"};
        for (int i=0;i<output.length;i++) {
            var d=node(20+i,21);
            check(d.screen().contains(output[i]),"ROM "+output[i]+" / "+report(d));
        }
        GlyphNode main=node(3,3),rover=node(16,5);
        check(main.screen().contains("main ok"),"drive, serialisation, timer, event / "+report(main));
        check(node(4,3).screen().startsWith("Workshop"),"monitor / "+report(node(4,3)));
        check(node(23,13).screen().contains("cursor ok"),"Terminal and Display accept signed cursor and packed colour arguments");
        check(node(23,13).screen().contains("joined ok") && node(24,13).screen().startsWith("         leftR") &&
            node(25,13).screen().startsWith("ight") && node(26,13).screen().isEmpty(),
            "joined wall, scale, palette, colour separation / "+report(node(23,13))+" / "+report(node(24,13))+" / "+report(node(25,13)));
        check("Wall2".equals(Blocks.state(world,x+24,y,z+13)) && "Wall1".equals(Blocks.state(world,x+25,y,z+13)),
            "joined glass removes the two inside rails");
        var press=node(3,2).inventory();
        var page=press.getItemStack((short)7);
        check(!ItemStack.isEmpty(page) && page.getItemId().equals("Glyph_Print"),"printed a real page");
        check(press.getItemStack((short)0).getQuantity()==1 && press.getItemStack((short)1).getQuantity()==1,"paid ink and paper");
        check(node(8,3).screen().contains("wireless ok"),"radio / "+report(node(8,3)));
        check(SignalInputs.level(world,x+7,y,z+3)==4 && SignalInputs.level(world,x+9,y,z+3)==12,
            "independent signal strengths / "+SignalInputs.level(world,x+7,y,z+3)+" and "+SignalInputs.level(world,x+9,y,z+3));
        check(rover!=null && rover.screen().contains("rover ok") && node(16,4)==null,
            "travelling program / "+report(rover)+" original "+report(node(16,4)));
        check(node(13,6).screen().startsWith("Wired") && node(14,3).screen().contains("ports ok"),"wired / "+report(node(14,3)));
        check(node(8,11).screen().contains("transfer ok"),"slot transfer and Circuitry / "+report(node(8,11)));
        check(node(4,11).status().equals("Ready") && node(4,11).screen().contains("startup.lua:1: Too long without yielding"),
            "non-yielding program interrupted and shell recovered / "+report(node(4,11)));
        check(node(20,3).screen().contains("mined"),"mine ordinary stone / "+report(node(20,3)));
        check(node(24,3).screen().contains("tools ok"),"tool fit, dig, swap, chime, reject and remove / "+report(node(24,3)));
        check("Rig0".equals(Blocks.state(world,x+24,y,z+3)) && BlockFrames.of(world).frame(x+24,y,z+3)==8*256+63,
            "rover displays the swapped chime and empty left mount");
        check(node(24,8).screen().contains("return ok"),"equipment returned to cargo / "+report(node(24,8)));
        check(BlockFrames.of(world).frame(x+24,y,z+8)==11*256+63,"Rover name rolls the body without changing the front");
        node(24,3).powerOff(world);
        node(24,8).powerOff(world);
        var miner=node(18,12);
        boolean dug=true;
        for (int i=17;i<=19;i++) for (int j=12;j<=13;j++) for (int h=0;h<=1;h++) {
            if (i!=18 || j!=12 || h!=0) dug&=Blocks.isClear(Blocks.type(world,x+i,y+h,z+j));
        }
        check(miner!=null && miner.fuel()==68 && miner.screen().contains("Mined 11 items total.") &&
            miner.screen().contains("Mined 0 items total."),"wide tunnel ends at far row and counts cleared blocks / "+report(miner));
        check(miner!=null && miner.screen().contains("tunnel ok") && dug &&
            !Blocks.isClear(Blocks.type(world,x+16,y,z+12)) && !Blocks.isClear(Blocks.type(world,x+18,y,z+14)),
            "three-wide two-high tunnel, automatic fuel, boundaries and return / "+report(miner));
        if (miner!=null) miner.powerOff(world);
        check(node(21,9).screen().contains("crafted"),"paid multi-batch rover craft / "+report(node(21,9)));
            check(node(10,17).screen().contains("channel ok"),"modem channel / "+report(node(10,17)));
            check(node(10,17).screen().contains("snapshot ok"),"Radio preserves 65536 bytes, aliases, table keys and a 500-level cycle / "+report(node(10,17)));
        check(node(4,17).screen().contains("basin ok"),"sparse Basin tanks, named fill and complete recovery / "+report(node(4,17)));
        check(node(4,17).screen().contains("flow ok"),"Kinetic to Circuitry liquid / "+report(node(4,17)));
        for (var d:new GlyphNode[]{node(20,3),node(21,9),node(4,17),node(10,17),node(13,17)}) d.powerOff(world);
        main.save(world,"startup.lua","assert(disk.getLabel('left')=='Workshop' and dofile('disk/hello.lua')==42) print('restored')");
        for (var d:new GlyphNode[]{node(8,3),node(8,11),node(14,3)}) d.powerOff(world);
        if (rover!=null) {
            rover.powerOff(world);
            var veto=MachinePermissions.register(c->c.x()==x+16 && c.z()==z+6 &&
                c.kind()==MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
            boot(16,5,"""
                local ok,why=turtle.forward()
                assert(not ok and why=="Cannot enter protected area",why)
                assert(not shell.run("go fd"))
                print("denied")
                """);
            test.when(()->rover.screen().contains("denied"),100,()->{
                veto.close();
                check(node(16,5)==rover && rover.fuel()==79 && rover.screen().contains("denied"),"claim veto preserved fuel");
                rover.powerOff(world);
                roverActions(done);
            });
        } else roverActions(done);
    }

    private void launchBoat() {
        int bx=x+16, by=y+3, bz=z+17;
        String boat="Vehicle_Wood_Boat";
        for (int dx=-2;dx<=2;dx++) for (int dz=-2;dz<=2;dz++) {
            test.place(bx+dx,by-2,bz+dz,"Rock_Stone",Direction.UP);
            test.place(bx+dx,by-1,bz+dz,Math.abs(dx)==2 || Math.abs(dz)==2?"Rock_Stone":"air",Direction.UP);
        }
        test.place(bx,by,bz,"Glyph_Rover",Direction.UP);
        test.later(6,()->{
            var rover=GlyphNode.at(world,bx,by,bz);
            var bag=rover.inventory();
            bag.setItemStackForSlot((short)0,new ItemStack(boat));
            bag.setItemStackForSlot((short)1,new ItemStack(boat));
            bag.setItemStackForSlot((short)2,new ItemStack("Glyph_Field_Case"));
            bag.setItemStackForSlot((short)3,new ItemStack("Glyph_Ink",9));
            rover.save(world,"startup.lua","""
                local ok,why=turtle.placeDown()
                print(ok,why)
                assert(not ok and turtle.getItemCount()==1)
                print("dry")
                os.pullEvent("launch")
                ok,why=turtle.placeDown()
                print(ok,why)
                assert(ok and turtle.getItemCount()==0)
                assert(turtle.select(2))
                assert(not turtle.placeDown() and turtle.getItemCount()==1)
                assert(turtle.select(3) and turtle.placeDown())
                assert(turtle.select(4) and turtle.dropDown(6) and turtle.getItemCount()==3)
                assert(turtle.select(3) and turtle.placeDown() and turtle.equipLeft())
                assert(peripheral.wrap("left").list()[1].count==6)
                print("aboard")
                """);
            rover.boot(world,null);
            test.when(()->rover.screen().contains("dry"),130,()->{
                check(rover.screen().contains("dry"),"Rover keeps boat on dry ground / "+report(rover));
                boolean filled=true;
                for (int dx=-1;dx<=1;dx++) for (int dz=-1;dz<=1;dz++)
                    filled&=Fluids.set(world,bx+dx,by-1,bz+dz,"Water_Source",1);
                check(filled,"fill launch pool");
                rover.event("launch");
                test.when(()->rover.screen().contains("aboard") || rover.screen().contains("startup.lua:"),180,()->test.later(15,()->{
                    var store=world.getEntityStore().getStore();
                    var boatType=com.hypixel.hytale.builtin.mounts.vehicle.BoatComponent.getComponentType();
                    var rides=new java.util.ArrayList<com.hypixel.hytale.component.Ref<com.hypixel.hytale.server.core.universe.world.storage.EntityStore>>();
                    store.forEachChunk(boatType,(chunk,buffer)->{
                        for (int i=0;i<chunk.size();i++) {
                            var body=chunk.getComponent(i,TransformComponent.getComponentType());
                            if (body!=null && body.getPosition().distanceSquared(bx+.5,by-.26,bz+.5)<2)
                                rides.add(chunk.getReferenceTo(i));
                        }
                    });
                    boolean active=rides.size()==1;
                    for (var ref:rides) {
                        var use=store.getComponent(ref,com.hypixel.hytale.server.core.modules.interaction.Interactions.getComponentType());
                        String id=use==null?null:use.getInteractionId(com.hypixel.hytale.protocol.InteractionType.Use);
                        active&=boat.equals(store.getComponent(ref,boatType).getSourceItem()) && id!=null &&
                            com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction
                                .getAssetMap().getAsset(id)!=null;
                        store.removeEntity(ref,RemoveReason.REMOVE);
                    }
                    check(active && rover.screen().contains("aboard"),"one floating boat with boarding interaction, overlapping launch refused / "+report(rover));
                    check(active && rover.screen().contains("aboard") && bag.getItemStack((short)3).getQuantity()==3,
                        "fit and recover a Field Case with six ink on a floating boat / "+report(rover));
                    rover.powerOff(world);
                }));
            });
        });
    }

    private void livestock() {
        var config=world.getWorldConfig();
        boolean frozen=config.isAllNPCFrozen();
        config.setIsAllNPCFrozen(true);
        test.later(140,()->config.setIsAllNPCFrozen(frozen));
        for (var role:java.util.List.of("Tamed_Sheep","Tamed_Cow")) {
            boolean sheep=role.endsWith("Sheep");
            int px=x+(sheep?9:13), py=y+1, pz=z+5;
            test.place(px,py,pz,"Rock_Stone",Direction.UP);
            test.place(px,py+3,pz,"Glyph_Rover",Direction.UP);
            var store=world.getEntityStore().getStore();
            var creature=NPCPlugin.get().spawnNPC(store,role,null,new Vector3d(px+.5,py+1.02,pz+.5),new Rotation3f());
            if (!test.expect(creature!=null,"Glyph / spawned "+role+" under a Rover")) continue;
            var ref=creature.first();
            test.later(10,()->{
                var rover=GlyphNode.at(world,px,py+3,pz);
                var bag=rover.inventory();
                bag.setItemStackForSlot((short)0,new ItemStack(sheep?"Tool_Shears_Basic":LiquidMeasure.BUCKET));
                if (!sheep) bag.setItemStackForSlot((short)14,new ItemStack(LiquidMeasure.BUCKET));
                rover.save(world,"startup.lua","""
                    local ok,why=turtle.placeDown()
                    assert(ok,why)
                    print(turtle.getItemDetail().name)
                    if turtle.getItemDetail().name=="Tool_Shears_Basic" then
                        assert(turtle.getItemDetail(2).name=="Ingredient_Fabric_Scrap_Wool")
                    else
                        assert(turtle.getItemDetail().name:find("Milk"))
                        assert(turtle.select(15))
                    end
                    ok,why=turtle.placeDown()
                    assert(not ok and why=="Animal not ready",why)
                    print("harvested")
                    """);
                rover.boot(world,null);
                test.when(()->rover.screen().contains("harvested") || rover.screen().contains("startup.lua:"),100,()->{
                    var alarms=ref.isValid()?store.getComponent(ref,com.hypixel.hytale.server.npc.storage.AlarmStore.getComponentType()):null;
                    var timer=alarms==null?null:alarms.get("Harvest_Ready");
                    check(timer!=null && timer.isSet() && rover.screen().contains("harvested"),
                        "Rover gathers once and waits for native cooldown on "+role+" / "+report(rover));
                    if (sheep && ref.isValid()) {
                        var model=store.getComponent(ref,com.hypixel.hytale.server.core.modules.entity.component.ModelComponent.getComponentType());
                        check(model!=null && !model.getModel().getRandomAttachmentIds().containsKey("Fleece"),"shorn sheep model");
                    }
                    if (ref.isValid()) store.removeEntity(ref,RemoveReason.REMOVE);
                    rover.powerOff(world);
                });
            });
        }
    }

    private void apiary() {
        int bx=x+10, by=y+3, bz=z+10;
        test.place(bx,by,bz,"Glyph_Rover",Direction.UP);
        test.place(bx,by-1,bz,"Kinetic_Cauldron",Direction.UP);
        test.place(bx,by,bz+1,"Kinetic_Apiary",Direction.UP);
        test.place(bx,by-1,bz+3,"Soil_Grass",Direction.UP);
        test.place(bx,by,bz+3,"Plant_Flower_Bushy_Red",Direction.UP);
        test.later(6,()->{
            var bee=GlyphNode.at(world,bx,by,bz);
            var bag=bee.inventory();
            bag.setItemStackForSlot((short)0,new ItemStack(LiquidMeasure.WATER));
            bag.setItemStackForSlot((short)1,new ItemStack("Potion_Empty",2));
            bag.setItemStackForSlot((short)2,new ItemStack(LiquidMeasure.TANKARD));
            for (short i=3;i<16;i++) bag.setItemStackForSlot(i,new ItemStack("Ingredient_Charcoal"));
            bee.save(world,"startup.lua","""
                assert(turtle.placeDown() and turtle.getItemDetail().name=="Container_Bucket")
                assert(turtle.select(3) and turtle.placeDown() and turtle.getItemDetail().name:find("Filled_Water"))
                assert(turtle.select(1) and not turtle.placeDown())
                assert(turtle.select(3) and turtle.placeDown() and turtle.getItemDetail().name=="Deco_Tankard")
                assert(turtle.select(1) and turtle.placeDown() and turtle.getItemDetail().name:find("Filled_Water"))
                assert(turtle.select(2) and not turtle.place() and turtle.getItemCount()==2)
                print("measures ok")
                local hive=assert(peripheral.wrap("front"))
                repeat sleep(0.5) until hive.tanks()[1] and hive.tanks()[1].amount==250
                local ok,why=turtle.place()
                assert(not ok and why=="No space for container" and turtle.getItemCount()==2 and hive.tanks()[1].amount==250)
                assert(turtle.select(4) and turtle.transferTo(5) and turtle.getItemCount()==0)
                assert(turtle.select(2))
                ok,why=turtle.place()
                assert(ok and turtle.getItemCount()==1)
                assert(turtle.getItemDetail(4).name=="Kinetic_Honey_Bottle" and not hive.tanks()[1])
                assert(turtle.select(4) and not turtle.place() and turtle.placeDown())
                assert(turtle.getItemDetail().name=="Potion_Empty")
                print("bottled")
                """);
            bee.boot(world,null);
            test.when(()->bee.screen().contains("measures ok"),160,()->{
                var pot=FluidLookup.find(world,bx,by-1,bz,null);
                check(pot!=null && pot.amount()==0 && bee.screen().contains("measures ok"),
                    "Rover bucket, tankard and partial Cauldron rejection / "+report(bee));
            });
            test.when(()->bee.screen().contains("bottled") || bee.screen().contains("startup.lua:"),1300,()->{
                var pot=FluidLookup.find(world,bx,by-1,bz,null);
                check(pot!=null && pot.amount()==250 && "Honey".equals(pot.fluid()) && bee.screen().contains("bottled"),
                    "full Rover waits for a real Apiary, reserves space, bottles honey and pours into Cauldron / "+report(bee));
                bee.powerOff(world);
            });
        });
    }

    private void largeChest() {
        int bx=x+7, by=y+1, bz=z+10;
        test.place(bx,by,bz,"Furniture_Crude_Chest_Large",Direction.UP);
        var parts=Blocks.spaces(world,bx,by,bz);
        long base=BlockPos.pack(bx,by,bz);
        long far=java.util.Arrays.stream(parts).filter(s->s!=base && BlockPos.y(s)==by).findFirst().orElse(base);
        check(far!=base,"large chest occupies a second cell");
        if (far==base) return;
        int fx=BlockPos.x(far), fz=BlockPos.z(far);
        test.place(bx,by+1,bz,"Glyph_Terminal",Direction.UP);
        test.place(fx,by+1,fz,"Glyph_Terminal",Direction.UP);
        test.place(fx,by+2,fz,"Furniture_Crude_Chest_Small",Direction.UP);
        test.later(6,()->{
            var main=GlyphNode.at(world,bx,by+1,bz);
            var second=GlyphNode.at(world,fx,by+1,fz);
            var input=ItemLookup.find(world,fx,by+2,fz,null);
            check(input!=null && input.insert(new ItemStack("Ingredient_Charcoal",32),false)==32,"stock small chest");
            second.save(world,"startup.lua","""
                local src=assert(peripheral.wrap("top"),"missing source")
                local dst=assert(peripheral.wrap("bottom"),"missing target")
                local n=dst.size()
                print(src.size(),n)
                assert(n>src.size())
                local function fails(message,f,...)
                    local ok,why=pcall(f,...)
                    assert(not ok and why:find(message,1,true),tostring(why))
                end
                fails("Slot out of range",dst.getItemLimit,0)
                fails("Slot out of range",dst.getItemDetail,n+1)
                fails("number expected",src.getItemDetail)
                fails("From slot out of range",src.pushItems,"bottom",0)
                fails("To slot out of range",src.pushItems,"bottom",1,2,0)
                fails("Source 'missing' does not exist",src.pullItems,"missing",1)
                assert(src.pushItems("bottom",1,-1)==0 and src.pushItems("bottom",1,0)==0)
                assert(src.pushItems("bottom",1,nil,n)==32)
                assert(not src.getItemDetail(1) and dst.list()[n].count==32)
                assert(dst.pushItems("bottom",n,5,n)==0 and dst.pushItems("bottom",n,5,2)==5)
                assert(dst.pullItems("bottom",2,5,n)==5)
                assert(dst.pushItems("bottom",n,7)==7 and dst.list()[1].count==7 and dst.list()[n].count==25)
                assert(dst.pullItems("bottom",1,7,n)==7 and not dst.list()[1] and dst.list()[n].count==32)
                print("stocked")
                """);
            second.boot(world,null);
            test.when(()->second.screen().contains("stocked"),220,()->{
                check(second.screen().contains("stocked"),"filler reads all slots, checks bounds and transfers 32 items / "+report(second));
                second.powerOff(world);
                main.save(world,"startup.lua","""
                    local c=peripheral.wrap("bottom")
                    assert(c.getItemDetail(c.size()).count==32 and not c.list()[2])
                    print("shared",c.size())
                    """);
                main.boot(world,null);
                test.when(()->main.screen().contains("shared"),105,()->{
                    check(main.screen().contains("shared"),"origin reads same last slot / "+report(main));
                    main.powerOff(world);
                });
            });
        });
    }

    private void compostAndUpgrades() {
        int bx=x+22, by=y+2, bz=z+15;
        test.place(bx,by,bz,"Circuitry_Compost_Bin",Direction.UP);
        test.place(bx,by+1,bz,"Glyph_Rover",Direction.UP);
        test.place(bx,by,bz-1,"Glyph_Rover",Direction.UP);
        test.place(bx+2,by,bz,"Glyph_Rover",Direction.UP);
        test.later(4,()->{
            var high=GlyphNode.at(world,bx,by+1,bz);
            var front=GlyphNode.at(world,bx,by,bz-1);
            var rig=GlyphNode.at(world,bx+2,by,bz);
            var shelf=rig.inventory();
            for (short i=2;i<16;i++) shelf.setItemStackForSlot(i,new ItemStack("Ingredient_Charcoal"));
            shelf.setItemStackForSlot((short)0,new ItemStack("Glyph_Chime",64));
            shelf.setItemStackForSlot((short)1,new ItemStack("Glyph_Radio"));
            shelf.setItemStackForSlot((short)2,new ItemStack("Ingredient_Charcoal",2));
            rig.save(world,"startup.lua","""
                local initial=os.clock()
                assert(turtle.select(2) and turtle.equipLeft())
                assert(peripheral.getType("left")=="modem")
                peripheral.call("left","open",5343)
                assert(turtle.select(1) and turtle.equipLeft())
                assert(os.clock()-initial>=.39)
                assert(peripheral.getType("left")=="speaker")
                assert(turtle.getItemCount()==63 and turtle.getItemDetail(2).name=="Glyph_Radio")
                assert(turtle.unequipLeft() and turtle.getItemCount()==64 and not turtle.getEquippedLeft())
                assert(turtle.select(2) and turtle.equipLeft() and not peripheral.call("left","isOpen",5343))
                assert(turtle.select(1) and turtle.equipRight() and turtle.getItemCount()==63)
                assert(turtle.select(3) and turtle.transferTo(2,1) and turtle.getItemCount()==1)
                assert(turtle.unequipRight() and turtle.getItemCount(1)==64)
                print("stack ok")
                """);
            rig.boot(world,null);
            test.when(()->rig.screen().contains("stack ok"),160,()->{
                check(rig.screen().contains("stack ok") && shelf.getItemStack((short)0).getQuantity()==64,
                    "timed Rover swaps and returns a stacked Chime, refitted Radio starts closed / "+report(rig));
                rig.powerOff(world);
            });
            high.inventory().setItemStackForSlot((short)0,new ItemStack("Circuitry_Packed_Wheat",64));
            high.save(world,"startup.lua","""
                assert(turtle.dropDown() and turtle.getItemCount()==63)
                assert(not turtle.suckDown())
                print("fed one")
                """);
            high.boot(world,null);
            test.when(()->high.screen().contains("fed one"),100,()->{
                check(high.screen().contains("fed one"),"one Packed Wheat per drop into Circuitry Compost Bin / "+report(high));
                high.powerOff(world);
                front.inventory().setItemStackForSlot((short)0,new ItemStack("Circuitry_Packed_Wheat",8));
                front.save(world,"startup.lua","""
                    assert(turtle.drop(1) and turtle.getItemCount()==7)
                    for i=1,6 do assert(turtle.place() and turtle.getItemCount()==7-i) end
                    assert(not turtle.place() and turtle.getItemCount()==1)
                    assert(turtle.select(2))
                    sleep(1.3)
                    assert(turtle.place() and turtle.getItemDetail().name=="Tool_Fertilizer")
                    assert(turtle.select(3) and not turtle.place())
                    print("compost ok")
                    """);
                front.boot(world,null);
                test.when(()->front.screen().contains("compost ok"),220,()->{
                    check(front.screen().contains("compost ok") && front.inventory().getItemStack((short)0).getQuantity()==1,
                        "adjacent Rover feeds, waits and gathers one fertilizer with empty slot / "+report(front));
                    front.powerOff(world);
                });
            });
        });
    }

    private void gildCases() {
        int bx=x+19,by=y-8,bz=z+14;
        test.place(bx,by,bz,"Glyph_Rover",Direction.UP);
        test.place(bx,by,bz+1,"Furniture_Crude_Chest_Small",Direction.UP);
        test.later(5,()->{
            var unit=GlyphNode.at(world,bx,by,bz);
            var bag=unit.inventory();
            bag.setItemStackForSlot((short)8,new ItemStack("Glyph_Pocket_Terminal"));
            bag.setItemStackForSlot((short)4,new ItemStack("Ingredient_Bar_Gold",7));
            unit.save(world,"startup.lua","""
                assert(turtle.select(9) and turtle.craft(1,"refit"))
                assert(turtle.getItemDetail().name=="Glyph_Gilded_Pocket_Terminal" and turtle.getItemCount(5)==0)
                assert(turtle.drop())
                print("pocket gilded")
                os.pullEvent("desk")
                assert(turtle.craft(1,"refit") and turtle.getItemDetail().name=="Glyph_Gilded_Terminal")
                print("desktop gilded")
                os.pullEvent("tracks")
                assert(turtle.craft(1,"refit") and turtle.getItemDetail().name=="Glyph_Gilded_Rover")
                assert(turtle.getItemCount(7)==0 and turtle.getItemCount(16)==0)
                print("tracks fitted")
                """);
            unit.boot(world,null);
            test.when(()->unit.screen().contains("pocket gilded") || unit.status().equals("Ready"),105,()->{
                check(unit.screen().contains("pocket gilded"),"gild a Pocket for seven Gold Bars / "+report(unit));
                bag.setItemStackForSlot((short)8,new ItemStack("Glyph_Terminal"));
                bag.setItemStackForSlot((short)10,new ItemStack("Ingredient_Bar_Gold",7));
                unit.event("desk");
                test.when(()->unit.screen().contains("desktop gilded") || unit.status().equals("Ready"),95,()->{
                    bag.setItemStackForSlot((short)6,new ItemStack("Ingredient_Bar_Gold",7));
                    bag.setItemStackForSlot((short)15,new ItemStack("Furniture_Crude_Chest_Small"));
                    unit.event("tracks");
                    test.when(()->unit.screen().contains("tracks fitted") || unit.status().equals("Ready"),105,()->{
                        check(unit.screen().contains("tracks fitted"),"gild a Terminal then add tracks and a chest / "+report(unit));
                        unit.powerOff(world);
                    });
                });
            });
        });
    }

    private void refitHardware() {
        int bx=x+7,by=y-11,bz=z+6;
        test.place(bx,by,bz,"Glyph_Quarry_Rover",Direction.UP);
        test.place(bx,by,bz+1,"Glyph_Terminal",Direction.UP);
        test.later(5,()->{
            var unit=GlyphNode.at(world,bx,by,bz);
            var before=GlyphNode.at(world,bx,by,bz+1);
            before.save(world,"startup.lua","""
                assert(turtle.getEquippedLeft().name=="Glyph_Rift_Radio")
                assert(turtle.getEquippedRight().name=="Tool_Pickaxe_Iron")
                assert(peripheral.wrap("left").isWireless() and term.isColour())
                print("refitted drive")
                """);
            int id=before.id();
            var bag=unit.inventory();
            bag.setItemStackForSlot((short)1,new ItemStack("Furniture_Crude_Chest_Small"));
            bag.setItemStackForSlot((short)13,new ItemStack("Ingredient_Bar_Iron",7));
            unit.save(world,"startup.lua","""
                assert(turtle.select(11) and turtle.dig())
                local old=turtle.getItemDetail()
                assert(old.name=="Glyph_Terminal" and old.nbt)
                assert(turtle.craft(0,"Glyph_Rover") and turtle.getItemDetail().nbt==old.nbt)
                assert(turtle.getItemCount(2)==1 and turtle.getItemCount(14)==7)
                assert(turtle.craft(1,"Glyph_Rover") and turtle.getItemDetail().name=="Glyph_Rover")
                assert(turtle.getItemCount(2)==0 and turtle.getItemCount(14)==0)
                print("built chassis")
                os.pullEvent("parts")
                assert(turtle.craft(0,"refit") and turtle.getItemCount(12)==2)
                assert(turtle.craft() and turtle.getLastCraftCount()==1)
                local fitted=turtle.getItemDetail().nbt
                assert(fitted and turtle.getItemCount(10)==0 and turtle.getItemCount(12)==1)
                assert(not turtle.craft(1,"refit") and turtle.getItemDetail().nbt==fitted and turtle.getItemCount(12)==1)
                print("arms fitted")
                os.pullEvent("gold")
                assert(not turtle.craft(1,"refit") and turtle.getItemCount(4)==13)
                print("need a bar")
                os.pullEvent("complete")
                assert(turtle.craft(1,"Glyph_Gilded_Rover") and turtle.getItemDetail().name=="Glyph_Gilded_Rover")
                assert(turtle.getItemCount(4)==0 and turtle.getItemCount(9)==1)
                assert(turtle.place())
                peripheral.wrap("front").turnOn()
                print("made gilded")
                """);
            unit.boot(world,null);
            test.when(()->unit.screen().contains("built chassis") || unit.status().equals("Ready"),145,()->{
                check(unit.screen().contains("built chassis"),"chassis upgrade, dry run and exact payment / "+report(unit));
                bag.setItemStackForSlot((short)9,new ItemStack("Tool_Pickaxe_Iron"));
                bag.setItemStackForSlot((short)11,new ItemStack("Glyph_Rift_Radio",2));
                unit.event("parts");
                test.when(()->unit.screen().contains("arms fitted") || unit.status().equals("Ready"),130,()->{
                    check(unit.screen().contains("arms fitted"),"offset pair of mounts and stacked upgrade rejection / "+report(unit));
                    bag.removeItemStackFromSlot((short)11);
                    bag.setItemStackForSlot((short)3,new ItemStack("Ingredient_Bar_Gold",13));
                    unit.event("gold");
                    test.when(()->unit.screen().contains("need a bar") || unit.status().equals("Ready"),90,()->{
                        bag.setItemStackForSlot((short)8,new ItemStack("Ingredient_Bar_Gold",2));
                        unit.event("complete");
                        test.when(()->{
                            var target=GlyphNode.at(world,bx,by,bz+1);
                            return target!=null && target.screen().contains("refitted drive");
                        },150,()->{
                            var target=GlyphNode.at(world,bx,by,bz+1);
                            check(target!=null && target.id()==id && target.screen().contains("refitted drive") &&
                                unit.screen().contains("made gilded"),"Gilded chassis runs the original Terminal program and both fitted arms / "+
                                report(unit)+" / "+report(target));
                            unit.powerOff(world);
                            if (target!=null) target.powerOff(world);
                        });
                    });
                });
            });
        });
    }

    private void roverEnamel() {
        int bx=x+21,by=y-10,bz=z+23;
        test.place(bx,by,bz,"Glyph_Quarry_Rover",Direction.UP);
        test.place(bx,by,bz+1,"Glyph_Gilded_Rover",Direction.UP);
        test.place(bx,by-1,bz,"Kinetic_Cauldron",Direction.UP);
        test.later(5,()->{
            var quarry=GlyphNode.at(world,bx,by,bz);
            var target=GlyphNode.at(world,bx,by,bz+1);
            target.save(world,"keep.lua","return 723");
            int serial=target.id();
            var bag=quarry.inventory();
            bag.setItemStackForSlot((short)0,new ItemStack("Plant_Petals_Red",2));
            bag.setItemStackForSlot((short)1,new ItemStack("Ingredient_Crystal_Cyan",2));
            bag.setItemStackForSlot((short)2,new ItemStack(LiquidMeasure.WATER));
            quarry.save(world,"startup.lua","""
                assert(turtle.getColour()==nil and turtle.dye())
                assert(turtle.getColor()==colors.red and turtle.getItemCount()==1)
                assert(not turtle.dye() and turtle.getItemCount()==1)
                assert(turtle.select(2) and turtle.place() and turtle.getItemCount()==1)
                local ok,block=turtle.inspect()
                assert(ok and block.rover.colour==colors.cyan and block.rover.finish=="Cyan")
                print("coloured")
                os.pullEvent("pick")
                assert(turtle.select(4) and turtle.dig())
                local before=turtle.getItemDetail(4,true)
                assert(before.rover.colour==colors.cyan and not turtle.placeDown())
                assert(turtle.getItemDetail().nbt==before.nbt)
                assert(turtle.select(3) and turtle.placeDown() and turtle.select(4))
                assert(turtle.placeDown())
                local after=turtle.getItemDetail(4,true)
                assert(before.name==after.name and after.nbt~=before.nbt and after.rover.finish=="Natural")
                assert(not turtle.placeDown() and turtle.place())
                assert(turtle.select(3) and not turtle.placeDown())
                assert(turtle.getEquippedRight().name=="Tool_Pickaxe_Iron")
                print("rinsed")
                """);
            quarry.boot(world,null);
            test.when(()->quarry.screen().contains("coloured") || quarry.status().equals("Ready"),125,()->{
                check(quarry.screen().contains("coloured") && "Coat15Rig0".equals(Blocks.state(world,bx,by,bz)) &&
                    "Coat10Rig0".equals(Blocks.state(world,bx,by,bz+1)),
                    "petals on a Quarry Rover and cyan crystal on its Gilded neighbour / "+report(quarry));
                quarry.event("pick");
                test.when(()->quarry.screen().contains("rinsed") || quarry.status().equals("Ready"),200,()->{
                    var clean=GlyphNode.at(world,bx,by,bz+1);
                    var tank=FluidLookup.find(world,bx,by-1,bz,Direction.UP);
                    check(quarry.screen().contains("rinsed") && clean!=null && clean.id()==serial &&
                        "return 723".equals(clean.file("keep.lua")) && "Rig0".equals(Blocks.state(world,bx,by,bz+1)) &&
                        tank.amount()==750,"rinse one packed Rover with a cup of water, preserving files and serial / "+
                        report(quarry)+" / "+tank.amount());
                    quarry.powerOff(world);
                    bandedRover(quarry,bx,by,bz,serial);
                });
            });
        });
    }

    private void bandedRover(GlyphNode quarry,int bx,int by,int bz,int serial) {
        var bag=quarry.inventory();
        bag.clear();
        bag.setItemStackForSlot((short)1,new ItemStack("Ingredient_Stick"));
        var rainbow=java.util.List.of("Purple","Red","Green","Yellow","Orange","Blue");
        for (short i=0;i<rainbow.size();i++)
            bag.setItemStackForSlot((short)(i+2),new ItemStack("Plant_Petals_"+rainbow.get(i)));
        quarry.save(world,"startup.lua","""
            assert(turtle.select(1) and turtle.dig())
            assert(turtle.craft(0,"refit") and turtle.getItemCount(2)==1)
            assert(turtle.craft(1,"refit"))
            local changed=turtle.getItemDetail(1,true)
            assert(changed.rover.bands=="Rainbow" and changed.rover.finish=="Natural")
            for n=2,8 do assert(turtle.getItemCount(n)==0) end
            assert(turtle.place())
            print("new bands")
            os.pullEvent("band_paint")
            assert(turtle.select(2) and turtle.place())
            local ok,d=turtle.inspect()
            assert(ok and d.rover.bands=="Rainbow" and d.rover.colour==colors.lightBlue)
            print("blue bands")
            os.pullEvent("band_rinse")
            assert(turtle.select(1) and turtle.dig() and turtle.placeDown())
            local clean=turtle.getItemDetail(1,true).rover
            assert(clean.bands=="Rainbow" and clean.finish=="Natural" and turtle.place())
            print("kept bands")
            """);
        quarry.boot(world,null);
        // Fast interpreter replies can reach the screen before the next native rig update.
        // Require both observations within the same deadline before repainting the body.
        test.when(()->quarry.screen().contains("new bands") &&
                "Coat17Rig0".equals(Blocks.state(world,bx,by,bz+1)),180,()->{
            check(quarry.screen().contains("new bands") && "Coat17Rig0".equals(Blocks.state(world,bx,by,bz+1)),
                "six pigments and a stick fit bands in any order / "+report(quarry));
            bag.setItemStackForSlot((short)1,new ItemStack("Plant_Petals_Azure"));
            quarry.event("band_paint");
            test.when(()->quarry.screen().contains("blue bands") &&
                    "Coat21Rig0".equals(Blocks.state(world,bx,by,bz+1)),120,()->{
                check(quarry.screen().contains("blue bands") && "Coat21Rig0".equals(Blocks.state(world,bx,by,bz+1)),
                    "repaint an already decorated Rover and inspect both layers / "+report(quarry));
                quarry.event("band_rinse");
                test.when(()->quarry.screen().contains("kept bands") &&
                        "Coat17Rig0".equals(Blocks.state(world,bx,by,bz+1)),150,()->{
                    var restored=GlyphNode.at(world,bx,by,bz+1);
                    check(quarry.screen().contains("kept bands") && restored!=null && restored.id()==serial &&
                        "return 723".equals(restored.file("keep.lua")) && "Coat17Rig0".equals(Blocks.state(world,bx,by,bz+1)),
                        "rinse without losing bands, files or serial / "+report(quarry));
                    quarry.powerOff(world);
                });
            });
        });
    }

    @SuppressWarnings("deprecation")
    private void gildedArmour() {
        // Stay in the loaded test section, clear of the devices at workshop level.
        int bx=x+12,by=y-11,bz=z+15;
        test.place(bx-1,by,bz,"Glyph_Gilded_Rover",Direction.UP);
        test.place(bx+1,by,bz,"Glyph_Terminal",Direction.UP);
        test.later(5,()->{
            var rover=GlyphNode.at(world,bx-1,by,bz);
            var terminal=GlyphNode.at(world,bx+1,by,bz);
            if (rover==null || terminal==null) {
                check(false,"blast fixtures did not load");
                return;
            }
            terminal.save(world,"keep.lua","return 872");
            int savedSerial=terminal.id();
            rover.inventory().addItemStackToSlot((short)0,new ItemStack("Glyph_Radio"),true,true);
            rover.inventory().addItemStackToSlot((short)1,new ItemStack("Glyph_Ink",7),true,true);
            rover.save(world,"startup.lua","""
                assert(turtle.equipLeft())
                print("ready for shock")
                os.pullEvent("after")
                assert(turtle.getEquippedLeft().name=="Glyph_Radio" and turtle.getItemCount(2)==7)
                print("still here")
                """);
            rover.boot(world,null);
            test.when(()->rover.screen().contains("ready for shock") || rover.status().equals("Ready"),110,()->{
                int serial=rover.id();
                var blast=ExplosionConfig.CODEC.decode(BsonDocument.parse("""
                    {"DamageEntities":false,"DamageBlocks":true,"BlockDamageRadius":3,
                     "BlockDropChance":1.0,"DetonateExplosiveBlocks":true,
                     "ItemTool":{"Specs":[{"GatherType":"Benches","Power":2.5}]}}
                    """));
                ExplosionUtils.performExplosion(Damage.NULL_SOURCE,new Vector3d(bx+.5,by+.5,bz+.5),new Rotation3f(),
                    blast,null,world.getEntityStore().getStore(),world.getChunkStore().getStore());
                // Items move with the explosion. Collect on every tick while the spatial
                // index settles and keep counting even after the first drop is found.
                var bag=new SimpleItemContainer((short)8);
                var first=new Vector3d(bx-4,by-6,bz-4);
                var last=new Vector3d(bx+5,by+5,bz+5);
                var port=ContainerPort.of(bag);
                var counts=new java.util.ArrayList<Integer>();
                for (int tick=1;tick<10;tick++)
                    test.later(tick,()->counts.add(DroppedItems.collect(world,first,last,port)));
                test.later(10,()->{
                    counts.add(DroppedItems.collect(world,first,last,port));
                    var dropped=Containers.stacks(bag);
                    var item=dropped.size()==1?dropped.getFirst():null;
                    var saved=item!=null && item.getMetadata()!=null?item.getMetadata().getDocument("GlyphDrive",null):null;
                    check(GlyphNode.at(world,bx+1,by,bz)==null && item!=null && item.getQuantity()==1 &&
                        item.getItemId().equals("Glyph_Terminal") && saved!=null && saved.getNumber("Serial").intValue()==savedSerial &&
                        saved.getArray("Files").equals(org.bson.BsonArray.parse("[\"keep.lua\",\"return 872\"]")),
                        "native blast drops just one Terminal with its drive / block "+
                            Blocks.type(world,bx+1,by,bz).getId()+" ticks "+counts+" drops "+dropped);
                    var survived=GlyphNode.at(world,bx-1,by,bz);
                    check(survived==rover && survived.id()==serial && "Rig6".equals(Blocks.state(world,bx-1,by,bz)),
                        "same active Gilded Rover, serial and Radio rig survive native blast / "+report(survived));
                    if (survived==null) return;
                    survived.event("after");
                    test.when(()->survived.screen().contains("still here"),55,()->{
                        check(survived.screen().contains("still here"),"same program, cargo and fitted Radio after blast / "+report(survived));
                        survived.powerOff(world);
                    });
                });
            });
        });
    }

    private void splitDisplay() {
        int cy=y+3, cz=z+19;
        for (int i=21;i<=25;i++) test.place(x+i,cy,cz,i==21 || i==25?"Glyph_Terminal":"Glyph_Gilded_Display",Direction.UP);
        test.later(4,()->{
            var left=GlyphNode.at(world,x+21,cy,cz);
            var right=GlyphNode.at(world,x+25,cy,cz);
            String exercise="""
                local side='%s'
                local m=assert(peripheral.wrap(side))
                local function size(w,h)
                    local a,b=m.getSize()
                    assert(a==w and b==h, a.." by "..b)
                end
                size(29,5)
                assert(not pcall(m.setTextScale,0/0) and not pcall(m.setTextScale,.49))
                if side=="right" then
                    m.setCursorPos(9,1) m.write("1234567890AB")
                end
                print("connected")
                assert(select(2,os.pullEvent("monitor_resize"))==side)
                size(7,5)
                m.setCursorPos(1,1) m.write(side)
                print("split")
                assert(select(2,os.pullEvent("monitor_resize"))==side)
                size(29,5)
                if side=="right" then
                    m.setCursorPos(29,5) m.write("Z")
                end
                print("rejoined")
                if side=="right" then
                    os.pullEvent("first")
                    m.setCursorPos(7,2)
                    m.setTextColour(colors.cyan)
                    m.setBackgroundColor(colors.brown)
                    m.setCursorBlink(true)
                    m.setPaletteColour(colors.red,0xace123)
                    m.write("Gate!")
                    print("gate")
                    os.pullEvent("finish")
                    assert(colors.packRGB(m.getPaletteColor(colors.green))==0x529de6)
                    local x,y=m.getCursorPos()
                    assert(x==4 and y==5 and not m.getCursorBlink())
                    m.setCursorPos(0,5) m.write("xO")
                    print("shared")
                else
                    os.pullEvent("second")
                    local x,y=m.getCursorPos()
                    assert(x==12 and y==2 and m.getCursorBlink())
                    assert(m.getTextColor()==colors.cyan and m.getBackgroundColour()==colors.brown)
                    assert(colors.packRGB(m.getPaletteColor(colors.red))==0xace123)
                    m.write(" open")
                    m.setCursorPos(8,2) m.write(" ")
                    m.setPaletteColor(colors.green,0x529de6)
                    m.scroll(1)
                    m.setCursorPos(1,5) m.blit("xK!","B40","fff")
                    m.setCursorBlink(false)
                    print("painted")
                end
                local _,detached=os.pullEvent("peripheral_detach")
                assert(detached==side and not peripheral.isPresent(side))
                local function absent(...) return select("#",...)==1 and (...)==nil end
                assert(absent(m.clear()) and absent(m.isColour()))
                assert(absent(m.write("hidden")) and absent(m.blit("X","0","f")))
                assert(absent(m.getSize()) and absent(m.setCursorPos(11,2)))
                print("locked")
                local _,restored=os.pullEvent("peripheral")
                assert(restored==side)
                m=assert(peripheral.wrap(side))
                size(29,5)
                local cx,cy=m.getCursorPos()
                assert(cx==2 and cy==5 and colors.packRGB(m.getPaletteColor(colors.red))==0xace123)
                print("visible again")
                """;
            left.save(world,"startup.lua",exercise.formatted("right"));
            right.save(world,"startup.lua",exercise.formatted("left"));
            left.boot(world,null);
            right.boot(world,null);
            var west=GlyphNode.at(world,x+22,cy,cz);
            var east=GlyphNode.at(world,x+24,cy,cz);
            test.when(()->left.screen().contains("connected") && right.screen().contains("connected") &&
                    east.screen().startsWith("B"),140,()->{
                check(west.screen().startsWith("        1") && GlyphNode.at(world,x+23,cy,cz).screen().startsWith("234567890A")
                    && east.screen().startsWith("B"),"29 columns across three unequal Display tiles / "+report(left)+" / "+report(right));
                test.place(x+23,cy,cz,"air",Direction.UP);
                test.when(()->west.screen().startsWith("right") && east.screen().startsWith("left") &&
                        left.screen().contains("split") && right.screen().contains("split"),70,()->{
                    check(west.screen().startsWith("right  ") && east.screen().startsWith("left   ") &&
                        left.screen().contains("split") && right.screen().contains("split"),
                        "independent 7 by 5 Displays after breaking centre / "+report(left)+" / "+report(right));
                    test.place(x+23,cy,cz,"Glyph_Gilded_Display",Direction.UP);
                    test.when(()->east.screen().endsWith("Z") && left.screen().contains("rejoined") &&
                            right.screen().contains("rejoined"),70,()->{
                        check(west.screen().isBlank() && east.screen().strip().equals("Z") &&
                            left.screen().contains("rejoined") && right.screen().contains("rejoined"),
                            "replaced centre clears and rejoins both running Display clients / "+report(left)+" / "+report(right));
                        checkDisplayWriters(left,right,west,GlyphNode.at(world,x+23,cy,cz),east);
                    });
                });
            });
        });
    }

    private void checkDisplayWriters(GlyphNode left,GlyphNode right,GlyphNode west,GlyphNode centre,GlyphNode east) {
        left.event("first");
        test.when(()->left.screen().contains("gate"),60,()->{
            check(west.screen().contains("Gat") && centre.screen().contains("e!") && east.screen().endsWith("Z"),
                "first writer crosses a tile with the cursor on the middle Display / "+report(left));
            right.event("second");
            test.when(()->right.screen().contains("painted"),65,()->{
                check(west.screen().startsWith("      G t") && centre.screen().startsWith("e! open") &&
                    east.screen().lines().toList().get(3).endsWith("Z") && west.screen().contains("xK!"),
                    "second writer inherits cursor, blink, colours and palette, erases one cell and scrolls / "+report(right));
                left.event("finish");
                test.when(()->left.screen().contains("shared"),60,()->{
                    check(west.screen().contains("OK!") && centre.screen().startsWith("e! open") &&
                        west.palette().equals(east.palette()) && west.palette().contains("529de6ace123"),
                        "first writer clips across left edge while preserving other client's cells and palette / "+report(left));
                    var claim=MachinePermissions.register(c->c.world()==world && c.x()==x+23 && c.y()==y+3 && c.z()==z+19
                        ?MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
                    test.when(()->left.screen().contains("locked") && right.screen().contains("locked"),85,()->{
                        claim.close();
                        check(left.screen().contains("locked") && right.screen().contains("locked") &&
                            west.screen().contains("OK!") && centre.screen().startsWith("e! open"),
                            "claim on middle Display detaches both ports without clearing any tile / "+report(left)+" / "+report(right));
                        test.when(()->left.screen().contains("visible again") && right.screen().contains("visible again"),85,()->{
                            check(left.screen().contains("visible again") && right.screen().contains("visible again") &&
                                west.screen().contains("OK!") && east.screen().lines().toList().get(3).endsWith("Z"),
                                "both clients recover cursor, palette and words after claim release / "+report(left)+" / "+report(right));
                            left.powerOff(world);
                            right.powerOff(world);
                        });
                    });
                });
            });
        });
    }

    private void pressFaces() {
        var high=node(26,8);
        var low=GlyphNode.at(world,x+26,y-2,z+8);
        var ink=new ItemStack("Glyph_Ink");
        var paper=new ItemStack("Glyph_Paper");
        for (var face:Direction.ALL) {
            var port=ItemLookup.find(world,x+26,y-1,z+8,face);
            boolean top=face==Direction.UP,below=face==Direction.DOWN;
            check(port!=null && port.canInsert()!=below && port.insert(ink,true)==(top || below?0:1) &&
                port.insert(paper,true)==(top?1:0) && port.outputsOnly().canExtract()==below,
                "Press physical face "+face);
        }
        var input=ItemLookup.find(world,x+26,y-1,z+8,Direction.WEST);
        check(input.insert(ink,false)==1 && ItemStack.isEmpty(input.outputsOnly().extract(1,s->true,true)),
            "Press takes Ink through side and protects it from general collection");
        insert(26,8,"Glyph_Paper",1);
        insert(26,8,"Glyph_Ink",1);
        var itemProbe=Details.registerItems("testPaper",stack->{
            if (!stack.getItemId().equals("Glyph_Paper")) return null;
            var info=new com.google.gson.JsonObject();
            info.addProperty("sheets",stack.getQuantity());
            return info;
        });
        var blockProbe=Details.registerBlocks("testTray",(w,i,j,k,type)->{
            if (w!=world || i!=x+26 || j!=y-1 || k!=z+8) return null;
            var info=new com.google.gson.JsonObject();
            info.addProperty("sided",true);
            return info;
        });
        boolean rejected=false;
        try {
            Details.registerItems("name",stack->null).close();
        } catch (IllegalArgumentException expected) { rejected=true; }
        check(rejected,"detail providers cannot replace core fields");
        high.save(world,"startup.lua","""
            local found,tray=turtle.inspectDown()
            assert(found and tray.testTray.sided)
            assert(turtle.getItemDetail().testPaper==nil and turtle.getItemDetail(1,true).testPaper.sheets==1)
            assert(turtle.getItemDetail(2,true).testPaper==nil)
            assert(turtle.dropDown())
            assert(turtle.select(2))
            local ok,why=turtle.dropDown()
            assert(not ok and why=="No space for items" and turtle.getItemCount()==1)
            local p=peripheral.wrap("bottom")
            assert(p.getItemDetail(2).testPaper.sheets==1 and p.list()[2].testPaper==nil)
            assert(p.getPaperLevel()==1 and p.getInkLevel()==1 and p.newPage())
            p.write("Under the press")
            assert(p.endPage())
            local printout=p.getItemDetail(8).printout
            assert(printout.pages==1 and not printout.bound and printout.text==nil)
            local found,reason=turtle.suckDown()
            assert(not found and reason=="No items to take")
            print("page below")
            """);
        high.boot(world,null);
        test.when(()->high.screen().contains("page below") || high.status().equals("Ready"),180,()->{
            itemProbe.close();
            blockProbe.close();
            check(high.screen().contains("page below"),"Rover above Press supplies paper only, inspects add-on fields and printed sheet / "+report(high));
            high.powerOff(world);
            low.save(world,"startup.lua","""
                local ok,tray=turtle.inspectUp()
                assert(ok and not tray.testTray)
                assert(turtle.suckUp() and turtle.getItemDetail().name=="Glyph_Print")
                local page=turtle.getItemDetail(1,true)
                assert(page.nbt and page.printout.pages==1 and not page.printout.bound and not turtle.getItemDetail().printout)
                local ok,why=turtle.suckUp()
                assert(not ok and why=="No items to take")
                assert(not turtle.dropUp() and turtle.getItemCount()==1)
                print("page collected")
                """);
            low.boot(world,null);
            test.when(()->low.screen().contains("page collected") || low.status().equals("Ready"),115,()->{
                check(low.screen().contains("page collected"),"Rover below Press collects output only / "+report(low));
                low.powerOff(world);
            });
        });
    }

    private void roverActions(Runnable done) {
        var hauler=node(5,20);
        var farmer=node(8,20);
        var hand=node(11,20);
        check(Fluids.set(world,x+5,y-1,z+20,"Lava_Source",1),"set source under Rover");
        check(Fluids.set(world,x+5,y+1,z+20,"Water_Source",1),"set water above Rover");
        check(Fluids.set(world,x+5,y,z+21,"Water_Source",1),"set water in Rover path");
        insert(5,20,FluidContainers.EMPTY,2);
        insert(5,20,LiquidMeasure.BUCKET,1);
        insert(5,20,"Glyph_Copper_Sign",1);
        insert(11,20,"Ingredient_Charcoal",2);
        for (short slot=1;slot<16;slot++)
            hand.inventory().setItemStackForSlot(slot,new ItemStack("Rock_Stone",1));
        for (short slot=3;slot<16;slot++)
            hauler.inventory().setItemStackForSlot(slot,new ItemStack(slot==3?"Ingredient_Charcoal":"Rock_Stone",1));
        int[] uses=new int[1];
        var action=MachineUse.register("glyph:test",MachineUse.Trigger.ITEM,Set.of("Ingredient_Charcoal"),new MachineUse.Handler(){
            @Override public MachineUse.Offer preview(MachineUse.Site site) {
                if (site.world()!=world || site.x()!=x+11 || site.z()!=z+21 || !site.target().getId().equals("Rock_Stone")) return null;
                return new MachineUse.Offer("mark","Make a mark",MachineUse.Cost.CONSUME,new ItemStack("Glyph_Ink"));
            }
            @Override public boolean use(MachineUse.Site site,MachineUse.Offer offer,java.util.UUID builder) {
                uses[0]++;
                return true;
            }
        });
        var claim=MachinePermissions.register(c->c.world()==world && (c.product().equals("glyph:test/mark")
            || c.x()==x+5 && c.kind()==MachinePermissions.Kind.BREAK && c.product().equals("Lava"))
            ?MachinePermissions.Decision.DENY:MachinePermissions.Decision.PASS);
        boot(5,20,"""
            local below,lava=turtle.inspectDown()
            assert(below and lava.name=="Lava" and lava.tags.Fluid and lava.tags.Source)
            assert(lava.fluid.source and lava.state.level==0 and not turtle.detectDown())
            local ok,why=turtle.placeDown()
            assert(not ok and why=="Protected" and turtle.getItemCount()==2,why)
            print("lava protected")
            os.pullEvent("permit")
            assert(not turtle.placeDown() and turtle.getItemCount()==2)
            assert(turtle.select(16) and turtle.transferTo(15) and turtle.select(1))
            assert(turtle.placeDown() and turtle.getItemCount()==1)
            assert(turtle.select(16) and turtle.getItemDetail().name=="Infinite_Canister_Lava")
            assert(turtle.placeDown() and turtle.getItemDetail().name=="Infinite_Canister")
            assert(turtle.placeDown() and turtle.getFuelValue()==1000)
            assert(turtle.refuel(0) and turtle.getFuelLevel()==0)
            assert(shell.run("refuel --selected 1") and turtle.getFuelLevel()==1000)
            assert(turtle.getSelectedSlot()==16 and turtle.getItemDetail().name=="Infinite_Canister")
            assert(turtle.getItemCount(4)==1 and turtle.getFuelValue(4)==80)
            print("single canister")
            local found,reason=turtle.inspectDown()
            assert(not found and reason=="No block to inspect")
            print("lava returned")
            local above,water=turtle.inspectUp()
            assert(above and water.name=="Water" and water.material=="Liquid" and water.state.level==0)
            assert(water.fluid.variant=="Water_Source" and water.fluid.level>0)
            assert(turtle.select(2) and turtle.placeUp())
            assert(turtle.getItemDetail().name=="*Container_Bucket_State_Filled_Water")
            assert(turtle.placeUp() and turtle.getItemDetail().name=="Container_Bucket")
            assert(not turtle.detect() and turtle.forward() and turtle.back())
            assert(turtle.select(3) and turtle.place("River"))
            local found,sign=turtle.inspect()
            assert(found and sign.name=="Glyph_Copper_Sign" and sign.state.waterlogged)
            assert(sign.fluid.name=="Water" and sign.fluid.source and not turtle.compare())
            assert(turtle.dig() and turtle.getItemDetail().name=="Glyph_Copper_Sign")
            print("wet sign")
            assert(turtle.getFuelLevel()==998)
            print("water returned")
            """);
        boot(8,20,"""
            assert(not turtle.dig("left") and turtle.dig("right"))
            assert(turtle.digDown() and turtle.turnRight())
            local ok,why=turtle.dig()
            assert(not ok and why=="Nothing to dig here",why)
            print("beds ready")
            """);
        boot(11,20,"""
            local ok,why=turtle.place()
            assert(not ok and why=="Protected",why)
            print("use protected")
            os.pullEvent("permit")
            assert(not turtle.place() and turtle.getItemCount()==2)
            assert(turtle.select(16) and turtle.transferTo(15) and turtle.select(1))
            assert(turtle.place() and turtle.getItemCount()==1)
            assert(turtle.getItemDetail(16).name=="Glyph_Ink")
            print("hand ok")
            """);
        test.when(()->hand.screen().contains("use protected") && hauler.screen().contains("lava protected"),85,()->{
            claim.close();
            check(uses[0]==0 && hand.screen().contains("use protected"),"denied physical action / "+report(hand));
            check(hauler.screen().contains("lava protected") && Fluids.isSource(Fluids.fluid(world,x+5,y-1,z+20)),
                "protected source and container intact / "+report(hauler));
            hand.event("permit");
            hauler.event("permit");
            test.when(()->node(5,20)!=null && node(5,20).status().equals("Ready") && hand.status().equals("Ready") &&
                    farmer.status().equals("Ready"),175,()->{
                action.run();
                var unit=node(5,20);
                check(uses[0]==1 && hand.screen().contains("hand ok"),"registered hand action pays and returns once / "+report(hand));
                check(farmer.screen().contains("beds ready") && Blocks.type(world,x+8,y,z+21).getId().equals("Soil_Dirt_Tilled")
                    && Blocks.type(world,x+8,y-2,z+20).getId().equals("Soil_Dirt_Tilled")
                    && Blocks.type(world,x+6,y,z+20).getId().equals("Soil_Dirt"),"side-specific hoe and reach / "+report(farmer));
                check(unit!=null && unit.screen().contains("single canister"),"single canister leaves spare charcoal / "+report(unit));
                check(unit!=null && unit.screen().contains("lava returned") && Fluids.fluid(world,x+5,y-1,z+20)==null,
                    "scoop, pour, refuel and return empty canister / "+report(unit));
                check(unit!=null && unit.screen().contains("water returned") && Fluids.isSource(Fluids.fluid(world,x+5,y+1,z+20))
                    && Fluids.isSource(Fluids.fluid(world,x+5,y,z+21)),"bucket, water crossing and wet hardware / "+report(unit));
                check(unit!=null && unit.screen().contains("wet sign"),"inspect liquid sources, empty space and a waterlogged sign / "+report(unit));
                if (unit!=null) unit.powerOff(world);
                farmer.powerOff(world);
                hand.powerOff(world);
                toolWear(done);
            });
        });
    }

    private void toolWear(Runnable done) {
        var unit=node(15,20);
        var bag=unit.inventory();
        var mark=com.hypixel.hytale.codec.Codec.BOOLEAN;
        String key="GlyphTestTemper";
        var rule=RoverTools.register("Tool_Pickaxe_Copper",RoverTools.Type.PICK,RoverTools.Wear.WHEN_MODIFIED,
            item->Boolean.TRUE.equals(item.getFromMetadataOrNull(key,mark)));
        bag.setItemStackForSlot((short)0,new ItemStack("Tool_Pickaxe_Wood").withDurability(2));
        bag.setItemStackForSlot((short)1,new ItemStack("Tool_Pickaxe_Iron").withDurability(1));
        bag.setItemStackForSlot((short)2,new ItemStack("Tool_Pickaxe_Copper"));
        bag.setItemStackForSlot((short)3,new ItemStack("Tool_Pickaxe_Copper").withMetadata(key,mark,true));
        boot(15,20,"""
            assert(turtle.equipLeft())
            local wood=turtle.getEquippedLeft()
            assert(wood.maxDamage-wood.damage==2)
            assert(not turtle.digUp("left") and turtle.getEquippedLeft().damage==wood.damage)
            assert(turtle.dig("left") and turtle.getEquippedLeft().damage==wood.damage+1)
            assert(turtle.digDown() and not turtle.getEquippedLeft())
            print("worn out")
            assert(turtle.select(2) and not turtle.equipRight())
            assert(turtle.select(3) and turtle.equipRight())
            assert(turtle.turnRight() and turtle.dig("right"))
            assert(turtle.getEquippedRight().damage==0)
            assert(turtle.select(4) and turtle.equipRight())
            assert(turtle.turnRight() and turtle.turnRight() and turtle.dig())
            assert(turtle.getEquippedRight().damage==1)
            assert(turtle.select(16) and turtle.unequipRight())
            print("temper ok")
            """);
        // Ten 0.4-second cooldowns precede the last tool change, in addition to boot and file reads.
        test.when(()->unit.status().equals("Ready") || unit.screen().contains("temper ok"),world.getTps()*8,()->{
            rule.close();
            var stack=bag.getItemStack((short)15);
            check(unit.screen().contains("worn out") && Blocks.isClear(Blocks.type(world,x+15,y-1,z+20)),
                "only successful strokes wear down a wooden pick and final stroke removes it / "+report(unit));
            check(unit.screen().contains("temper ok") && !ItemStack.isEmpty(stack)
                && Boolean.TRUE.equals(stack.getFromMetadataOrNull(key,mark))
                && stack.getDurability()==stack.getMaxDurability()-1,
                "add-on tool wear respects modifiers and preserves them on removal / "+report(unit));
            unit.powerOff(world);
            lift(done);
        });
    }

    private void lift(Runnable done) {
        var config=world.getWorldConfig();
        boolean frozen=config.isAllNPCFrozen();
        config.setIsAllNPCFrozen(true);
        var store=world.getEntityStore().getStore();
        int rx=x+19,rz=z+4;
        var start=node(19,4);
        insert(19,4,"Ingredient_Charcoal",1);
        var passenger=NPCPlugin.get().spawnNPC(store,"Chicken",null,new Vector3d(rx+.5,y+1.02,rz+.5),new Rotation3f());
        if (!test.expect(passenger!=null,"Glyph / created passenger")) {
            config.setIsAllNPCFrozen(frozen);
            combat(done);
            return;
        }
        var bird=passenger.first();
        test.later(8,()->{
            var before=store.getComponent(bird,TransformComponent.getComponentType()).getPosition().y();
            boot(19,4,"""
                assert(turtle.refuel())
                local ok,reason=turtle.up()
                assert(not ok and reason=="Movement obstructed",reason)
                assert(turtle.getFuelLevel()==80)
                print("ceiling")
                os.pullEvent("clear")
                assert(turtle.up())
                print("lifted")
                os.pullEvent("return")
                assert(turtle.down() and turtle.forward())
                local moved,why=turtle.forward()
                assert(not moved and why=="Movement obstructed")
                assert(turtle.getFuelLevel()==77)
                print("path cleared")
                """);
            test.when(()->start.screen().contains("ceiling") || start.status().equals("Ready"),85,()->{
                check(start.screen().contains("ceiling") && start.fuel()==80 && node(19,4)==start,
                    "blocked Rover lift preserves position and fuel / "+report(start));
                test.place(rx,y+2,rz,"air",Direction.UP);
                start.event("clear");
                test.when(()->{
                    var raised=GlyphNode.at(world,rx,y+1,rz);
                    return raised!=null && raised.screen().contains("lifted") || start.status().equals("Ready");
                },65,()->{
                    var raised=GlyphNode.at(world,rx,y+1,rz);
                    var after=bird.isValid()?store.getComponent(bird,TransformComponent.getComponentType()).getPosition().y():0;
                    check(raised!=null && raised.fuel()==79 && raised.id()==start.id() && after-before>.72,
                        "Rover lifts passenger with clear headroom / "+before+" -> "+after+" / "+report(raised==null?start:raised));
                    if (bird.isValid()) store.removeEntity(bird,RemoveReason.REMOVE);
                    config.setIsAllNPCFrozen(frozen);
                    if (raised!=null) raised.event("return");
                    test.when(()->node(19,5)!=null && node(19,5).screen().contains("path cleared"),95,()->{
                        var moved=node(19,5);
                        check(moved!=null && moved.screen().contains("path cleared") && moved.id()==start.id()
                            && Blocks.type(world,rx,y,rz+2).getId().equals("Rock_Stone"),
                            "Rover replaces light grass and stops at a wall / "+report(moved==null?node(19,4):moved));
                        if (moved!=null) moved.powerOff(world);
                        combat(done);
                    });
                });
            });
        });
    }

    private void combat(Runnable done) {
        var config=world.getWorldConfig();
        boolean frozen=config.isAllNPCFrozen();
        config.setIsAllNPCFrozen(true);
        var store=world.getEntityStore().getStore();
        test.place(x+21,y-1,z+10,"Rock_Stone",Direction.UP);
        var target=NPCPlugin.get().spawnNPC(store,"Chicken",null,new Vector3d(x+21.5,y+.05,z+10.5),new Rotation3f());
        if (!test.expect(target!=null,"Glyph / created adjacent test NPC")) {
            config.setIsAllNPCFrozen(frozen);
            chat(done);
            return;
        }
        var npc=target.first();
        var unit=node(21,9);
        test.later(5,()->{
            var stats=store.getComponent(npc,EntityStatMap.getComponentType());
            int health=DefaultEntityStatTypes.getHealth();
            // Start at full health so regeneration cannot mask a blocked or landed hit.
            stats.maximizeStatValue(health);
            float before=stats.get(health).get();
            int[] calls={0};
            var protect=MachinePermissions.register(c->{
                if (c.world()==world && c.kind()==MachinePermissions.Kind.ATTACK && c.x()==x+21 && c.z()==z+10) {
                    calls[0]++;
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            boot(21,9,"""
                assert(not turtle.attack("left"))
                local ok,reason=turtle.attack("right")
                assert(not ok and reason=="Protected")
                print("blocked strike")
                os.pullEvent("unlocked")
                assert(turtle.attack("right"))
                print("strike landed")
                """);
            test.when(()->unit.screen().contains("blocked strike"),60,()->{
                protect.close();
                check(calls[0]==1 && before==stats.get(health).get() && unit.screen().contains("blocked strike"),
                    "Gilded Rover checks tool side and attack permission / "+report(unit)+
                    " calls "+calls[0]+" HP "+before+" -> "+stats.get(health).get());
                unit.event("unlocked");
                boolean[] swung={false};
                test.when(()->{
                    float frame=BlockFrames.of(world).frame(x+21,y,z+9);
                    swung[0]|=frame%256>64 && frame%256<95;
                    return swung[0] && unit.screen().contains("strike landed");
                },60,()->{
                    check(swung[0] && unit.screen().contains("strike landed") && before-stats.get(health).get()==11,
                        "right sword animation and NPC damage / "+report(unit)+" HP "+before+" -> "+stats.get(health).get());
                    new GlyphToolTests(test,world,unit,x+21,y,z+9).run(stats,npc,()->{
                        unit.powerOff(world);
                        if (npc.isValid()) store.removeEntity(npc,RemoveReason.REMOVE);
                        config.setIsAllNPCFrozen(frozen);
                        new GlyphEncounterTests(test,world,x+20,y-24,z+1).run(()->chat(done));
                    });
                });
            });
        });
    }

    private void chat(Runnable done) {
        var host=station(0);
        var ada=station(1);
        var ben=station(2);
        host.save(world,"startup.lua","shell.run('chat host orchard')");
        host.boot(world,null);
        test.when(()->host.screen().contains("Hosting\torchard"),150,()->{
            check(host.screen().contains("Hosting\torchard"),"chat room is hosting before the guests arrive / "+report(host));
            ada.save(world,"startup.lua","shell.run('chat join orchard Ada') assert(not rednet.isOpen()) print('logged out')");
            ben.save(world,"startup.lua","shell.run('chat join orchard Ben')");
            ada.boot(world,null);
            ben.boot(world,null);
            test.when(()->ada.screen().contains("Ada joined") && ben.screen().contains("Ben joined"),60,()->{
                ada.event("line","Hello orchard");
                test.when(()->ben.screen().contains("<Ada> Hello orchard"),45,()->{
                    check(ben.screen().contains("<Ada> Hello orchard"),"chat host, lookup and delivery / "+report(ben));
                    chatKeys(host,ada,ben,done);
                });
            });
        });
    }

    private void chatKeys(GlyphNode host,GlyphNode ada,GlyphNode ben,Runnable done) {
        ada.event("key","265","false");
        ada.event("char","!");
        ben.event("line","/me waves");
        test.when(()->ada.screen().contains("* Ben waves") && ada.screen().contains("> Hello orchard!"),55,()->{
            check(ada.screen().contains("* Ben waves") && ada.screen().contains("> Hello orchard!"),
                "chat draft recalled during an incoming message / "+report(ada));
            ada.event("key","257","false");
            ada.event("line","/help");
            test.when(()->ben.screen().contains("<Ada> Hello orchard!") && ada.screen().contains("/logout"),55,()->{
                check(ben.screen().contains("<Ada> Hello orchard!") && !ben.screen().contains("/logout") &&
                    ada.screen().contains("/logout") && host.screen().contains("2 users connected"),
                    "chat keyboard delivery and private help / "+report(ben));
                ada.event("line","/nick River");
                ada.event("line","/users");
                test.when(()->ada.screen().contains("Online: Ben, River"),50,()->{
                    check(ada.screen().contains("Online: Ben, River"),"chat nickname and online list / "+report(ada));
                    ada.event("line","/logout");
                    test.when(()->ada.screen().contains("logged out") && ben.screen().contains("River left"),45,()->{
                        check(ada.screen().contains("logged out") && ben.screen().contains("River left"),
                            "chat leave and close owned channel / "+report(ada));
                        host.event("terminate");
                        test.when(()->ben.screen().contains("Disconnected."),60,()->{
                            check(ben.screen().contains("Room closed") && ben.screen().contains("Disconnected."),
                                "chat host stop notifies remaining guest / "+report(ben));
                            for (int i=0;i<3;i++) station(i).powerOff(world);
                            visit(done);
                        });
                    });
                });
            });
        });
    }

    private static final class AudioPackets {
        volatile boolean file,ogg,event,play,cancelledPlayed;
        volatile long started,preloaded;
        volatile boolean harp,flute,high;
        final int harpId=voice("Harp"),fluteId=voice("Flute"),bellId=voice("Bell");
        static int voice(String name) {
            return com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent.getAssetMap()
                .getIndexOrDefault("SFX_Glyph_Note_"+name,-1);
        }
        volatile int buffers;
        private int index=-1;
        void inspect(com.hypixel.hytale.protocol.Packet packet) {
            if (packet instanceof com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D effect) {
                if (effect.soundEventIndex==harpId && effect.volumeModifier==.25f && effect.pitchModifier==1.25f) harp=true;
                if (effect.soundEventIndex==fluteId && Math.abs(effect.pitchModifier-Math.pow(2,.5/12))<.0001) flute=true;
                if (effect.soundEventIndex==bellId && effect.pitchModifier==2f && effect.volumeModifier==3f) high=true;
            }
            if (packet instanceof com.hypixel.hytale.protocol.packets.setup.AssetInitialize init &&
                init.asset.name.startsWith("Sounds/Infinite/Glyph/Live") && init.size>3000) {
                file=true;
                if (++buffers==2) preloaded=System.nanoTime();
            }
            if (file && packet instanceof com.hypixel.hytale.protocol.packets.setup.AssetPart part &&
                part.part.length>3000 && part.part[0]=='O' && part.part[1]=='g' && part.part[2]=='g' && part.part[3]=='S')
                ogg=true;
            if (ogg && packet instanceof com.hypixel.hytale.protocol.packets.assets.UpdateSoundEvents update)
                update.soundEvents.forEach((id,s)->{
                    if (s.id.startsWith("SFX_Glyph_Stream_") && s.layers[0].files[0].endsWith(".ogg")) {
                        index=id;
                        event=true;
                    }
                });
            if (event && packet instanceof com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D sound &&
                sound.soundEventIndex==index) {
                if (sound.volumeModifier==.4f) { play=true; started=System.nanoTime(); }
                if (sound.volumeModifier==.35f) cancelledPlayed=true;
            }
        }
    }

    /** Temporary, read-only Kinetic settings query by the test world's simulated visitor. */
    private void offlineOperator(GlyphNode terminal,PretendPlayer visitor,Runnable next) {
        var guest=new PretendPlayer(1963);
        guest.join();
        test.when(guest::hasJoined,60*world.getTps(),()->{
            if (!test.expect(guest.hasJoined(),"Glyph temporary operator joined")) { next.run(); return; }
            var id=guest.ref().getUuid();
            var policy="infinite.glyph.commands";
            var previous=System.getProperty(policy);
            var permissions=com.hypixel.hytale.server.core.permissions.PermissionsModule.get();
            var granted=Set.of(policy,"kinetic.inspect").stream().filter(p->!guest.ref().hasPermission(p)).collect(Collectors.toSet());
            if (!granted.isEmpty()) permissions.addUserPermission(id,granted);
            System.clearProperty(policy);
            terminal.save(world,"startup.lua","""
                os.pullEvent("offline")
                local ok,lines=commands.exec("kinetic settings RailSpeed")
                assert(ok and table.concat(lines," "):find("RailSpeed = "),lines[1] or "no reply")
                print("offline ok")
                """);
            terminal.boot(world,id);
            Universe.get().removePlayer(guest.ref());
            test.when(()->Universe.get().getPlayer(id)==null,180,()->{
                check(Universe.get().getPlayer(id)==null && terminal.event("offline"),"Runic operator left before execution");
                test.when(()->terminal.screen().contains("offline ok") || terminal.status().equals("Ready"),160,()->{
                    check(terminal.screen().contains("offline ok"),"default Runic command while offline / "+report(terminal));
                    terminal.powerOff(world);
                    if (previous!=null) System.setProperty(policy,previous);
                    if (!granted.isEmpty()) permissions.removeUserPermission(id,granted);
                    workbenchAndDisplay(visitor,id,next);
                });
            });
        });
    }

    private void workbenchAndDisplay(PretendPlayer player,java.util.UUID starter,Runnable next) {
        int a=x+10,b=y+6,c=z+12;
        for (int i=-2;i<=2;i++) for (int j=-1;j<=4;j++) {
            test.place(a+i,b-1,c+j,"Rock_Stone",Direction.UP);
            for (int h=0;h<3;h++) test.place(a+i,b+h,c+j,"air",Direction.UP);
        }
        test.place(a,b,c,"Bench_WorkBench",Direction.UP);
        player.stand(a+.5,b+.01,c+3.5);
        var actor=player.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var hot=bar.getInventory();
        var saved=java.util.stream.IntStream.range(0,9).mapToObj(i->hot.getItemStack((short)i)).toList();
        for (short i=0;i<9;i++) hot.setItemStackForSlot(i,null,false);
        hot.setItemStackForSlot((short)4,new ItemStack("Glyph_Terminal"),false);
        hot.setItemStackForSlot((short)6,new ItemStack("Ingredient_Bar_Gold",9),false);
        var head=store.getComponent(actor,com.hypixel.hytale.server.core.modules.entity.component.HeadRotation.getComponentType());
        var old=head.getRotation();
        test.later(5,()->{
        player.forgetMessages();
        head.setRotation(Rotation3f.lookAt(com.hytaleinfinite.api.interaction.BlockHit.eye(store,actor),
            new Vector3d(a+.5,b+.6,c+.5)));
        var result=com.hypixel.hytale.server.core.command.system.CommandManager.get().handleCommand(player.ref(),"glyph refit");
        test.when(result::isDone,60,()->{
            var output=hot.getItemStack((short)4);
            var gold=hot.getItemStack((short)6);
            check(!ItemStack.isEmpty(output) && output.getItemId().equals("Glyph_Gilded_Terminal") &&
                !ItemStack.isEmpty(gold) && gold.getQuantity()==2,"refit directly at a Workbench without Rover / "+player.messages());
            for (short i=0;i<9;i++) hot.setItemStackForSlot(i,saved.get(i),false);
            test.place(a,b,c+1,"Glyph_Gilded_Display",Direction.UP);
            test.place(a-1,b,c+1,"Glyph_Terminal",Direction.UP);
            var device=GlyphNode.at(world,a-1,b,c+1);
            device.save(world,"startup.lua","""
                local m=assert(peripheral.find("monitor"))
                m.setPaletteColour(1,0x123456)
                m.setPaletteColour(2,0x654321)
                m.setCursorPos(1,1) m.blit("A","0","1")
                print("aim here")
                local _,_,x,y=os.pullEvent("monitor_touch")
                assert(x==4 and y==3,tostring(x)..","..tostring(y))
                print("aim ok")
                assert(read()=="visitor")
                print("shared keyboard ok")
                """);
            device.boot(world,starter);
            test.when(()->device.screen().contains("aim here"),110,()->test.later(15,()->{
                var textures=new java.util.HashSet<String>();
                for (int id:player.displayNumbers("Glyph_Line")) {
                    var model=player.actor(id).model;
                    if (model!=null && model.attachments!=null)
                        for (var layer:model.attachments) textures.add(layer.texture);
                }
                check(textures.stream().anyMatch(n->n!=null && n.endsWith("Live_65_123456.png")) &&
                    textures.stream().anyMatch(n->n!=null && n.endsWith("Live_Paper_654321.png")),
                    "project exact RGB ink and paper on a Display");
                var at=new Vector3i(a,b,c+1);
                head.setRotation(Rotation3f.lookAt(com.hytaleinfinite.api.interaction.BlockHit.eye(store,actor),
                    new Vector3d(a+.5,b+.5,c+1.5+14.31/32)));
                new BareControlTests(test,world,player,bar,bar.getActiveSlot(),at).use();
                test.when(()->device.screen().contains("aim ok"),55,()->{
                    check(!player.hasPage() && device.screen().contains("aim ok"),"use Display in world to touch cell 4,3 / "+report(device));
                    if (player.hasPage()) player.dismiss();
                    new BareControlTests(test,world,player,bar,bar.getActiveSlot(),new Vector3i(a-1,b,c+1)).use();
                    test.later(6,()->{
                        if (player.hasPage()) { player.type("Type","visitor"); player.click("Return"); }
                        test.when(()->device.screen().contains("shared keyboard ok"),70,()->{
                            check(device.screen().contains("shared keyboard ok"),"visitor replies without reboot / "+report(device));
                            if (player.hasPage()) player.dismiss();
                            device.powerOff(world);
                            creativePickup(player,new Vector3i(a-1,b,c+1),device.id());
                            head.setRotation(old);
                            streamBank(player,a,b+2,c,()->{
                                player.stand(x+12.5,y+1,z+11.5);
                                next.run();
                            });
                        });
                    });
                });
            }));
        });
        });
    }

    private void creativePickup(PretendPlayer player,Vector3i p,int serial) {
        var actor=player.ref().getReference();
        var store=actor.getStore();
        var owner=store.getComponent(actor,com.hypixel.hytale.server.core.entity.entities.Player.getComponentType());
        var previous=owner.getGameMode();
        try {
            com.hypixel.hytale.server.core.entity.entities.Player.setGameMode(actor,com.hypixel.hytale.protocol.GameMode.Creative,store);
            var cut=new com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent(world.getChunkStore(),ItemStack.EMPTY,
                new Vector3i(p),Blocks.type(world,p.x,p.y,p.z));
            store.invoke(actor,cut);
            // A direct empty-cell replacement deliberately provides no native item.
            check(!cut.isCancelled() && Blocks.place(world,p.x,p.y,p.z,"air",Direction.UP),
                "Creative test break removed the saved computer without generating loot");
        } finally {
            com.hypixel.hytale.server.core.entity.entities.Player.setGameMode(actor,previous,store);
        }
        test.later(8,()->{
            var recovered=new SimpleItemContainer((short)8);
            int n=DroppedItems.collect(world,new Vector3d(p).add(-1,-1,-1),new Vector3d(p).add(2,2,2),ContainerPort.of(recovered));
            var stack=recovered.getItemStack((short)0);
            var disk=ItemStack.isEmpty(stack)?null:stack.getFromMetadataOrNull("GlyphDrive",com.hypixel.hytale.codec.Codec.BSON_DOCUMENT);
            check(n==1 && disk!=null && disk.getInt32("Serial").getValue()==serial &&
                disk.getArray("Files").toString().contains("startup.lua"),"Creative break returned one original computer with its program / "+n);
        });
    }

    private void streamBank(PretendPlayer player,int a,int b,int c,Runnable next) {
        var streams=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        var plays=java.util.concurrent.ConcurrentHashMap.<Integer>newKeySet();
        player.observePackets(packet->{
            if (packet instanceof com.hypixel.hytale.protocol.packets.assets.UpdateSoundEvents update)
                update.soundEvents.forEach((number,event)->{
                    if (event.id.startsWith("SFX_Glyph_Stream_") && event.maxDistance==48) streams.add(number);
                });
            if (packet instanceof com.hypixel.hytale.protocol.packets.world.PlaySoundEvent3D sound
                    && streams.contains(sound.soundEventIndex)) plays.add(sound.soundEventIndex);
        });
        var units=new java.util.ArrayList<GlyphNode>();
        for (int i=0;i<10;i++) {
            int dx=a-2+i%5,dz=c-2+i/5*4;
            test.place(dx,b,dz+1,"Glyph_Chime",Direction.UP);
            test.place(dx,b,dz,"Glyph_Terminal",Direction.UP);
            var unit=GlyphNode.at(world,dx,b,dz);
            units.add(unit);
            unit.save(world,"startup.lua","""
                local speaker=assert(peripheral.wrap("front"))
                local silence={}
                for i=1,131072 do silence[i]=0 end
                print("buffered")
                os.pullEvent("play")
                assert(speaker.playAudio(silence,3))
                print("accepted")
                """);
            unit.boot(world,null);
        }
        test.when(()->units.stream().allMatch(n->n.screen().contains("buffered")),160,()->{
            for (var unit:units) unit.event("play");
            test.when(()->plays.size()==10,170,()->{
                check(plays.size()==10 && streams.size()==10,
                    "ten concurrent Chime streams carry distinct IDs at radius 48 / "+streams+" / "+plays);
                player.observePackets(null);
                units.forEach(n->n.powerOff(world));
                next.run();
            });
        });
    }

    private void operator(PretendPlayer visitor,Runnable next) {
        String policy="infinite.glyph.commands";
        var previous=System.getProperty(policy);
        var permissions=com.hypixel.hytale.server.core.permissions.PermissionsModule.get();
        var id=visitor.ref().getUuid();
        var granted=Set.of(policy,"kinetic.inspect").stream().filter(p->!visitor.ref().hasPermission(p)).collect(Collectors.toSet());
        if (!granted.isEmpty()) permissions.addUserPermission(id,granted);
        System.setProperty(policy,"kinetic");
        var terminal=node(17,17);
        terminal.save(world,"startup.lua","""
            local function has(names,name)
                for _,s in ipairs(names) do if s==name then return true end end
                return false
            end
            assert(has(commands.list(),"kinetic"),"missing root")
            assert(has(commands.list("kinetic"),"settings"),"missing settings")
            local ok,lines=commands.kinetic.settings("RailSpeed")
            assert(ok and table.concat(lines," "):find("RailSpeed = "),lines[1] or "no reply")
            print("local operator ok")
            """);
        terminal.boot(world,id);
        test.when(()->terminal.screen().contains("local operator ok") || terminal.status().equals("Ready"),150,()->{
            check(terminal.screen().contains("local operator ok"),"Runic operator queried Kinetic / "+report(terminal));
            // An unattended boot can reuse this placement's approval, never a
            // nearby Terminal's. Keep the same native allow-list for both.
            var fresh=node(22,17);
            fresh.save(world,"startup.lua","""
                assert(commands.kinetic==nil)
                local ok,reply=commands.exec("kinetic settings RailSpeed")
                assert(not ok and reply[1]=="Command not permitted")
                print("remote denied")
                """);
            terminal.boot(world,null);
            fresh.boot(world,null);
            test.when(()->(terminal.screen().contains("local operator ok") || terminal.status().equals("Ready"))
                    && (fresh.screen().contains("remote denied") || fresh.status().equals("Ready")),150,()->{
                check(terminal.screen().contains("local operator ok"),"approved Runic placement can restart unattended / "+report(terminal));
                check(fresh.screen().contains("remote denied"),"unapproved remote boot has no native permissions / "+report(fresh));
                fresh.powerOff(world);
                terminal.powerOff(world);
                if (previous==null) System.clearProperty(policy); else System.setProperty(policy,previous);
                if (!granted.isEmpty()) permissions.removeUserPermission(id,granted);
                offlineOperator(terminal,visitor,()->new GlyphCommandTests(test,world,visitor,terminal).run(()->
                    new GlyphVisitTests(test,world,visitor,x,y,z).run(next)));
            });
        });
    }

    private void visit(Runnable done) {
        var player=new PretendPlayer();
        player.join();
        test.when(player::hasJoined,60*world.getTps(),()->{
            if (!test.expect(player.hasJoined(),"Glyph visitor joined")) { done.run(); return; }
            player.stand(x+12.5,y+1,z+11.5);
            operator(player,()->test.later(6,()->{
                var lettering=player.displayNumbers("Glyph_Line");
                boolean title=false;
                for (int n:lettering) {
                    var pos=player.position(n);
                    var actor=player.actor(n);
                    var row=actor.model;
                    if (pos.x>x+4 && pos.x<x+5 && pos.z>z+3.9 && pos.z<z+4 &&
                        row.attachments.length==8 && row.attachments[0].texture.endsWith("/Ink87.png") &&
                        row.attachments[0].model.endsWith("/Cell0_4.blockymodel") &&
                        row.attachments[7].texture.endsWith("/Ink112.png") && row.scale>0 && row.scale<1 &&
                        actor.entityScale==row.scale) title=true;
                }
                check(title,"projected Workshop in yellow on the display / "+lettering.size()+" visible strips");
                player.keepUp(true);
                var audio=new AudioPackets();
                check(java.util.Arrays.stream(("Harp Basedrum Snare Hat Bass Flute Bell Guitar Chime Xylophone "+
                    "Iron_Xylophone Cow_Bell Didgeridoo Bit Banjo Pling Zombie Skeleton Creeper Dragon Wither_Skeleton "+
                    "Piglin Custom_Head").split(" ")).mapToInt(AudioPackets::voice).filter(i->i>=0).distinct().count()==23,
                    "23 distinct Chime instrument events loaded");
                player.observePackets(audio::inspect);
                insert(13,13,"Glyph_Disk",1);
                boot(16,13,"""
                    assert(peripheral.getType("left")=="speaker")
                    for n=1,2 do
                        local _,name=os.pullEvent("speaker_audio_empty")
                        assert(name=="left")
                    end
                    print("refilled twice")
                    """);
                boot(14,13,"""
                    local s=assert(peripheral.wrap("right"))
                    assert(not pcall(s.playSound,"No sound") and not pcall(s.playSound,string.rep("a",513)))
                    assert(not pcall(s.playNote,"made_up") and not pcall(s.playNote,"harp","1"))
                    assert(not pcall(s.playSound,1) and not pcall(s.playNote,"hat",1,math.huge))
                    assert(not pcall(s.playAudio,{1},0/0))
                    assert(not s.playSound("minecraft:music_disc.pigstep"))
                    assert(s.playSound("minecraft:block.note_block.harp",.25,1.25))
                    assert(not s.playSound("block.note_block.harp") or not s.playSound("block.note_block.harp"))
                    print("effect limits ok")
                    sleep(.12)
                    assert(s.playSound("unknown:unmapped"))
                    assert(s.playNote("Bell",5,28))
                    local notes=1
                    for i=1,16 do
                        if not s.playNote("hat",0,8) then break end
                        notes=notes+1
                    end
                    assert(notes>=8 and notes<17,notes)
                    print("note limits ok")
                    assert(not pcall(s.playAudio,{128}) and not pcall(s.playAudio,{}))
                    local samples={}
                    for i=1,48000 do samples[i]=i==200 and -128 or 0 end
                    assert(s.playAudio(samples,0.4))
                    local _,side=os.pullEvent("speaker_audio_empty")
                    assert(side=="right")
                    assert(s.playAudio(samples,.35))
                    assert(not s.playAudio(samples))
                    assert(not s.playSound("block.note_block.harp") and s.playNote("FLUTE",.4,12.5))
                    os.pullEvent("speaker_audio_empty")
                    assert(select("#",s.stop())==0)
                    print("samples ok")
                    assert(not disk.hasAudio("left"))
                    assert(shell.complete("speaker stop ri")[1]=="ght")
                    assert(shell.complete("speaker sound SFX_Metal_Hit 0.4 1 ri")[1]=="ght")
                    assert(shell.run("speaker stop right"))
                    assert(not pcall(shell.run,"speaker stop left"))
                    assert(not pcall(shell.run,"speaker sound SFX_Metal_Hit loud 1 right"))
                    assert(not pcall(shell.run,"speaker sound SFX_Metal_Hit 1 3 right"))
                    local file=assert(fs.open("disk/pulse.dfpwm","wb"))
                    file.write(string.rep(string.char(85,170),1024)) file.close()
                    assert(disk.hasAudio("left") and disk.getAudioTitle("left")=="pulse")
                    assert(shell.run("dj play left"))
                    sleep(.4)
                    assert(shell.run("dj stop") and shell.run("speaker play disk/pulse.dfpwm right"))
                    os.pullEvent("speaker_audio_empty")
                    print("dock audio ok")
                    """+GlyphWaveTests.SCRIPT);
                use(player,12,11);
                test.later(5,()->player.click("Tools"));
                test.later(18,()->{
                    check(player.hasPage(),"opened editor");
                    player.type("Path","hello.lua");
                    player.type("Source","print('visitor ok')");
                    test.later(4,()->player.click("Save"));
                    // Run is guarded until the shell is ready. Wait for both the file and prompt, then click once.
                    test.when(()->"print('visitor ok')".equals(node(12,11).file("hello.lua"))
                            && node(12,11).status().equals("Ready"),140,()->{
                        check(node(12,11).status().equals("Ready"),"visitor reached prompt / "+report(node(12,11)));
                        player.click("Run");
                    });
                    test.when(()->node(12,11).screen().contains("visitor ok")
                            && node(12,11).status().equals("Ready"),280,()->{
                        check("print('visitor ok')".equals(node(12,11).file("hello.lua")),"visitor saved source");
                        check(node(12,11).screen().contains("visitor ok"),"visitor ran Lua / "+report(node(12,11)));
                        player.type("Path","disk/check.lua");
                        player.type("Source","return 88");
                        test.later(4,()->player.click("Save"));
                        test.later(9,()->{
                            player.type("Source","assert(dofile('disk/check.lua')==88) print('disk ui ok') print(read())");
                            player.click("Run");
                        });
                        test.later(29,()->{
                            player.type("Command","this line arrived");
                            player.click("Send");
                        });
                        test.when(()->audio.buffers>=6 && node(14,13).screen().contains("wav stream ok")
                            && node(12,11).screen().contains("this line arrived"),235,()->{
                            check(audio.harp && node(14,13).screen().contains("effect limits ok"),
                                "Chime accepts one effect per tick and refuses records / "+report(node(14,13)));
                            check(audio.high && node(14,13).screen().contains("note limits ok"),
                                "Chime note ceiling, volume and pitch bounds / "+report(node(14,13)));
                            check(audio.flute,"Chime fractional pitch during streaming");
                            check(node(16,13).screen().contains("refilled twice"),
                                "second Terminal sees both Chime refills on its left / "+report(node(16,13)));
                            long gap=(audio.preloaded-audio.started)/1_000_000L;
                            check(gap>=470 && gap<1000 && !audio.cancelledPlayed,
                                "Chime preloads one second of samples during playback and cancels before playing / "+gap+" ms");
                            check(audio.play && node(14,13).screen().contains("samples ok"),
                                "streamed sample packets and refill / "+audio.file+"/"+audio.ogg+"/"+audio.event+"/"+audio.play+
                                " / "+report(node(14,13)));
                            check(audio.buffers>=4 && node(14,13).screen().contains("dock audio ok"),
                                "disk and speaker programs / "+audio.buffers+" clips / "+report(node(14,13)));
                            check(node(14,13).screen().contains("wav samples ok"),
                                "WAV PCM and DFPWM precision, frame count, format and length checks / "+report(node(14,13)));
                            check(audio.buffers>=6 && node(14,13).screen().contains("wav stream ok"),
                                "both WAV formats reached the right Chime / "+audio.buffers+" clips / "+report(node(14,13)));
                            player.observePackets(null);
                            node(16,13).powerOff(world);
                            node(14,13).powerOff(world);
                            check(lettering.stream().filter(n->player.position(n)!=null && player.position(n).x<x+5).anyMatch(player.displayNumbers("Glyph_Line")::contains),
                                "unchanged screen projections keep their network IDs");
                            var visitor=node(12,11);
                            check(visitor.file("disk/check.lua")==null && visitor.screen().contains("disk ui ok"),
                                "visitor saved to a mounted disk / "+report(visitor));
                            check(visitor.screen().contains("this line arrived"),"filtered line input / "+report(visitor));
                            player.dismiss();
                            test.later(6,()->new GlyphProtectionTests(test,world,visitor).run(()->touch(player,done)));
                        });
                    });
                });
            }));
        });
    }

    private void touch(PretendPlayer player,Runnable done) {
        var leaving=player.displayNumbers("Glyph_Line");
        var visible=java.util.concurrent.ConcurrentHashMap.<String>newKeySet();
        player.observePackets(packet->{
            if (packet instanceof com.hypixel.hytale.protocol.packets.interface_.CustomPage page && page.commands!=null) {
                for (var c:page.commands) {
                    if (c.data==null) continue;
                    if ("#B1x1391.Background".equals(c.selector) && c.data.contains("#fe756a")) visible.add("paper");
                    if (GlyphText.cell("#C1x1391",c.selector,c.data,88)) visible.add("ink");
                    if (GlyphText.cell("#C1x0",c.selector,c.data,10) &&
                            !c.data.contains("Area") && c.data.contains("#ffdf68")) visible.add("tile");
                    if (GlyphText.cell("#C1x1",c.selector,c.data,81)) visible.add("beside");
                    if (GlyphText.cell("#C1x58",c.selector,c.data,86)) visible.add("below");
                }
            }
        });
        player.stand(x+4.5,y+1,z+3.5);
        var main=node(3,3);
        main.event("run","""
            local _,s,x,y=os.pullEvent("monitor_touch")
            print(s,x,y)
            local screen=peripheral.wrap(s)
            screen.setTextScale(0.5)
            screen.setCursorPos(1,1) screen.blit(string.char(10).."Q","40","ff")
            screen.setCursorPos(1,2) screen.write("V")
            screen.setBackgroundColor(colors.red)
            screen.setCursorPos(58,24) screen.write("X")
            local _,side,lastX,lastY=os.pullEvent("monitor_touch")
            assert(lastX==58 and lastY==24)
            screen.setBackgroundColor(colors.black)
            screen.setTextScale(1)
            screen.setCursorPos(1,1) screen.write("Workshop")
            print("fine touch ok")
            ""","touch.lua");
        test.later(6,()->use(player,4,3));
        test.later(12,()->player.click("Touch120"));
        test.later(25,()->player.click("Touch1391"));
        test.later(40,()->{
            check(main.screen().contains("right\t3\t2"),"touch event with tab-separated values / "+report(main));
            check(main.screen().contains("fine touch ok"),"last cell at half scale / "+report(main));
            check(visible.containsAll(java.util.Set.of("paper","ink")),"half scale cell received ink and red paper / "+visible);
            check(visible.containsAll(java.util.Set.of("tile","beside","below")),
                "tinted byte 10 and both neighbours remain on the correct Display rows / "+visible);
            player.observePackets(null);
            check(!leaving.isEmpty() && player.displayNumbers("Glyph_Line").stream().noneMatch(leaving::contains),
                "projections cleared when leaving the front of visible displays");
            player.dismiss();
            test.later(6,()->sharing(player,done));
        });
    }

    private void sharing(PretendPlayer player,Runnable done) {
        var terminal=node(14,3);
        player.stand(x+14.5,y+1,z+7.5);
        boot(14,3,"""
            local port=peripheral.wrap("front")
            local chime=assert(peripheral.find("speaker"))
            local name=peripheral.getName(chime)
            assert(port.isPresentRemote(name))
            print("watching port")
            repeat local _,lost=os.pullEvent("peripheral_detach") until lost==name
            local muted=table.pack(chime.playNote("harp",1,12))
            assert(not peripheral.isPresent(name) and muted.n==1 and muted[1]==nil)
            assert(not port.isPresentRemote(name) and peripheral.find("monitor"))
            print("speaker hidden")
            repeat local _,found=os.pullEvent("peripheral") until found==name
            assert(port.isPresentRemote(name) and peripheral.find("speaker"))
            assert(chime.playNote("harp",0,12))
            print("speaker returned")
            """);
        test.later(6,()->use(player,14,6));
        test.when(()->player.text("Address3").startsWith("speaker_") && terminal.screen().contains("watching port"),100,()->{
            check(player.text("Address3").startsWith("speaker_") && player.text("Address4").startsWith("monitor_")
                && player.text("Toggle3").equals("Hide"),"Link Port lists front Chime and left Display / "+player.text("Device3"));
            player.click("Share3");
            test.when(()->terminal.screen().contains("speaker hidden"),75,()->{
                check(player.text("Sharing3").equals("Hidden") && player.text("Address3").isEmpty()
                    && terminal.screen().contains("speaker hidden"),"hide one face, detach and reject stale handle / "+report(terminal));
                player.click("Share3");
                test.when(()->terminal.screen().contains("speaker returned"),75,()->{
                    check(terminal.screen().contains("speaker returned"),"share again and reattach / "+report(terminal));
                    player.click("Share3");
                    test.later(6,()->{
                        player.dismiss();
                        terminal.powerOff(world);
                        radioPanel(player,()->powerKeys(player,()->touchWall(player,done)));
                    });
                });
            });
        });
    }

    private void radioPanel(PretendPlayer player,Runnable done) {
        var computer=node(9,14);
        player.stand(x+9.5,y+1,z+15.5);
        boot(9,14,"""
            local radio,rift=peripheral.wrap("left"),peripheral.wrap("right")
            radio.closeAll() rift.closeAll()
            rift.open(32768)
            radio.open(65535)
            for i=15,0,-1 do radio.open(i) end
            print("ready",math.floor(radio.getRange()*10+0.5))
            os.pullEvent("collapse")
            assert(radio.isOpen(0) and radio.isOpen(65535))
            radio.closeAll()
            print("closed")
            """);
        test.when(()->computer.screen().contains("ready") || computer.status().equals("Ready"),115,()->{
            use(player,8,14);
            test.when(()->player.text("Channel0").equals("0"),24,()->{
                var range=player.text("Range");
                check(range.endsWith(" blocks") && computer.screen().contains(""+Math.round(
                    Double.parseDouble(range.split(" ")[0])*10)) && player.text("Connected").equals("1 active computer")
                    && player.text("State").contains("17 of 128") && player.text("PageNumber").equals("Page 1 / 2")
                    && player.text("Channel0").equals("0") && player.text("Channel15").equals("15"),
                    "Radio panel reports active Terminal, Lua range and sorted channels / "+range+" / "+report(computer));
                player.click("Next");
                test.when(()->player.text("Channel0").equals("65535"),22,()->{
                    check(player.text("PageNumber").equals("Page 2 / 2") && player.text("Channel0").equals("65535")
                        && player.text("Channel1").isEmpty(),"Radio panel last channel and no stale rows");
                    computer.event("collapse");
                    test.when(()->player.text("State").startsWith("Idle") && computer.screen().contains("closed"),40,()->{
                        check(computer.screen().contains("closed") && player.text("State").startsWith("Idle")
                            && player.text("PageNumber").equals("Page 1 / 1") && player.text("Channel0").isEmpty(),
                            "Radio panel follows closeAll without changing channels");
                        player.dismiss();
                        test.later(6,()->{
                            use(player,10,14);
                            test.when(()->player.text("Range").equals("All loaded worlds"),28,()->{
                                check(player.text("Range").equals("All loaded worlds") && player.text("Channel0").equals("32768")
                                    && player.text("Reach").contains("regular Radio"),"Rift Radio explains cross-world contact");
                                computer.powerOff(world);
                                test.when(()->player.text("Connected").equals("No active computer"),25,()->{
                                    check(player.text("Connected").equals("No active computer") && player.text("Channel0").equals("32768"),
                                        "Rift Radio remains tuned with its Terminal off");
                                    player.dismiss();
                                    test.later(5,done);
                                });
                            });
                        });
                    });
                });
            });
        });
    }

    private static void shortcut(PretendPlayer player,String text) {
        player.click("KeyHold");
        player.click("Key14");
        player.type("Stroke",text);
    }

    private void powerKeys(PretendPlayer player,Runnable done) {
        var d=node(9,14);
        d.save(world,"startup.lua","""
            if fs.exists("interrupted") then print("restart ok") return end
            print("press Ctrl T")
            assert(os.pullEventRaw("terminate")=="terminate")
            local file=assert(fs.open("interrupted","w"))
            file.write("1") file.close()
            print("terminate ok")
            """);
        use(player,9,14);
        player.click("Tools");
        test.when(()->d.screen().contains("press Ctrl T"),80,()->{
            player.click("Keys");
            shortcut(player,"t");
            test.when(()->d.screen().contains("terminate ok"),80,()->{
                check(d.screen().contains("terminate ok"),"hold Ctrl T to send terminate / "+report(d));
                shortcut(player,"tr");
                test.when(()->d.screen().contains("restart ok"),80,()->{
                    check(d.screen().contains("restart ok"),"hold Ctrl R to reboot / "+report(d));
                    shortcut(player,"trs");
                    test.when(()->d.status().equals("Off"),65,()->{
                        check(d.status().equals("Off"),"hold Ctrl S to shut down / "+report(d));
                        player.dismiss();
                        test.later(6,done);
                    });
                });
            });
        });
    }

    private void touchWall(PretendPlayer player,Runnable done) {
        var saved=GlyphNode.CODEC.encode(node(24,13),new ExtraInfo()).asDocument();
        saved.remove("PanelLayout");
        saved.remove("FineGrid");
        var recovered=GlyphNode.CODEC.decode(saved,new ExtraInfo());
        var converted=GlyphNode.CODEC.encode(recovered,new ExtraInfo()).asDocument();
        check(converted.getBoolean("FineGrid").getValue() && recovered.screen().startsWith("         leftR")
            && recovered.palette().startsWith("1945c7"),"legacy Display recovers fine grid, lettering and palette");
        player.stand(x+25.5,y+1,z+13.5);
        test.later(5,()->use(player,25,13));
        test.later(12,()->player.click("Touch0"));
        test.later(23,()->{
            var d=node(23,13);
            check(d.screen().contains("offset ok"),"joined wall touch offset / "+report(d));
            player.dismiss();
            for (int col=24;col<=25;col++) test.place(x+col,y-1,z+13,"Glyph_Gilded_Display",Direction.UP);
            test.when(()->{
                var lower=GlyphNode.at(world,x+24,y-1,z+13);
                return d.screen().contains("resize ok") && lower!=null && lower.screen().contains("low");
            },70,()->{
                var lower=GlyphNode.at(world,x+24,y-1,z+13);
                check(lower!=null && lower.screen().contains("low") && d.screen().contains("resize ok"),
                    "wall resize event and write to new row / "+report(d));
                d.powerOff(world);
                new GlyphWallTests(test,world,player,x+15,y-8,z+1).run(()->tabs(player,done));
            });
        });
    }

    private void tabs(PretendPlayer player,Runnable done) {
        player.stand(x+25.5,y+1,z+21.5);
        var d=node(25,21);
        test.later(5,()->use(player,25,21));
        test.later(8,()->player.click("Tools"));
        test.when(()->d.status().equals("Ready") && player.seen().contains("#NewTab"),75,()->{
            player.click("NewTab");
            test.later(9,()->{
                check(d.screen().contains("2 shell"),"new tab button / "+report(d));
                player.type("Command","hello Second");
                player.click("Send");
            });
            test.when(()->d.screen().contains("Hello, Second!"),130,()->{
                check(d.screen().contains("Hello, Second!"),"input to second tab / "+report(d));
                player.click("NextTab");
                test.when(()->!d.screen().contains("Second!") && d.screen().contains("1 shell"),30,()->{
                    check(!d.screen().contains("Second!") && d.screen().contains("1 shell"),"restored first tab / "+report(d));
                    input(player,d,done);
                });
            });
        });
    }

    private static final String CLIP="a♥→é▌🬀🌐\r\nsecond line";
    private static final String LONG_CLIP=CLIP+"z".repeat(700);

    private void input(PretendPlayer player,GlyphNode d,Runnable done) {
        d.event("run",GlyphContracts.script("""
            local _,code,held=os.pullEvent("key")
            assert(code==keys.a and held==false)
            assert(select(2,os.pullEvent("char"))=="a")
            assert(select(2,os.pullEvent("key_up"))==keys.a)
            local _,clip=os.pullEvent("paste")
            assert(clip==string.char(3,26,233,149,129),#clip)
            assert(select(2,os.pullEvent("paste"))==("z"):rep(512))
            local saved=os.getComputerLabel()
            os.setComputerLabel("A"..string.char(10,167,233)..("b"):rep(60))
            assert(os.getComputerLabel()=="A??"..string.char(233)..("b"):rep(28))
            os.setComputerLabel(saved)
            term.write(string.char(10)..clip.."!")
            print()
            print("clipboard ok")
            assert(select(2,os.pullEvent("key"))==keys.up)
            local _,b,x,y=os.pullEvent("mouse_click")
            assert(b==2 and x==4 and y==2)
            local _,drag,u,v=os.pullEvent("mouse_drag")
            assert(drag==2 and u==5 and v==2)
            local kind,right,fx,fy=os.pullEvent()
            assert(kind=="mouse_drag" and right==2 and fx==6 and fy==2,kind)
            local _,btn,rx,ry=os.pullEvent("mouse_up")
            assert(btn==2 and rx==6 and ry==2)
            local _,wheel,wx,wy=os.pullEvent("mouse_scroll")
            assert(wheel==-1 and wx==8 and wy==2)
            local _,middle,cx,cy=os.pullEvent("mouse_click")
            assert(middle==3 and cx==10 and cy==2)
            assert(select(2,os.pullEvent("mouse_up"))==3)
            local _,batch=os.pullEvent("file_transfer")
            -- exports TransferredFiles batch
            local file=batch.getFiles()[1]
            -- exports TransferredFile file
            assert(file.getName()=="sample.lua" and file.read()==114)
            assert(file.seek("set")==0 and file.readAll()=="return 72")
            file.close()
            print("controls ok")
            assert(shell.run("import"))
            assert(dofile("sample.lua")==72)
            print("transfer ok")
            """),"controls.lua");
        test.later(9,()->{
            player.type("Path","sample.lua");
            player.type("Source","return 72");
            player.click("Keys");
        });
        test.later(14,()->{
            player.type("Stroke","a");
            player.type("Stroke",CLIP);
            player.type("Stroke",LONG_CLIP);
            player.click("Key5");
            player.click("Hold");
            player.click("Alt105");
            player.hover("Cell106",true);
            player.click("Tap106");
            player.hover("Cell107",true);
            player.click("Hold");
            player.hover("Cell109",true);
            player.click("WheelUp");
            player.click("Middle");
            player.click("Tap111");
            player.click("Keys");
            player.click("Transfer");
        });
        test.when(()->d.screen().contains("controls ok"),65,()->{
            check(d.screen().contains("clipboard ok"),"paste first line, symbols, 512 byte cap and computer label / "+report(d));
            check(d.screen().contains("\n\003\032\351\225\201!"),"terminal preserves symbol bytes including byte 10");
            check(d.screen().contains("controls ok"),"live keys, mouse, transfer reader, continuous drag, hover scroll and middle button / "+report(d));
            player.click("Transfer");
            test.when(()->d.screen().contains("transfer ok"),45,()->{
                check("return 72".equals(d.file("sample.lua")) && d.screen().contains("transfer ok"),
                    "import writes to virtual drive / "+report(d));
                d.event("paste","lua fs.writeFile('kept','41')");
                for (int i=0;i<3;i++) d.event("key","263","false");
                d.event("file_transfer","direct.lua","return 84");
                d.event("char","2");
                d.event("key","257","false");
                test.when(()->d.file("kept")!=null,95,()->{
                    check("421".equals(d.file("kept")) && "return 84".equals(d.file("direct.lua")),
                        "transfer at prompt preserves typed command and cursor / "+report(d));
                    new GlyphTransferTests(test,player,d).run(()->
                        new GlyphFileTests(test,player,d).run(()->
                            new GlyphTerminalTests(test,d).run(()->
                                new GlyphLineInputTests(test,d).run(()->paint(player,d,done)))));
                });
            });
        });
    }

    private void paint(PretendPlayer player,GlyphNode d,Runnable done) {
        d.event("run","""
            assert(shell.run("paint crest"))
            local p=assert(paintutils.loadImage("crest.nfp"))
            assert(p[1][1]==0 and p[1][2]==colors.orange and p[1][3]==colors.white)
            os.queueEvent("mouse_click",1,1,1)
            for _,k in ipairs({keys.leftCtrl,keys.right,keys.enter,keys.rightCtrl,keys.enter,keys.q}) do
                os.queueEvent("key",k,false)
            end
            assert(shell.run("paint crest.nfp"))
            print("picture ok")
            local function key(code,held)
                local _,which,repeating=os.pullEvent("key")
                assert(which==code and held==repeating,which)
            end
            local function up(code)
                local _,which=os.pullEvent("key_up")
                assert(which==code,which)
            end
            key(keys.leftShift,false)
            key(keys.b,false)
            assert(select(2,os.pullEvent("char"))=="B")
            key(keys.b,true)
            assert(select(2,os.pullEvent("char"))=="B")
            print("repeat ok")
            up(keys.b)
            up(keys.leftShift)
            key(keys.leftCtrl,false)
            key(keys.leftAlt,false)
            key(keys.left,false)
            print("chord ok")
            up(keys.left)
            up(keys.leftAlt)
            up(keys.leftCtrl)
            print("released ok")
            ""","canvas.lua");
        test.when(()->d.screen().contains("Save Undo Quit"),80,()->{
            check(d.screen().contains("Save Undo Quit"),"Gilded paint palette / "+report(d));
            // The first row contains the tab strip. Select orange, draw, erase and undo.
            for (int i:new int[]{53,100,52}) player.click("Tap"+i);
            player.click("Alt52");
            player.click("Tap"+(18*51+6));
            player.click("Tap"+(18*51));
            player.click("Tap"+(18*51+11));
            test.when(()->d.screen().contains("picture ok"),90,()->{
                check(" 10\n".equals(d.file("crest.nfp")) && d.screen().contains("picture ok"),
                    "paint save, undo, reopen and parse / "+report(d));
                heldKeys(player,d,done);
            });
        });
    }

    private void heldKeys(PretendPlayer player,GlyphNode d,Runnable done) {
        player.click("Keys");
        player.click("KeyHold");
        player.click("Key15");
        player.type("Stroke",LONG_CLIP+"b");
        test.when(()->d.screen().contains("repeat ok") || d.status().equals("Ready"),70,()->{
            check(d.screen().contains("repeat ok"),"held Shift and B repeat as uppercase with a held flag / "+report(d));
            player.click("KeyHold");
            player.click("KeyHold");
            player.click("Key14");
            player.click("Key28");
            player.click("Key8");
            test.when(()->d.screen().contains("chord ok") || d.status().equals("Ready"),40,()->{
                check(d.screen().contains("chord ok"),"release a pair and hold Ctrl Alt Left / "+report(d));
                player.dismiss();
                test.when(()->d.screen().contains("released ok") || d.status().equals("Ready"),40,()->{
                    check(d.screen().contains("released ok"),"closing the page releases all held keys / "+report(d));
                    new GlyphPocketViewTests(test,world,player).run(()->pocket(player,done));
                });
            });
        });
    }

    private void pocket(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (hand.getActiveSlot()<0) hand.setActiveSlot((byte)0,actor,actor.getStore());
        var bar=hand.getInventory();
        short slot=hand.getActiveSlot();
        bar.setItemStackForSlot(slot,new ItemStack("Glyph_Gilded_Pocket_Terminal"));
        short upgrade=(short)((slot+1)%bar.getCapacity());
        bar.setItemStackForSlot(upgrade,new ItemStack("Glyph_Chime"));
        var page=Handheld.open(player.ref(),bar,slot);
        if (!test.expect(page!=null,"Glyph pocket page opened")) { done.run(); return; }
        player.open(page);
        test.later(5,()->player.click("Tools"));
        test.later(16,()->{
            player.type("Path","startup.lua");
            player.type("Source",GlyphContracts.script("""
                -- exports PocketAPI pocket
                assert(settings.getDetails("motd.enable").default==false)
                -- rom pocket
                assert(peripheral.wrap('back').isWireless())
                assert(pocket.equipBack("Glyph_Chime"))
                assert(peripheral.getType("back")=="speaker" and pocket.getEquippedBack().name=="Glyph_Chime")
                assert(pocket.unequipBack())
                assert(peripheral.wrap('back').isWireless())
                for _,k in ipairs({keys.right,keys.left,keys.q}) do os.queueEvent("key",k,false) end
                assert(shell.run("help index"))
                os.queueEvent("key",keys.a,false)
                assert(select(2,os.pullEvent("key"))==keys.a)
                for _,key in ipairs({keys.up,keys.left,keys.space,keys.q}) do os.queueEvent("key",key,false) end
                assert(shell.run("falling"))
                assert(fs.exists(".arcade/falling"))
                for _,key in ipairs({keys.three,keys.enter,keys.a,keys.d,keys.w,keys.space,keys.space,keys.s,keys.q}) do
                    os.queueEvent("key",key,false)
                end
                assert(shell.run("falling classic"))
                peripheral.wrap("back").open(1761)
                print('pocket ok')
                local _,side,channel,reply,payload=os.pullEvent("modem_message")
                assert(side=="back" and channel==1761 and reply==13 and payload=="north gate")
                local f=assert(fs.open("mail","w"))
                f.write(payload)
                f.close()
                print("mail saved")
                """));
        });
        test.later(21,()->player.click("Save"));
        test.later(26,()->player.click("Boot"));
        var d=page.device();
        test.later(27,()->test.when(()->d.screen().contains("pocket ok"),160,()->{
            check(d.screen().contains("Glassfall"),"Pocket shard rotation, drop and record / "+report(d));
            check(d.screen().contains("pocket ok"),"pocket startup / "+report(d));
            check(!ItemStack.isEmpty(bar.getItemStack(upgrade)) && bar.getItemStack(upgrade).getItemId().equals("Glyph_Chime"),
                "pocket returned the chime to hotbar");
            player.dismiss();
            var pack=actor.getStore().getComponent(actor,InventoryComponent.Storage.getComponentType()).getInventory();
            short target=(short)(pack.getCapacity()-1);
            check(bar.moveItemStackFromSlotToSlot(slot,1,pack,target).succeeded(),"moved listening Pocket to storage");
            bar.setItemStackForSlot(slot,new ItemStack("Glyph_Pocket_Terminal"));
            test.later(6,()->{
                var other=Handheld.open(player.ref(),bar,slot);
                if (!test.expect(other!=null,"second Pocket opened")) { done.run(); return; }
                player.open(other);
                boot(10,17,"""
                    peripheral.find("modem").transmit(1761,13,"north gate")
                    print("sent")
                    """);
                test.when(()->d.screen().contains("mail saved"),160,()->{
                    check(d.screen().contains("mail saved") && "north gate".equals(d.file("mail")),
                        "closed Pocket received Radio message in storage / "+report(d)+" / "+report(node(10,17)));
                    node(10,17).powerOff(world);
                    player.dismiss();
                    bar.removeItemStackFromSlot(slot);
                    check(pack.moveItemStackFromSlotToSlot(target,1,bar,slot).succeeded(),"returned Pocket to hand");
                    test.later(5,()->{
                        var again=Handheld.open(player.ref(),bar,slot);
                        if (!test.expect(again!=null,"Glyph pocket page reopened")) { done.run(); return; }
                        player.open(again);
                        check(again.device()==d && d.screen().contains("mail saved") && other.device()!=d && !other.device().status().equals("Off"),
                            "Pocket resumes same session, second computer in independent grace period / "+report(again.device()));
                        test.later(5,()->{
                            d.save(world,"startup.lua","assert(fs.exists('mail')) print('Pocket woke')");
                            var item=bar.getItemStack(slot);
                            bar.setItemStackForSlot(slot,new ItemStack("Ingredient_Bar_Iron"));
                            test.later(6,()->{
                                check(!player.hasPage() && !d.status().equals("Off") && bar.getItemStack(slot).getItemId().equals("Ingredient_Bar_Iron"),
                                    "Pocket keeps its session during a brief inventory transfer");
                            });
                            test.later(5*world.getTps()+9,()->{
                                check(d.status().equals("Off") && other.device().status().equals("Off") && bar.getItemStack(slot).getItemId().equals("Ingredient_Bar_Iron"),
                                    "Both Pockets stop independently after the 100-tick timeout");
                                bar.setItemStackForSlot(slot,item);
                                test.later(world.getTps()+12,()->{
                                    var saved=Handheld.open(player.ref(),bar,slot);
                                    check(saved!=null && saved.device()!=d && "north gate".equals(saved.device().file("mail")),
                                        "background file saved on the carried Pocket");
                                    check(saved!=null && saved.device().screen().contains("Pocket woke"),
                                        "returning powered Pocket boots without opening the screen");
                                    if (saved!=null) saved.device().powerOff(world);
                                    var off=bar.getItemStack(slot);
                                    bar.removeItemStackFromSlot(slot);
                                    test.later(6,()->{
                                        bar.setItemStackForSlot(slot,off);
                                        test.later(world.getTps()+6,()->{
                                            var quiet=Handheld.open(player.ref(),bar,slot);
                                            check(quiet!=null && quiet.device().status().equals("Off"),
                                                "returning switched-off Pocket stays off");
                                            dyeScreen(player,bar,slot,()->new GlyphMediaTests(test,world,x+13,y-24,z+17)
                                                .dyeScreen(player,()->pressScreen(player,()->signScreen(player,()->books(player,bar,slot,done)))));
                                        });
                                    });
                                });
                            });
                        });
                    });
                });
            });
        }));
    }

    private void dyeScreen(PretendPlayer player,com.hypixel.hytale.server.core.inventory.container.ItemContainer bar,
                           short slot,Runnable done) {
        put(2,19,"Glyph_Rover");
        player.stand(x+2.5,y+1,z+20.5);
        var running=Handheld.open(player.ref(),bar,slot).device();
        running.save(world,"startup.lua","""
            assert(peripheral.wrap("back").isWireless())
            local serial=os.getComputerID()
            print("waiting for refit")
            local _,face=os.pullEvent("peripheral")
            assert(face=="back" and os.getComputerID()==serial)
            assert(pocket.getEquippedBack().name=="Glyph_Chime" and peripheral.getType("back")=="speaker")
            local mail=assert(fs.open("mail","r"))
            print(mail.readAll())
            mail.close()
            """);
        running.boot(world,player.ref().getUuid());
        int id=running.id();
        test.later(5,()->{
            insert(2,19,"Plant_Petals_Azure",2);
            use(player,2,19);
        });
        test.later(10,()->player.click("QuickCargo"));
        test.later(14,()->player.click("Dye"));
        test.when(()->player.text("DyeStatus").startsWith("Light Blue") && running.screen().contains("waiting for refit"),
            world.getTps()*4,()->{
            check(player.text("DyeStatus").startsWith("Light Blue") &&
                "Coat4Rig0".equals(Blocks.state(world,x+2,y,z+19)) &&
                node(2,19).inventory().getItemStack((short)0).getQuantity()==1,
                "Cargo Dye Rover consumes one Azure petal / "+player.text("DyeStatus"));
            var bag=node(2,19).inventory();
            bag.removeItemStackFromSlot((short)0);
            check(running.screen().contains("waiting for refit"),"powered Pocket listening before transfer / "+report(running));
            check(bar.moveItemStackFromSlotToSlot(slot,1,bag,(short)14).succeeded(),"move saved Pocket into Cargo slot 15");
            bag.setItemStackForSlot((short)2,new ItemStack("Plant_Petals_Red"));
            bag.setItemStackForSlot((short)11,new ItemStack("Ingredient_Crystal_Blue"));
            test.later(7,()->player.click("Refit"));
            test.later(14,()->{
                var painted=bag.getItemStack((short)14).getFromMetadataOrNull("GlyphDrive",com.hypixel.hytale.codec.Codec.BSON_DOCUMENT);
                check(ItemStack.isEmpty(bag.getItemStack((short)2)) && ItemStack.isEmpty(bag.getItemStack((short)11)) &&
                    painted!=null && painted.containsKey("Mixed") && painted.getInt32("Mixed").getValue()==0xf5acea,
                    "Cargo Refit blends two colours on a running Pocket without changing the radio");
                bag.setItemStackForSlot((short)10,new ItemStack("Glyph_Chime",3));
            });
            test.later(21,()->player.click("Refit"));
            test.later(28,()->{
                check(player.text("DyeStatus").contains("refitted") && bag.getItemStack((short)10).getQuantity()==2,
                    "Refit takes one Chime from the slot above a Pocket / "+player.text("DyeStatus"));
                player.dismiss();
                node(2,19).powerOff(world);
                bag.moveItemStackFromSlotToSlot((short)14,1,bar,slot);
                var page=Handheld.open(player.ref(),bar,slot);
                if (page==null) { check(false,"opening the upgraded Pocket"); done.run(); return; }
                var device=page.device();
                test.when(()->device.screen().contains("north gate") || device.status().equals("Ready"),90,()->{
                    check(device==running && device.id()==id && device.screen().contains("north gate"),
                        "same live Pocket receives its new peripheral after Cargo refit / "+report(device));
                    check(device.screen().contains("north gate"),"new Pocket upgrade and old mail file / "+report(device));
                    device.powerOff(world);
                    test.later(4,done);
                });
            });
        });
    }

    private void pressScreen(PretendPlayer player,Runnable done) {
        player.stand(x+4.5,y+1,z+14.5);
        test.later(5,()->use(player,4,14));
        test.later(10,()->{
            check(player.text("InkName").endsWith("Yellow") && player.text("PageStatus").contains("Yellow")
                && player.slots("Slot12").contains("1 Glyph_Print"),"13-slot Press and current colour / "+player.text("PageStatus"));
            player.click("Tint13");
            test.later(5,()->{
                check(player.text("InkName").endsWith("Green") && player.text("PageStatus").contains("Yellow"),
                    "ink selector changes only the next page / "+player.text("InkName"));
                player.dismiss();
                test.later(4,done);
            });
        });
    }

    private void exhibit() {
        var page=new com.hypixel.hytale.codec.KeyedCodec<>("GlyphPage",com.hypixel.hytale.codec.Codec.STRING);
        var colours=new com.hypixel.hytale.codec.KeyedCodec<>("GlyphPageInks",com.hypixel.hytale.codec.Codec.STRING_ARRAY);
        var bag=node(13,22).inventory();
        bag.setItemStackForSlot((short)5,new ItemStack("Glyph_Print").withMetadata(page,"North\nA").withMetadata(colours,new String[]{"9"}));
        bag.setItemStackForSlot((short)6,new ItemStack("Glyph_Print").withMetadata(page,"South\nB").withMetadata(colours,new String[]{"b"}));
        bag.setItemStackForSlot((short)9,new ItemStack("Ingredient_Fibre",2));
        boot(13,22,"""
            assert(not turtle.craft(1,"Glyph_Journal"))
            assert(turtle.craft(0,"Glyph_Folio") and turtle.getItemCount(10)==2)
            assert(turtle.craft(1,"Glyph_Folio") and turtle.getItemCount(10)==1)
            local book=turtle.getItemDetail(6,true)
            assert(book.name=="Glyph_Folio" and book.printout.pages==2 and not book.printout.bound)
            assert(not turtle.craft(1,"Glyph_Folio"))
            print("folio ready")
            os.pullEvent("cover")
            assert(turtle.craft(1,"Glyph_Journal") and turtle.getItemCount(10)==0 and turtle.getItemCount(11)==0)
            assert(turtle.select(6))
            book=turtle.getItemDetail(6,true)
            assert(book.name=="Glyph_Journal" and book.printout.pages==2 and book.printout.bound)
            assert(turtle.drop(1) and turtle.getItemCount()==0)
            local frame=assert(peripheral.wrap("front"))
            assert(frame.size()==1 and frame.getItemLimit(1)==1 and frame.getItemDetail(1).printout.bound)
            print("framed")
            """);
        var rover=node(13,22);
        test.when(()->rover.screen().contains("folio ready") || rover.status().equals("Ready"),145,()->{
            check(rover.screen().contains("folio ready"),"cargo combines two Prints and Fibre into a Folio / "+report(rover));
            bag.setItemStackForSlot((short)10,new ItemStack("Ingredient_Leather_Light"));
            rover.event("cover");
            test.when(()->rover.screen().contains("framed") || rover.status().equals("Ready"),120,()->{
                var journal=node(13,23).inventory().getItemStack((short)0);
                check(rover.screen().contains("framed") && !ItemStack.isEmpty(journal) &&
                    java.util.Arrays.equals(pageInks(journal),new String[]{"9","b"}) && node(13,23).screen().startsWith("A"),
                    "Rover binds a Journal then hangs both original inks in a Print Frame / "+report(rover));
                rover.powerOff(world);
            });
        });
    }

    private boolean framedLetter(PretendPlayer visitor,int code,int colour) {
        for (int id:visitor.displayNumbers("Glyph_Line")) {
            var p=visitor.position(id);
            if (p==null || p.x<=x+13 || p.x>=x+14 || p.z<=z+23.10 || p.z>=z+23.13) continue;
            var parts=visitor.actor(id).model.attachments;
            if (parts.length==1 && parts[0].texture.endsWith("/Print"+code+".png") &&
                    parts[0].model.endsWith("/Cell0_"+colour+".blockymodel")) return true;
        }
        return false;
    }

    private void showExhibit(PretendPlayer player,PretendPlayer peer,Runnable done) {
        peer.keepUp(true);
        use(player,13,23);
        use(peer,13,23);
        test.later(12,()->{
            check(player.text("BookTitle").equals("North") && peer.text("BookTitle").equals("North") &&
                framedLetter(player,65,9) && framedLetter(peer,65,9),"two visitors receive cyan ink on the mounted first page");
            player.click("Next");
            test.later(15,()->{
                check(player.text("BookTitle").equals("South") && peer.text("BookTitle").equals("South") &&
                    framedLetter(player,66,11) && framedLetter(peer,66,11) && !framedLetter(peer,65,9),
                    "turning a framed page updates both visitors and wall lettering / "+player.text("BookTitle")+
                    " / "+peer.text("BookTitle"));
                showMountedRover(player,peer,done);
            });
        });
    }

    private boolean frameRover(PretendPlayer visitor,boolean rolled) {
        for (int id:visitor.displayNumbers("Glyph_Line")) {
            var p=visitor.position(id);
            if (p==null || p.x<=x+13 || p.x>=x+14 || Math.abs(p.z-z-23.38)>.001) continue;
            var parts=visitor.actor(id).model.attachments;
            if (Math.abs(p.y-y-(rolled?.6722:.3278))>.001 || parts==null || parts.length!=2) continue;
            if (parts[0].model.endsWith("/Rover_Body.blockymodel") &&
                parts[0].texture.endsWith(rolled?"/Rover_38.png":"/Rover.png") &&
                parts[1].model.endsWith(rolled?"/Rover_Left1.blockymodel":"/Rover_Right1.blockymodel")) return true;
        }
        return false;
    }

    private void showMountedRover(PretendPlayer player,PretendPlayer peer,Runnable done) {
        var frame=node(13,23);
        var tray=frame.inventory();
        var journal=tray.getItemStack((short)0);
        tray.removeItemStackFromSlot((short)0);
        var pick=new ItemStack("Tool_Pickaxe_Iron");
        var drive=org.bson.BsonDocument.parse("{Serial:8323,Title:'Dinnerbone',Configured:true,Enamel:4,Bands:2,Fuel:345}");
        drive.put("Left",ItemStack.CODEC.encode(pick,new ExtraInfo()));
        var model=new ItemStack("Glyph_Rover").withMetadata("GlyphDrive",drive);
        check(frame.port(Direction.UP).insert(model,false)==1,"fit a programmed Rover in the Print Frame");
        test.later(16,()->{
            check(player.text("BookTitle").equals("Dinnerbone") && peer.text("BookTitle").equals("Dinnerbone") &&
                "Mounted".equals(Blocks.state(world,x+13,y,z+23)) &&
                frameRover(player,true) && frameRover(peer,true) && !framedLetter(peer,66,11),
                "two visitors see the inverted Azure left pick with trans pride bands in the frame / "+player.text("BookTitle"));
            var extracted=frame.port(Direction.UP).extract(1,stack->true,false);
            check(model.equals(extracted),"mounted Rover keeps its original drive, fuel and tool");
            tray.setItemStackForSlot((short)0,new ItemStack("Glyph_Quarry_Rover"));
            test.later(14,()->{
                check(frameRover(player,false) && frameRover(peer,false) && !frameRover(peer,true),
                    "replacing the exhibit shows a fresh Quarry Rover with the right pick");
                tray.setItemStackForSlot((short)0,journal);
                player.dismiss();
                peer.dismiss();
                test.later(8,()->fitPlate(player,done));
            });
        });
    }

    private void fitPlate(PretendPlayer player,Runnable done) {
        var actor=player.ref().getReference();
        var hand=actor.getStore().getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        var bar=hand.getInventory();
        short slot=(short)((hand.getActiveSlot()+5)%bar.getCapacity());
        var old=bar.getItemStack(slot);
        bar.setItemStackForSlot(slot,new ItemStack("Glyph_Link_Plate"));
        put(14,23,"Glyph_Data_Cable");
        test.later(4,()->use(player,14,23));
        test.later(12,()->{
            check(player.text("Device4").equals("inventory") && player.text("Toggle4").equals("Fit plate"),
                "Data Cable lists its western Print Frame / "+player.text("Device4"));
            player.click("Share4");
        });
        test.later(24,()->{
            check(ItemStack.isEmpty(bar.getItemStack(slot)) && Blocks.state(world,x+14,y,z+23).startsWith("Join"),
                "Fit plate takes one Link Plate from the hotbar");
            player.dismiss();
            bar.setItemStackForSlot(slot,old);
        });
        test.later(32,()->use(player,14,23));
        test.later(42,()->{
            check(player.text("Address").startsWith("inventory_") && player.text("CableLabel").equals("Take cable"),
                "fitted plate shares its mounted inventory / "+player.text("Mount")+" / "+player.text("Address"));
            player.click("Share0");
        });
        test.later(52,()->{
            check(player.text("Address").equals("No shared address") && player.text("Toggle").equals("Share"),
                "Hide on a plate removes its network address");
            player.click("Cable");
        });
        test.later(62,()->{
            check(player.text("CableLabel").equals("Fit cable") && Blocks.DEFAULT_STATE.equals(Blocks.state(world,x+14,y,z+23)),
                "Take cable leaves the plate in place");
            player.click("Cable");
        });
        test.later(72,()->{
            check(player.text("CableLabel").equals("Take cable") && player.text("Toggle").equals("Share"),
                "Fit cable restores the wire and keeps the face hidden");
            player.click("Unclip");
        });
        test.later(85,()->{
            check(Blocks.withoutState(Blocks.type(world,x+14,y,z+23)).getId().equals("Glyph_Data_Cable"),
                "Take plate leaves one cable in the world");
            player.dismiss();
            test.later(4,done);
        });
    }

    private void signScreen(PretendPlayer player,Runnable done) {
        if (node(11,23)==null) { done.run(); return; }
        var peer=new PretendPlayer(2);
        peer.join();
        test.when(peer::hasJoined,60*world.getTps(),()->{
            if (!test.expect(peer.hasJoined(),"Glyph sign visitor joined")) { done.run(); return; }
            player.stand(x+11.5,y+1,z+25.5);
            peer.stand(x+12.5,y+1,z+25.5);
            test.later(8,()->{ use(player,11,23); use(peer,11,23); });
            test.later(20,()->{
                check(player.text("Written1").equals("East gate") && peer.text("Written2").equals("Closed"),
                    "two visitors see the same placed inscription");
                player.type("Line2","Open");
                peer.type("Line1","West gate");
            });
            test.later(24,()->player.click("Write"));
            test.later(33,()->peer.click("Write"));
            test.later(42,()->{
                check(node(11,23).screen().equals("\nEast gate\nOpen\n") && peer.text("Reply").contains("Reload")
                    && peer.text("Written2").equals("Open"),"new sign text visible to second viewer and stale write refused");
                for (var viewer:java.util.List.of(player,peer)) {
                    boolean letter=false;
                    for (int id:viewer.displayNumbers("Glyph_Line")) {
                        var p=viewer.position(id);
                        if (p.x>x+11 && p.x<x+12 && p.z>z+23.55 && p.z<z+23.57 &&
                            viewer.actor(id).model.attachments.length==4) letter=true;
                    }
                    check(letter,"sign lettering reaches each visitor");
                }
                peer.click("Restore");
            });
            test.later(49,()->{
                check(peer.text("Reply").contains("reloaded"),"visitor can reload current sign");
                player.dismiss();
                peer.dismiss();
                test.later(4,()->showExhibit(player,peer,done));
            });
        });
    }

    private void books(PretendPlayer player,com.hypixel.hytale.server.core.inventory.container.ItemContainer bar,
                       short slot,Runnable done) {
        short other=(short)((slot+1)%bar.getCapacity()), fibre=(short)((slot+2)%bar.getCapacity());
        short leather=(short)((slot+3)%bar.getCapacity());
        var pages=new com.hypixel.hytale.codec.KeyedCodec<>("GlyphPages",com.hypixel.hytale.codec.Codec.STRING_ARRAY);
        var print=node(3,2).inventory().getItemStack((short)7);
        var notes=node(4,14).inventory().getItemStack((short)7);
        var ink=new java.util.concurrent.ConcurrentHashMap<String,String>();
        player.observePackets(packet->{
            if (packet instanceof com.hypixel.hytale.protocol.packets.interface_.CustomPage page && page.commands!=null)
                for (var c:page.commands) if (c.selector!=null && c.selector.startsWith("#Letter") && c.data!=null)
                    ink.put(c.selector,c.data);
        });
        bar.setItemStackForSlot(slot,print);
        bar.setItemStackForSlot(other,notes);
        bar.setItemStackForSlot(fibre,new ItemStack("Ingredient_Fibre",2));
        var reader=Handheld.open(player.ref(),bar,slot);
        if (!test.expect(reader!=null,"Glyph opened a Print")) { done.run(); return; }
        player.open(reader);
        test.later(4,()->{
            check(player.text("BookTitle").equals("Log") && GlyphText.printed(ink,0,76)
                && GlyphText.printed(ink,7,101),
                "opened Press output / "+player.text("BookTitle")+" / "+GlyphText.read(ink,"#Letter0"));
            int[] symbols={3,10,13,26,233,149,129,9};
            check(java.util.stream.IntStream.range(0,symbols.length).allMatch(k->
                    GlyphText.printed(ink,25+k,symbols[k]))
                && player.seen().contains("#Binding") && !player.seen().contains("#Sealed"),
                "Press preserves control pictures, CR, LF, accented ink and a trailing tab on a single row / "+
                java.util.stream.IntStream.range(0,symbols.length).mapToObj(k->GlyphText.read(ink,"#Letter"+(25+k))).toList());
            player.click("Bind");
            test.later(4,()->{
                check(print.equals(bar.getItemStack(slot)) && notes.equals(bar.getItemStack(other))
                    && bar.getItemStack(fibre).getQuantity()==2,"binding without leather kept materials");
                bar.setItemStackForSlot(leather,new ItemStack("Ingredient_Leather_Light"));
                player.click("Gather");
                test.later(4,()->{
                    var folio=bar.getItemStack(slot);
                    var expected=new String[]{"Log\nLine one\n\ue003\ue00a\ue00d\ue01a\351\225\201\ue009","Notes\nOak gate"};
                    var pigments=new String[]{"","eeebbbbb"};
                    check(folio.getItemId().equals("Glyph_Folio")
                        && java.util.Arrays.equals(expected,folio.getFromMetadataOrNull(pages))
                        && ItemStack.isEmpty(bar.getItemStack(other)) && bar.getItemStack(fibre).getQuantity()==1
                        && java.util.Arrays.equals(pigments,pageInks(folio))
                        && GlyphText.read(ink,"#Letter0").contains("#b52f28")
                        && GlyphText.read(ink,"#Letter4").contains("#354daa")
                        && GlyphText.printed(ink,26,32),
                        "two-page Folio with red and blue letters / "+player.text("Result")+" / "+GlyphText.read(ink,"#Letter0"));
                    player.click("Previous");
                    test.later(4,()->{
                        check(GlyphText.printed(ink,0,76) && player.text("State").equals("Page 1 of 2")
                            && GlyphText.printed(ink,26,10),
                            "read first page of Folio");
                        player.click("Bind");
                        test.later(4,()->{
                            var journal=bar.getItemStack(slot);
                            check(journal.getItemId().equals("Glyph_Journal")
                                && java.util.Arrays.equals(expected,journal.getFromMetadataOrNull(pages))
                                && java.util.Arrays.equals(pigments,pageInks(journal))
                                && ItemStack.isEmpty(bar.getItemStack(leather)) && ItemStack.isEmpty(bar.getItemStack(fibre)),
                                "Journal kept pages and paid one leather and fibre / "+player.text("Result"));
                            bar.setItemStackForSlot(other,notes);
                            bar.setItemStackForSlot(fibre,new ItemStack("Ingredient_Fibre"));
                            player.click("Gather");
                            player.click("Next");
                            test.later(4,()->{
                                check(GlyphText.printed(ink,0,79) && journal.equals(bar.getItemStack(slot))
                                    && !player.seen().contains("#Binding") && player.seen().contains("#Sealed")
                                    && notes.equals(bar.getItemStack(other)) && !ItemStack.isEmpty(bar.getItemStack(fibre)),
                                    "sealed Journal readable and unchanged");
                                player.observePackets(null);
                                player.dismiss();
                                test.later(4,()->workshop(player,done));
                            });
                        });
                    });
                });
            });
        });
    }

    private void workshop(PretendPlayer player,Runnable done) {
        // These fixtures use separate stations. Only the stand needs the visitor.
        // All callbacks run on this world thread. Finish every station before starting radio tests.
        int[] remaining={6};
        Runnable finished=()->{ if (--remaining[0]==0) radioTests(done); };
        new GlyphTrayTests(test,world,x+9,y-31,z+4).run(finished);
        new GlyphStandTests(test,world,x+7,y-13,z+8).run(player,finished);
        new GlyphPanelMemoryTests(test,world,x+7,y-13,z+13).run(finished);
        new GlyphStreamTests(test,world,x+18,y-13,z+14).run(finished);
        new GlyphCalendarTests(test,world,x+22,y-13,z+14).run(finished);
        new GlyphSchedulingTests(test,world,x+7,y-13,z+17).run(finished);
    }

    private void radioTests(Runnable done) {
        new GlyphRednetTests(test,world,x+12,y-13,z+17).run(()->
            new GlyphMailTests(test,world,x+12,y-13,z+20).run(()->crossWorld(done)));
    }

    private void crossWorld(Runnable done) {
        var other=Universe.get().getWorld("farshore");
        if (!test.expect(other!=null && world!=other && !other.isInThread(),"Glyph / second world available")) {
            done.run();
            return;
        }
        var prepared=PeerWorld.prepare(other,x,y,z,()->{
            if (!Blocks.place(other,x,y,z,"Glyph_Terminal",Direction.UP)
                || !Blocks.place(other,x+1,y,z,"Rock_Stone",Direction.UP)
                || !Blocks.place(other,x+1,y,z+1,"Glyph_Chime",Direction.UP)
                || !Blocks.place(other,x,y+1,z,"Soil_Dirt",Direction.UP)
                || !Blocks.place(other,x,y,z+1,"Glyph_Radio",Direction.UP)) return false;
            var peer=GlyphNode.at(other,x,y,z);
            if (peer==null) return false;
            if (DroppedItems.spawn(other,new Vector3d(x+1.5,y+1.15,z+.5),new Vector3d(),new ItemStack("Rock_Stone"))==null)
                return false;
            peer.save(other,"startup.lua","""
                local radio=peripheral.find("modem")
                radio.open(725)
                rednet.open("front")
                rednet.host("test","farshore")
                local packet
                repeat packet=table.pack(os.pullEvent("modem_message")) until packet[3]==725
                assert(packet.n==5 and packet[4]==95 and packet[6]==nil)
                local data=packet[5]
                assert(data==data.self)
                rednet.send(data.sender,{value=data.n+1},"return")
                rednet.unhost("test")
                os.shutdown()
                """);
            peer.boot(other,null);
            return true;
        });
        test.when(prepared::isDone,200,()->{
            if (!test.expect(prepared.getNow(false),"Glyph / remote radio installed")) { done.run(); return; }
            boot(20,17,"""
                rednet.open("front")
                local target
                repeat target=rednet.lookup("test","farshore") until target
                local packet={sender=os.getComputerID(),n=6}
                packet.self=packet
                peripheral.find("modem").transmit(725,95,packet)
                local sender,reply=rednet.receive("return",4)
                assert(sender==target and reply.value==7)
                print("across worlds")
                """);
            test.when(()->node(20,17).screen().contains("across worlds"),200,()->{
                check(node(20,17).screen().contains("across worlds"),"cross-world discovery, channel and reply / "+report(node(20,17)));
                node(20,17).powerOff(world);
                worldInspection(other,()->radioTower(done));
            });
        });
    }

    private void worldInspection(World other,Runnable done) {
        var terminal=node(17,17);
        var reader=new java.util.UUID(0,1);
        var blocked=new java.util.concurrent.atomic.AtomicInteger();
        var wrongThread=new java.util.concurrent.atomic.AtomicBoolean();
        var claim=MachinePermissions.register(c->{
            if (c.world()!=other || !c.action().equals("Glyph_Runic_Terminal")) return MachinePermissions.Decision.PASS;
            if (!other.isInThread() || !reader.equals(c.builder())) wrongThread.set(true);
            if (c.x()==x && c.y()==y && c.z()==z+1 && c.kind()==MachinePermissions.Kind.USE) {
                blocked.incrementAndGet();
                return MachinePermissions.Decision.DENY;
            }
            return MachinePermissions.Decision.PASS;
        });
        terminal.save(world,"startup.lua","""
            local x,y,z=commands.getBlockPosition()
            local here=commands.getDimension()
            x,z=x-17,z-17
            local world="farshore"
            local one,many=commands.getBlockInfo,commands.getBlockInfos
            assert(here~=world and one(x,y,z,world).name=="Glyph_Terminal")
            local function seesStone(selector)
                for _,e in ipairs(commands.getEntities(selector)) do
                    if e.dimension==world and e.role=="Rock_Stone" then
                        assert(e.name=="hytale:item" and e.tags["hytale:items"] and e.displayName~="")
                        assert(e.health==nil and e.maxHealth==nil and math.floor(e.Pos[1])==x+1)
                        return true
                    end
                end
                return false
            end
            assert(seesStone("@e[type=item]") and not seesStone("@e[type=item,distance=0..]"))
            print("foreign item ok")
            local function rejects(why,f,...)
                local ok,message=pcall(f,...)
                assert(not ok and tostring(message):find(why,1,true),tostring(message))
            end
            rejects("Unknown dimension",one,x,y,z,"not_a_loaded_world")
            rejects("Invalid dimension name",one,x,y,z,"")
            rejects("Co-ordinates out of range",one,x,320,z,world)
            rejects("Too many blocks",many,16,16,16,0,0,0,world)
            rejects("Block unavailable",one,x,y,z+1,world)
            rejects("Block unavailable",many,x+1,y,z+1,x,y,z,world)
            assert(one(x+1,y,z,world).name=="Rock_Stone")
            print("claim respected")
            os.pullEvent("released")
            local box=many(x+1,y+1,z+1,x,y,z,world)
            assert(#box==8)
            local expected={"Glyph_Terminal","Rock_Stone","Glyph_Radio","Glyph_Chime","Soil_Dirt"}
            for i,name in ipairs(expected) do assert(box[i].name==name,box[i].name) end
            assert(commands.getDimension()==here and one(x+17,y,z+17).name=="Glyph_Runic_Terminal")
            print("foreign area ok")
            """);
        terminal.boot(world,reader);
        test.when(()->terminal.screen().contains("claim respected") || terminal.status().equals("Ready"),140,()->{
            claim.close();
            check(terminal.screen().contains("foreign item ok"),"Runic item details span worlds until scoped by distance / "+report(terminal));
            check(terminal.screen().contains("claim respected") && blocked.get()==2,
                "Runic foreign block and area both respect the protected cell / "+report(terminal));
            check(!wrongThread.get() && blocked.get()>0,"Runic claim checked on target world with original operator");
            terminal.event("released");
            test.when(()->terminal.screen().contains("foreign area ok") || terminal.status().equals("Ready"),100,()->{
                check(terminal.screen().contains("foreign area ok"),
                    "Runic remote area sorts all axes, reads after claim release and keeps local dimension / "+report(terminal));
                terminal.powerOff(world);
                done.run();
            });
        });
    }

    private void radioTower(Runnable done) {
        check(Modems.range(0)==64 && Modems.range(96)==64 && Modems.range(319)==384 &&
            Modems.range(y+1)>144 && Modems.range(y+1)<288,"radio altitude limits");
        int sx=x+6,sz=z+22;
        var tasks=new java.util.ArrayList<java.util.concurrent.CompletableFuture<Boolean>>();
        for (int offset:new int[]{0,144,288}) {
            int at=sx+offset;
            tasks.add(PeerWorld.prepare(world,at,y,sz,()->
                Blocks.place(world,at,y,sz,"Glyph_Terminal",Direction.UP)
                && Blocks.place(world,at,y+1,sz,"Glyph_Radio",Direction.UP)));
        }
        test.when(()->tasks.stream().allMatch(java.util.concurrent.CompletableFuture::isDone),300,()->{
            if (!test.expect(tasks.stream().allMatch(f->f.getNow(false)),"Glyph / three high-altitude sites")) {
                done.run();
                return;
            }
            boot(6+144,22,"shell.run('repeat')");
            boot(6+288,22,"""
                rednet.open('top')
                local radio = peripheral.wrap("top")
                local mine = os.getComputerID() % rednet.MAX_ID_CHANNELS
                assert(radio.isOpen(rednet.CHANNEL_BROADCAST))
                assert(radio.isOpen(mine))
                rednet.host("beacons", "weather")
                assert(rednet.lookup("beacons", "weather") == os.getComputerID())
                print("listening")
                local _, side, channel, reply, packet, dist
                repeat
                  _, side, channel, reply, packet, dist =
                    os.pullEvent("modem_message")
                until type(packet) == "table" and packet.sProtocol == "ridge"
                assert(channel == 65535 and dist == 144)
                assert(packet.nMessageID and packet.nRecipient == 65535)
                assert(packet.nSender % 65500 == reply)
                local sender, msg = rednet.receive("ridge", 3)
                assert(sender == packet.nSender and msg.value == 5)
                assert(rednet.send(sender, {value = msg.value + 1}, "reply"))
                rednet.close()
                assert(not radio.isOpen(65535))
                print("wire ok")
                """);
            var middle=node(6+144,22);
            var far=node(6+288,22);
            test.when(()->middle.screen().contains("Repeating") && far.screen().contains("listening"),180,()->{
                boot(6,22,"""
                    rednet.open('top')
                    local modem = peripheral.wrap("top")
                    local range = modem.getRange()
                    assert(range > 144 and range < 288)
                    local mine = os.getComputerID()
                    assert(rednet.send(mine, "local", "loop"))
                    local id, msg = rednet.receive("loop", 1)
                    assert(id == mine and msg == "local")
                    assert(not rednet.lookup("beacons", "weather", 0))
                    local station = assert(rednet.lookup("beacons", "weather", 3))
                    local ok, why = pcall(rednet.host, "beacons", "weather")
                    assert(not ok and why:find("Hostname in use",1,true))
                    print("hostname protected")
                    rednet.broadcast({value = 5}, "ridge")
                    local sender, data = rednet.receive("reply", 4)
                    assert(sender == station and data.value == 6)
                    print("ridge ok")
                    """);
                var near=node(6,22);
                test.when(()->near.screen().contains("ridge ok") && far.screen().contains("wire ok"),210,()->{
                    check(near.screen().contains("hostname protected"),"discover and reject duplicate hostname through repeater / "+report(near));
                    check(near.screen().contains("ridge ok") && middle.screen().contains("1 modem found.") &&
                            middle.screen().matches("(?s).*\\b[1-9][0-9]* messages? repeated\\..*"),
                        "two 144-block hops / "+report(near)+" / "+report(middle));
                    check(far.screen().contains("wire ok"),"raw packet and rednet reply / "+report(far));
                    for (var d:java.util.List.of(near,middle,far)) d.powerOff(world);
                    new GlyphBackboneTests(test,world,(x&~31)+512,y&~31,z&~31).run(done);
                });
            });
        });
    }
}
