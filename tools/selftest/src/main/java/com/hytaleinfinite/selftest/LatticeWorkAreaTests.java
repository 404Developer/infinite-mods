package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.permissions.PermissionsModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Crafting;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.lattice.LabUse;
import java.util.Set;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;

/** The test rotates a drive, loads an actual cell, and restores a terminal
 * attached to a cable. The platform and the marker outside it must survive. */
record LatticeWorkAreaTests(SelfTest test,World world,int x,int y,int z,PretendPlayer user) {
    private static final String STONE="Rock_Stone";
    private static final ItemStack IRON=new ItemStack("Ingredient_Bar_Iron",37);
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice work area • "+msg); }
    private Device node(int i) { return Device.at(world,x+i,y,z+1); }
    private boolean put(int i,int j,int k,String id) { return Blocks.place(world,x+i,y+j,z+k,id,UP); }
    private String id(int i,int j,int k) { return Blocks.type(world,x+i,y+j,z+k).getId(); }

    void run(Runnable done) {
        var section=world.getChunkStore().getChunkSectionReferenceAtBlockAsync(x,y,z);
        test.when(section::isDone,150,()->{
            var ref=section.getNow(null);
            if (!check(ref!=null,"load the work area section")) { done.run();return; }
            var chunk=ref.getStore().getComponent(ref,ChunkSection.getComponentType());
            chunk.addKeepLoaded();
            var permissions=PermissionsModule.get();
            var granted=Set.of("lattice.admin");
            var id=user.ref().getUuid();
            boolean add=!user.ref().hasPermission("lattice.admin");
            if (add) permissions.addUserPermission(id,granted);
            Runnable finish=()->{
                if (add) permissions.removeUserPermission(id,granted);
                done.run();
            };
            user.stand(x+.5,y,z+.5);
            put(0,-1,0,STONE);
            var permission=MachinePermissions.register(c->c.world()==world && c.x()==x+16 && c.y()==y-1 && c.z()==z+16
                && c.kind()==MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            command("setuptestworld power","Access denied",()->{
                permission.close();
                check(Device.at(world,x+3,y,z+14)==null,"no machines when the final floor marker is protected");
                command("create","Changed 288 blocks",()->layouts(finish),finish);
            },()->{ permission.close();finish.run(); });
        });
    }

    private void command(String action,String answer,Runnable next,Runnable fail) {
        user.forgetMessages();
        var prefix=action.startsWith("setuptestworld") ? "lattice " : "lattice workarea ";
        var future=CommandManager.get().handleCommand(user.ref(),prefix+action);
        test.when(future::isDone,120,()->{
            var messages=user.messages();
            if (check(future.isDone() && !future.isCompletedExceptionally() && messages.stream().anyMatch(s->s.contains(answer)),
                action+"  "+messages)) next.run();
            else fail.run();
        });
    }

    private void layouts(Runnable done) {
        var denial=MachinePermissions.register(c->c.world()==world && c.x()==x+3 && c.z()==z+14
            && c.kind()==MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        command("setuptestworld","Access denied",()->{
            denial.close();
            check(Device.at(world,x+3,y,z+2)==null,"last-row denial leaves the first plot empty");
            command("setuptestworld","Test layout all ready",()->test.later(35,()->showcase(done)),done);
        },()->{ denial.close();done.run(); });
    }

    private long stored(int dx,int dz,String key) {
        var drive=Device.at(world,x+dx,y,z+dz);
        if (drive==null || !drive.online()) return -1;
        try (var stock=drive.beginCellTransaction()) { return stock.count(new ItemStack(key)); }
    }

    private void showcase(Runnable done) {
        var end=Device.at(world,x+12,y,z+10);
        var term=Device.at(world,x+10,y,z+6);
        var power=Device.at(world,x+3,y+1,z+14);
        check(stored(5,2,STONE)>=32,"storage example is stocked");
        check(end!=null && end.online() && end.channels()==8,"channel example runs eight terminals");
        check(power!=null && !ItemStack.isEmpty(power.bays().getItemStack((short)0)),"charger has a sample");
        String recipe="Lattice_Cut_Facade_Rock_Stone";
        if (!check(term!=null && term.online() && Crafting.request(term,recipe,1).startsWith("Queued"),
            "working pattern in crafting example")) { done.run();return; }
        String tile="Lattice_Facade_Tile_Rock_Stone";
        test.when(()->stored(4,6,tile)>0,170,()->{
            check(stored(4,6,tile)==4,"four stone facades made with supplied stock");
            command("setuptestworld storage","Clear the destination",()->command("clear","Cleared ",()->
                command("setuptestworld channels","Test layout channels ready",()->test.later(16,()->{
                    check(Device.at(world,x+3,y,z+2)==null && Device.at(world,x+12,y,z+10).online(),
                        "load just one example");
                    command("clear","Cleared 10 occupied",()->gallery(done),done);
                }),done),done),done);
        });
    }

    private void build(Runnable done) {
        if (!check(id(0,-1,16).equals("Cloth_Block_Wool_Blue") && id(16,-1,0).equals("Cloth_Block_Wool_Red")
            && id(16,-1,16).equals("Lattice_Smooth_Sky_Stone") && id(0,-1,0).equals(STONE)
            && put(1,0,1,"Lattice_Energy_Cell") && put(2,0,1,"Lattice_Smart_Cable")
            && Blocks.place(world,x+3,y,z+1,"Lattice_Drive",EAST)
            && put(4,0,1,"Lattice_Interface") && put(16,15,16,STONE) && put(17,15,16,STONE),
            "intact frame, two far-edge markers, rotated drive and local power")) { done.run();return; }
        test.later(12,()->{
            node(2).bays().setItemStackForSlot((short)NORTH.ordinal(),new ItemStack("Lattice_Terminal"),false);
            node(2).changed();
            node(3).bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
            node(3).changed();
            node(4).configure(UP,null,0,0); // This scene uses direct network inspection before and after reload.
            EnergyLookup.find(world,x+1,y,z+1,UP).insert(130000,false);
            test.when(()->node(4).online(),100,()->{
                if (!check(node(4).port(UP).insert(IRON,false)==37 && intact(),"stage 37 bars and a working terminal")) { done.run();return; }
                command("save network","Saved 5 occupied",()->deny(()->controls(done)),done);
            });
        });
    }

    private void controls(Runnable done) {
        var actor=user.ref().getReference();
        var store=actor.getStore();
        var bar=store.getComponent(actor,InventoryComponent.Hotbar.getComponentType());
        if (bar.getActiveSlot()<0) bar.setActiveSlot((byte)0,actor,store);
        var inventory=bar.getInventory();
        short active=bar.getActiveSlot();
        var before=inventory.getItemStack(active);
        inventory.setItemStackForSlot(active,new ItemStack("Lattice_Lab_Probe"),false);
        var aim=new Vector3d(x+1.5,y-.5,z+.5).sub(BlockHit.eye(store,actor));
        store.getComponent(actor,HeadRotation.getComponentType()).setRotation(Rotation3f.lookAt(aim.x,aim.y,aim.z));
        var state=store.getComponent(actor,MovementStatesComponent.getComponentType()).getMovementStates();
        var old=state.crouching;
        state.crouching=true;
        String reply;
        try { reply=LabUse.activate(user.ref(),true); }
        finally {
            state.crouching=old;
            inventory.setItemStackForSlot(active,before,false);
        }
        check(reply.equals("Work area controls"),"crouch and probe the red edge ("+reply+")");
        test.when(()->user.hasPage() && !user.text("Origin").isBlank(),100,()->{
            if (!check(user.hasPage() && user.text("Origin").contains("16 × 16 × 16"),
                    "control panel identifies the marked volume "+user.text("Origin"))) { done.run();return; }
            panel(done);
        });
    }

    private void panel(Runnable done) {
        test.later(4,()->user.type("Name","../outside"));
        test.later(10,()->user.click("Save"));
        test.later(16,()->{
            check(user.text("Reply").contains("1 to 32") && intact(),"reject invalid names without changing the scene");
            user.type("Name","network");
        });
        test.later(22,()->user.click("Save"));
        test.later(28,()->{
            check(user.text("SaveText").equals("Confirm save") && intact(),"request overwrite before changing a named scene");
            user.type("Name","control-room");
        });
        test.later(34,()->{
            check(user.text("SaveText").equals("Save"),"a different name cancels overwrite");
            user.click("Save");
        });
        test.later(40,()->{
            check(user.text("Reply").contains("Saved 5 occupied") && intact(),"save from the active page "+user.text("Reply"));
            user.click("Clear");
        });
        test.later(46,()->{
            check(user.text("ClearText").equals("Confirm clear") && intact(),"first clear click preserves the working terminal");
            user.click("Clear");
        });
        test.later(55,()->{
            check(user.text("Reply").contains("Cleared 5 occupied") && node(1)==null && node(3)==null
                && !id(16,15,16).equals(STONE) && id(17,15,16).equals(STONE),"clear through the panel leaves the outside marker");
            user.click("Load");
            test.when(this::intact,120,()->{
                check(intact(),"panel load recovers the exact 37 bars and mounted terminal "+user.text("Reply"));
                user.click("Clear");
                test.later(6,()->user.click("Clear"));
                test.later(15,()->{
                    check(node(1)==null && node(3)==null,"clear the second time to test the backup");
                    user.click("Undo");
                    test.when(this::intact,120,()->{
                        check(intact(),"panel undo recovers the charged network and inventory");
                        user.stand(x-1.5,y,z+.5);
                        test.when(()->!user.hasPage(),70,()->{
                            check(!user.hasPage(),"leaving the corner closes the controls");
                            user.stand(x+.5,y,z+.5);
                            named(done);
                        });
                    });
                });
            });
        });
    }

    private void gallery(Runnable done) {
        command("setuptestworld list","logic-print",()->command("setuptestworld radios","full-stack",()->{
            var radio=Device.at(world,x+5,y,z+15);
            check(radio!=null && radio.kind().equals("Wireless_Access_Point")
                && radio.bays().getItemStack((short)0).getQuantity()==64,"last experiment has 64 boosters");
            command("clear","Cleared ",()->command("setuptestworld interface-three","Test layout interface-three ready",
                ()->test.later(25,()->{
                    var part=Device.at(world,x+5,y,z+3);
                    check(part!=null && part.stockTargets()!=null && part.stockTargets().get(2)!=null
                        && part.stockTargets().get(2).amount()==24 && Device.at(world,x+5,y,z+7)==null,
                        "one Interface example with three orders and no second plot");
                    command("clear","Cleared ",()->providers(done),done);
                }),done),done);
        },done),done);
    }

    private void providers(Runnable done) {
        command("setuptestworld providers","Test layout providers",()->test.later(30,()->{
            String recipe="Lattice_Cut_Facade_Rock_Stone";
            String product="Lattice_Facade_Tile_Rock_Stone";
            // Two independent rows exercise the isolated east and upward faces.
            for (int row:new int[]{3,7}) {
                var terminal=Device.at(world,x+4,y,z+row);
                var assembler=Device.at(world,x+7,y+(row==3?0:1),z+row);
                var other=Device.at(world,x+8,y+1,z+row);
                check(assembler!=null && assembler.online() && (row==3 || other!=null && other.online()),
                    "powered adjacent assemblers in provider row "+row);
                String reply=terminal==null ? "Missing terminal" : Crafting.request(terminal,recipe,1);
                check(reply.startsWith("Queued"),"provider order in row "+row+" / "+reply);
            }
            test.when(()->stored(3,3,product)==4 && stored(3,7,product)==4,180,()->{
                for (int row:new int[]{3,7}) {
                    check(stored(3,row,product)==4 && stored(3,row,STONE)==63
                        && stored(3,row,"Lattice_Cable_Anchor")==60,"one paid cover batch in row "+row);
                }
                recipeBrowser(product,done);
            });
        }),done);
    }

    private void recipeBrowser(String product,Runnable done) {
        user.stand(x+4.5,y+1,z+4.5);
        var block=com.hypixel.hytale.server.core.modules.block.BlockModule.getBlockEntity(world,x+4,y,z+3);
        user.open(com.hytaleinfinite.lattice.Console.open(user.ref(),block));
        test.later(8,()->{
            check(user.hasPage() && !user.text("HomeTitle").isBlank(),"terminal opens on network storage");
            user.click("ChooseRecipe");
        });
        test.later(16,()->user.type("Search","Stone Facade"));
        test.later(24,()->{
            check(user.text("RecipeName0").equals("Stone Facade") && user.slots("RecipeIcon0").contains("1 "+product),
                "exact recipe comes before other kinds of stone");
            user.click("ReadyFilter");
        });
        test.later(32,()->{
            check(user.text("ReadyFilterText").equals("Show all recipes") && user.text("RecipeCount0").contains("Ready"),
                "filter by stored ingredients");
            user.click("Pick0");
        });
        test.later(40,()->{
            check(user.text("ActionText").equals("Craft once") && user.text("BillStatus").equals("Ingredients ready")
                && user.slots("Material0").contains("1 Lattice_Cable_Anchor") && user.slots("Material1").contains("1 "+STONE)
                && user.text("Have0").equals("60 / 4") && user.text("Have1").equals("63 / 1"),
                "show availability and actual cost before crafting");
            user.click("Action");
        });
        test.later(48,()->{
            check(user.text("BrowseStockText").equals("Show in storage") && stored(3,3,product)==8
                && stored(3,3,STONE)==62 && stored(3,3,"Lattice_Cable_Anchor")==56,
                "one direct craft paid entirely by network storage "+user.text("Reply"));
            user.click("BrowseStock");
        });
        test.later(56,()->{
            check(user.slots("Index").contains("8 "+product),"show the crafted stack in storage");
            user.click("ClearSearch");
        });
        test.later(64,()->{
            check(user.slots("Index").contains("62 "+STONE) && user.slots("Index").contains("56 Lattice_Cable_Anchor"),
                "one click clears the output filter and shows remaining ingredients");
            user.click("ManualGrid");
        });
        test.later(72,()->{
            check(user.text("SourceText").equals("Grid"),"optional manual grid remains available");
            user.dismiss();
            user.stand(x+.5,y,z+.5);
            test.later(8,()->command("clear","Cleared ",()->build(done),done));
        });
    }

    private int applicators() {
        var actor=user.ref().getReference();
        var items=InventoryComponent.getCombined(actor.getStore(),actor,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        int count=0;
        for (short i=0;i<items.getCapacity();i++) {
            var stack=items.getItemStack(i);
            if (!ItemStack.isEmpty(stack) && stack.getItemId().equals("Lattice_Colour_Applicator")) count+=stack.getQuantity();
        }
        return count;
    }

    private void named(Runnable done) {
        int before=applicators();
        command("clear","Cleared 5 occupied",()->command("setuptestworld control-room","Test layout control-room ready",
            ()->test.when(this::intact,120,()->{
                check(intact(),"saved demonstration restored through setup");
                check(before>0 && before==applicators(),"keep the existing applicator");
                done.run();
            }),done),done);
    }

    private boolean intact() {
        if (node(2)==null || node(3)==null || node(4)==null || node(2).part(NORTH)==null || !node(2).part(NORTH).online()) return false;
        var port=ItemLookup.find(world,x+4,y,z+1,UP);
        return port!=null && IRON.equals(port.extract(100,s->true,true)) && id(16,15,16).equals(STONE)
            && id(17,15,16).equals(STONE) && id(1,-1,1).equals("Lattice_Smooth_Sky_Stone")
            && UP.toWorld(Blocks.rotation(world,x+3,y,z+1))==EAST
            && EnergyLookup.find(world,x+1,y,z+1,UP).getAmount()>120000;
    }

    private void deny(Runnable done) {
        var denial=MachinePermissions.register(c->c.world()==world && c.x()==x+16 && c.y()==y+15 && c.z()==z+16
            && c.kind()==MachinePermissions.Kind.BREAK ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        command("clear","Access denied",()->{
            denial.close();
            if (!check(intact(),"late denial preserves both markers, machine charge, terminal and iron")) { done.run();return; }
            command("load network","Clear the destination",()->clear("load network",()->clear("undo",done,done),done),done);
        },()->{ denial.close();done.run(); });
    }

    private void clear(String action,Runnable next,Runnable done) {
        command("clear","Cleared 5 occupied",()->{
            if (!check(node(1)==null && node(3)==null && !id(16,15,16).equals(STONE) && id(17,15,16).equals(STONE)
                && id(1,-1,1).equals("Lattice_Smooth_Sky_Stone"),"exactly 16 cubed, no floor or neighbour changed")) { done.run();return; }
            Runnable restore=()->command(action,"Loaded demonstration",()->test.when(this::intact,120,()->{
                if (check(intact(),action+" restored rotation, storage, battery, terminal and far corner")) next.run();
                else done.run();
            }),done);
            if (action.equals("undo")) { restore.run(); return; }
            var denial=MachinePermissions.register(c->c.world()==world && c.x()==x+16 && c.y()==y+15 && c.z()==z+16
                && c.kind()==MachinePermissions.Kind.PLACE ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            command(action,"Access denied",()->{
                denial.close();
                check(node(1)==null && node(3)==null && !id(16,15,16).equals(STONE),"a protected corner prevents the entire load");
                command("load missing","No saved demonstration",restore,done);
            },()->{denial.close();done.run();});
        },done);
    }
}
