package com.hytaleinfinite.selftest;

import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.Console;
import com.hytaleinfinite.lattice.Device;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** From native ingredients to a working storage terminal. No machine, tool,
 * processor or source of energy is supplied to the player. */
final class LatticeSurvivalTests {
    private final SelfTest test;
    private final World world;
    private final int x,y,z;
    private final PretendPlayer user=new PretendPlayer(382);
    private final CraftingManager bench=new CraftingManager();
    private ItemContainer bag;
    private Device crank,press,charger;
    private Runnable done;
    private int turns;
    private boolean finished;

    LatticeSurvivalTests(SelfTest test,World world,int x,int y,int z) {
        this.test=test;
        this.world=world;
        this.x=x;
        this.y=y;
        this.z=z;
    }

    void run(Runnable done) {
        this.done=done;
        for (int i=-2;i<=6;i++) for (int j=-2;j<=5;j++) {
            test.place(x+i,y-1,z+j,"Rock_Stone",UP);
            for (int h=0;h<3;h++) if (!Blocks.isClear(Blocks.type(world,x+i,y+h,z+j)))
                test.place(x+i,y+h,z+j,"air",UP);
        }
        test.place(x,y,z,"Bench_WorkBench",UP);
        new LatticeSmeltingTests(test,world,x-3,y,z+10).run();
        user.join();
        // Cold world generation can take longer than ten seconds before Adventure spawn.
        test.when(user::hasJoined,30*world.getTps(),this::start);
    }

    private boolean check(boolean ok,String what) {
        if (test.expect(ok,"Lattice survival • "+what)) return true;
        finish();
        return false;
    }

    private void finish() {
        if (finished) return;
        finished=true;
        done.run();
    }

    private void start() {
        if (!check(user.hasJoined(),"connect workshop operator")) return;
        user.keepUp(true);
        user.stand(x+1.5,y+.1,z-1.5);
        var actor=user.ref().getReference();
        var store=actor.getStore();
        var player=store.getComponent(actor,Player.getComponentType());
        if (player.getGameMode()!=GameMode.Adventure) Player.setGameMode(actor,GameMode.Adventure,store);
        bag=InventoryComponent.getCombined(store,actor,InventoryComponent.HOTBAR_STORAGE_BACKPACK);
        bag.clear();
        bench.setBench(world.getChunkStore(),x,y,z,Blocks.type(world,x,y,z));
        if (!check(bench.hasBenchSet() && player.getGameMode()==GameMode.Adventure,"Adventure Workbench")) return;
        for (var entry:Map.of("Bar_Iron",22,"Bar_Copper",18,"Bar_Gold",5,"Crystal_Cyan",5,
                "Crystal_Blue",4,"Crystal_Purple",1,"Charcoal",3).entrySet())
            bag.addItemStack(new ItemStack("Ingredient_"+entry.getKey(),entry.getValue()));
        if (!make("Frame",3) || !make("Crank",1) || !make("Charger",1) || !make("Inscriber",1)
                || !make("Prism",2) || !make("Silicon",2) || !make("Logic_Press",1)
                || !make("Engineering_Press",1) || !make("Silicon_Press",1)) return;
        crank=place("Crank",3,0);
        if (finished) return;
        charger=place("Charger",2,0);
        if (finished) return;
        press=place("Inscriber",4,0);
        if (finished) return;
        turn();
        test.when(()->charger.online() && press.online(),5*world.getTps(),this::charge);
    }

    private boolean make(String name,int n) {
        var ref=user.ref().getReference();
        // Follow the authored progression, including the housing we made in the previous step.
        var recipe=CraftingRecipe.getAssetMap().getAssetMap().values().stream()
            .filter(r->r.getPrimaryOutput()!=null && ("Lattice_"+name).equals(r.getPrimaryOutput().getItemId())
                && r.getId().equals("Lattice_"+name+"_Recipe_Generated_0") && r.getBenchRequirement()!=null
                && Arrays.stream(r.getBenchRequirement()).anyMatch(b->"Workbench".equals(b.id)))
            .findFirst().orElse(null);
        boolean ok=recipe!=null && bench.craftItem(ref,ref.getStore(),recipe,n,bag);
        return check(ok,"Workbench "+name+" x"+n+(ok ? "" : " remaining "+inventory()));
    }

    private Map<String,Integer> inventory() {
        var all=new TreeMap<String,Integer>();
        for (var stack:Containers.stacks(bag)) all.merge(stack.getItemId(),stack.getQuantity(),Integer::sum);
        return all;
    }

    private ItemStack take(ItemContainer from,String id) {
        return ContainerPort.of(from).extract(1,s->s.getItemId().equals(id),false);
    }

    private Device place(String name,int dx,int dz) {
        var paid=take(bag,"Lattice_"+name);
        if (!check(!ItemStack.isEmpty(paid) && user.place(paid,new Vector3i(x+dx,y,z+dz),RotationTuple.VALUES[0]),
                "place crafted "+name)) return null;
        var d=Device.at(world,x+dx,y,z+dz);
        check(d!=null && user.ref().getUuid().equals(d.builder()),"loaded "+name+" with Adventure builder");
        return d;
    }

    private void turn() {
        if (finished) return;
        if (crank.networkEnergy().getAmount()<600
                && MachineControls.at(Blocks.type(world,x+3,y,z)).press(world,x+3,y,z)) turns++;
        test.later(Math.max(1,world.getTps()/2),this::turn);
    }

    private void charge() {
        if (!check(charger.online() && press.online() && turns>0,"Crank powers both workstations")) return;
        var prism=take(bag,"Lattice_Prism");
        if (!check(!ItemStack.isEmpty(prism) && charger.port(UP).insert(prism,false)==1,"load one Prism")) return;
        test.when(()->!charger.result().isEmpty(),90*world.getTps(),()->{
            if (collect(charger.result(),"Charged_Prism")) print(0);
        });
    }

    private boolean collect(ItemContainer tray,String name) {
        var item=take(tray,"Lattice_"+name);
        return check(!ItemStack.isEmpty(item) && ContainerPort.of(bag).insert(item,false)==1,"collect "+name);
    }

    private void print(int step) {
        if (step==18) {
            assemble();
            return;
        }
        String family=step<6 ? "Silicon" : step<10 ? "Logic" : step<12 ? "Engineering" : step<16 ? "Logic" : "Engineering";
        boolean join=step>=12;
        String reagent=switch (family) {
            case "Silicon" -> "Lattice_Silicon";
            case "Logic" -> "Ingredient_Bar_Gold";
            default -> "Ingredient_Bar_Iron";
        };
        var inputs=join ? new String[]{"Lattice_"+family+"_Print","Ingredient_Bar_Copper","Lattice_Silicon_Print"}
                        : new String[]{"Lattice_"+family+"_Press",reagent};
        for (short slot=0;slot<inputs.length;slot++) {
            var item=take(bag,inputs[slot]);
            if (ItemStack.isEmpty(item)) {
                check(false,"missing "+inputs[slot]+" in "+inventory());
                return;
            }
            press.bays().setItemStackForSlot(slot,item,false);
        }
        press.changed();
        // On the first print the same crank also refills the empty Charger.
        // Ten extra 160 E turns at two per second need five more seconds.
        int timeout=step==0 ? 15 : 10;
        test.when(()->!press.result().isEmpty() && press.pressStroke()==0,timeout*world.getTps(),()->{
            if (step==0) {
                long stored=EnergyLookup.find(world,x+2,y,z,UP).getAmount();
                if (!check(stored>=1599 && turns*160L>=1599+2020+stored && !press.result().isEmpty()
                        && press.pressStroke()==0,"shared crank ran the first press and refilled the Charger • "
                        +turns+" turns, "+stored+" E reserved, "+press.processingSteps()+" work, stroke "+press.pressStroke())) return;
            }
            if (!collect(press.result(),family+(join ? "_Processor" : "_Print"))) return;
            if (!join && !collect(press.bays(),family+"_Press")) return;
            press.changed();
            if (check(press.bays().isEmpty() && press.result().isEmpty(),"Inscriber clear after cycle "+(step+1))) print(step+1);
        });
    }

    private void assemble() {
        for (var name:new String[]{"Phase_Crystal","Glass_Fibre","Formation_Core","Annihilation_Core","Terminal",
                "Memory_1K","Item_Housing","Item_Cell_1K","Glass_Cable","Drive"}) if (!make(name,1)) return;
        var drive=place("Drive",3,1);
        if (finished) return;
        place("Glass_Cable",3,2);
        if (finished) return;
        var terminal=place("Terminal",3,3);
        if (finished) return;
        var cell=take(bag,"Lattice_Item_Cell_1K");
        if (!check(!ItemStack.isEmpty(cell),"fit crafted 1K cartridge")) return;
        drive.bays().setItemStackForSlot((short)0,cell,false);
        drive.changed();
        var expected=Map.of("Lattice_Prism",3,"Lattice_Silicon",1,"Lattice_Glass_Fibre",1,"Lattice_Phase_Crystal",1,
            "Lattice_Glass_Cable",1,"Lattice_Logic_Press",1,"Lattice_Engineering_Press",1,"Lattice_Silicon_Press",1);
        if (!check(inventory().equals(expected),"all raw inputs spent and presses returned "+inventory())) return;
        test.when(terminal::online,5*world.getTps(),()->{
            if (!check(terminal.online() && drive.online(),"storage online after "+turns+" turns")) return;
            user.stand(x+2.5,y+.1,z+3.5);
            user.open(Console.open(user.ref(),BlockModule.getBlockEntity(world,x+3,y,z+3)));
            test.later(6,()->transfer(expected));
        });
    }

    private void transfer(Map<String,Integer> expected) {
        String stack="3 Lattice_Prism";
        String grid=user.slots("Hotbar").contains(stack) ? "Hotbar" : "Storage";
        int index=user.slots(grid).indexOf(stack);
        if (!check(index>=0,"find leftover crystals at terminal")) return;
        user.click(grid,index,false);
        test.later(6,()->{
            int slot=user.slots("Index").indexOf(stack);
            if (!check(slot>=0 && !inventory().containsKey("Lattice_Prism"),"store three crystals")) return;
            user.click("Index",slot,false);
            test.later(6,()->{
                if (!check(inventory().equals(expected) && !user.slots("Index").contains(stack),"retrieve exact leftovers")) return;
                user.dismiss();
                user.stand(x+1.5,y+.1,z-1.5);
                test.later(4,()->new LatticeRecipeTests(test,user,bench,bag).run(()->
                    new LatticeCutTests(test,world,x-4,y-10,z-4).visit(user,()->
                        new LatticePatternLibraryTests(test,world,x+13,y,z+1).run(()->
                            new LatticeOrderLibraryTests(test,world,x-6,y+6,z-6).run(()->
                                new LatticeRegistryTests(test,world,x-6,y+4,z-6).run(this::finish))))));
            });
        });
    }
}
