package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A powered placed pack remains readable during live transfers. Cargo changes still invalidate the page. */
final class StowageMeters {
    private final PretendPlayer player = new PretendPlayer(938);
    private final World world;
    private final boolean resume;
    private final int x,y,z;
    private final BiConsumer<Boolean,String> check;
    private int step;
    private FluidPort tank;
    private EnergyStorage cell;

    StowageMeters(World world, boolean resume, int x,int y,int z,BiConsumer<Boolean,String> check) {
        this.world = world;
        this.resume = resume;
        this.x=x; this.y=y; this.z=z;
        this.check = check;
    }

    private void test(boolean ok,String action) {
        check.accept(ok,"Pack readings " + step + " / " + action + (ok ? "" : " / " + player.text("Notice")));
    }

    private void open() {
        var page = StorePage.open(player.ref(),BlockModule.getBlockEntity(world,x,y,z));
        test(page!=null,"Reach the placed pack");
        player.open(page);
    }

    private void setup() {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        player.keepUp(true);
        player.stand(x+.5,y,z+2.5);
        if (resume) return;
        Player.setGameMode(ref,GameMode.Adventure,store);
        var belt = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        belt.getInventory().clear();
        belt.setActiveSlot((byte)0,ref,store);
        test(Blocks.place(world,x,y-1,z,"Rock_Stone",UP),"Ground");
        var shell = new ItemStack("Stowage_Gold_Pack");
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack("Stowage_Reservoir")) && bag.fit(new ItemStack("Stowage_Energy_Cell")),"Fit gauges");
        belt.getInventory().setItemStackForSlot((short)0,bag.write(shell),false);
        test(PretendPlayer.placeHeld(ref,new Vector3i(x,y,z),RotationTuple.NONE),"Place the fitted pack");
    }

    private void read(int water,int power) {
        test(player.hasPage(),"Meter-only transfers leave the inventory open");
        test(tank.amount()==water && cell.getAmount()==power,"Server balances");
        test(player.text("PackLiquid").equals(water+" mB") && player.text("PackPower").equals(power+" E"),
            "Visible amounts " + player.text("PackLiquid") + " and " + player.text("PackPower"));
    }

    private void change() {
        switch (step) {
            case 28 -> {
                test(tank.insert("Water",1,false)==1 && cell.insert(1,false)==1,"Move one unit of each resource");
            }
            case 65 -> {
                read(1,1);
                badges(true);
                test(tank.insert("Water",9000,false)==7999 && cell.insert(1024,false)==1024,"Limit one full reservoir and one cell pulse");
                test(tank.insert("Lava",500,false)==0,"No cross-fill");
            }
            case 102 -> {
                read(8000,1025);
                badges(true);
                player.click("Rig");
            }
            case 110 -> {
                test(tank.extract("Water",1750,false)==1750 && cell.extract(513,false)==513,"Drain during an open fitting view");
            }
            case 147 -> {
                read(6250,512);
                test(player.text("RigGauge").contains("6250 / 8000"),"Selected gauge stays live");
                player.click("RigUnitSide");
            }
            case 152 -> test(tank.capacity()==0 && cell.getAmount()==512,"Block the old tap, keep the cable");
            case 157,162,167,172,177,182 -> player.click("RigUnitSide");
            case 188 -> {
                test(tank.capacity()==0 && tank.extract("Water",1,false)==0,"Restoring a side cannot revive an old tap");
                tank = FluidLookup.find(world,x,y,z,UP);
                read(6250,512);
                player.click("RigExit");
            }
            case 195 -> {
                var items = ItemLookup.find(world,x,y,z,UP);
                test(items.insert(new ItemStack("Ore_Copper",3),false)==3,"Actual cargo edit");
                player.click("Cargo",0,false);
            }
            case 232 -> {
                test(!player.hasPage(),"Cargo change still closes a stale page");
                cargo();
                player.disconnect();
            }
        }
    }

    private void badges(boolean installed) {
        int[] counts = new int[2];
        Query<EntityStore> look = Query.and(ItemComponent.getComponentType(),TransformComponent.getComponentType());
        world.getEntityStore().getStore().forEachChunk(look,(chunk,buffer) -> {
            for (int i=0; i<chunk.size(); i++) {
                var stack = chunk.getComponent(i,ItemComponent.getComponentType()).getItemStack();
                var at = chunk.getComponent(i,TransformComponent.getComponentType()).getPosition();
                if (at.distanceSquared(x+.5,y+.5,z+.5)>1.0 || ItemStack.isEmpty(stack)) continue;
                boolean tank = "Stowage_Reservoir".equals(stack.getItemId());
                if (!tank && !"Stowage_Energy_Cell".equals(stack.getItemId())) continue;
                test(chunk.getComponent(i,PreventPickup.getComponentType())!=null
                    && new ItemStack(stack.getItemId()).isStackableWith(stack),"The badge carries no inventory and cannot be collected");
                test(Math.abs(at.x-(x+.5+(tank ? .36 : -.36)))<.01 && Math.abs(at.z-(z+.75))<.01,
                    "Aligned with the correct side pocket");
                counts[tank ? 0 : 1]++;
            }
        });
        int expected = installed ? 1 : 0;
        test(counts[0]==expected && counts[1]==expected,"Independent badges " + counts[0] + "/" + counts[1]);
    }

    private void cargo() {
        var items = ItemLookup.find(world,x,y,z,UP);
        test(new ItemStack("Ore_Copper",3).equals(items.extract(25,s->true,true)),"Replacement cargo untouched");
    }

    boolean tick() {
        if (step==0) player.join();
        if (step==1 && !player.hasJoined()) return false;
        if (step==10) setup();
        if (step==20) {
            tank = FluidLookup.find(world,x,y,z,UP);
            cell = EnergyLookup.find(world,x,y,z,UP);
            test(tank!=null && cell!=null,"Independent ports");
            open();
        }
        if (!resume) change();
        else if (step==40) {
            read(6250,512);
            cargo();
            badges(true);
            player.click("Lift");
        } else if (step==65) {
            test(tank.capacity()==0 && cell.getCapacity()==0,"Ports gone after lift");
            badges(false);
            player.disconnect();
        }
        return ++step > (resume ? 80 : 245);
    }
}
