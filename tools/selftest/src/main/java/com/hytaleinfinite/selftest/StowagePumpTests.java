package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.interaction.MachinePermissions.Decision.*;

/** One finite source, one reusable bucket, one paid pack. No direct edits to fitting metadata. */
final class StowagePumpTests {
    private static final int X=2055, Y=236, Z=2060;
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemContainer bar;
    private ItemStack empty, paid;
    private MachinePermissions.Registration veto;
    private boolean switched;
    private int denied;
    StowagePumpTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world=world;
        this.user=user;
        this.check=check;
    }

    private void test(boolean ok, String message) {
        check.accept(ok,"Pump / "+message+" / "+user.text("Notice")+" / "+user.text("PackLiquid")
            +" / "+user.text("RigOption0Text")+" / "+user.text("RigOption1Text"));
    }
    private void give(ItemStack value) { bar.setItemStackForSlot((short)0,value,false); }
    private ItemStack hand() { return bar.getItemStack((short)0); }
    private ItemStack shell() { return bar.getItemStack((short)1); }
    private void setup() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref,GameMode.Adventure,store);
        var hot = store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,store);
        bar = hot.getInventory();
        bar.clear();
        store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory().clear();
        user.stand(X+.5,Y,Z+.5);
        boolean floor=true;
        for (int dx=-2; dx<=4; dx++) for (int dz=-2; dz<=2; dz++) {
            floor &= Blocks.place(world,X+dx,Y-1,Z+dz,"Rock_Stone",Direction.UP);
            if (Math.abs(dx-3)+Math.abs(dz)==1 || Math.abs(dx)+Math.abs(dz)==2)
                floor &= Blocks.place(world,X+dx,Y,Z+dz,"Rock_Stone",Direction.UP);
        }
        test(floor,"Isolated catchment");
        var item = new ItemStack(Pack.IRON);
        var bag = Pack.read(item);
        test(bag.fit(new ItemStack("Stowage_Reservoir")) && bag.fit(new ItemStack("Stowage_Advanced_Pump")),
            "Reservoir and Advanced Pump");
        bar.setItemStackForSlot((short)1,bag.write(item),false);
        paid=shell();
        give(new ItemStack(LiquidMeasure.WATER));
        veto=MachinePermissions.register(c -> {
            if (c.world()==world && c.y()==Y && c.kind()==MachinePermissions.Kind.USE) {
                if (!switched) {
                    switched=true;
                    give(new ItemStack("Ingredient_Bar_Copper"));
                }
                denied++;
            }
            return PASS;
        });
    }
    private void deny(MachinePermissions.Kind kind) {
        denied=0;
        veto=MachinePermissions.register(c -> {
            if (c.world()==world && c.kind()==kind && c.action().equals("Stowage_Pump")) {
                denied++;
                return DENY;
            }
            return PASS;
        });
    }
    private boolean source(int x,int z) { return WorldLiquids.source(Fluids.fluid(world,x,Y,z)); }
    private int poured() {
        int count=0;
        for (var face : Direction.ALL) if (face.dy==0 && source(X+face.dx,Z+face.dz)) count++;
        return count;
    }
    private void level(int amount) {
        test((amount+" mB").equals(user.text("PackLiquid")),"Expected "+amount+" mB");
    }

    void play(int step) {
        switch(step) {
            case 0 -> setup();
            case 9 -> {
                veto.close();
                test(switched && hand().getItemId().equals("Ingredient_Bar_Copper") && shell()==paid,
                    "A callback replacing the offered bucket pays nothing");
                give(new ItemStack(LiquidMeasure.WATER));
            }
            case 18 -> {
                empty=hand();
                test(empty.getItemId().equals(LiquidMeasure.BUCKET) && shell()!=paid,
                    "A newly installed Advanced Pump empties a held water bucket");
                user.open(StorePage.carried(world,user.ref()));
            }
            case 22 -> { level(1000); user.click("Rig"); }
            case 26 -> user.click("RigSockets",1,false);
            case 30 -> user.click("RigConfig");
            case 34 -> user.click("RigOption5");
            case 38 -> {
                test(user.text("RigOption0Text").equals("Drain hand") && user.text("RigOption1Text").equals("World off"),
                    "Hand and world modes are independent");
                user.click("RigOption0");
            }
            case 47 -> {
                test(hand()==empty,"The bucket just returned cannot oscillate between opposite modes");
                give(null);
            }
            case 54 -> give(empty);
            case 64 -> {
                test(hand().getItemId().equals(LiquidMeasure.WATER),"Fill a reselected bucket");
                level(0);
                deny(MachinePermissions.Kind.BREAK);
                test(Fluids.set(world,X+3,Y,Z,"Water_Source_NoRegen",1),"Single finite water source");
                user.click("RigOption1");
            }
            case 89 -> {
                veto.close();
                test(denied>0 && source(X+3,Z),"Denied source stays in the world");
                level(0);
            }
            case 114 -> {
                test(!source(X+3,Z),"A finite source is debited exactly once");
                level(1000);
                deny(MachinePermissions.Kind.PLACE);
                user.click("RigOption1");
            }
            case 139 -> {
                veto.close();
                test(denied>0 && poured()==0,"Denied placement keeps the entire bucket");
                level(1000);
            }
            case 164 -> {
                test(poured()==1,"Exactly one source returned");
                level(0);
                user.click("RigOption1");
            }
            case 168 -> user.click("RigOption1");
            case 193 -> {
                test(poured()==0,"Draw back only a source");
                level(1000);
                user.click("RigOption3");
            }
            case 200 -> {
                test(user.text("RigOption0Text").equals("Hand off") && user.text("RigOption1Text").equals("World off"),
                    "Stop disables hand and world modes");
                user.dismiss();
            }
            case 205 -> {
                bar.setItemStackForSlot((short)2,hand(),false);
                var item=shell();
                bar.setItemStackForSlot((short)1,null,false);
                give(item);
                user.stand(X+.5,Y,Z+1.5);
                test(PretendPlayer.placeHeld(user.ref().getReference(),new Vector3i(X,Y,Z),RotationTuple.NONE),
                    "Place the original shell after pouring");
            }
            case 215 -> {
                verify();
                test(bar.getItemStack((short)2).getItemId().equals(LiquidMeasure.WATER),"The refilled bucket remains in the belt");
                bar.clear();
            }
        }
    }
    void verify() {
        var port=FluidLookup.find(world,X,Y,Z,Direction.SOUTH);
        test(port!=null && port.amount()==1000 && "Water".equals(port.fluid()) && !source(X+3,Z) && poured()==0,
            "Exactly 1000 mB retained in the placed pack");
    }
}
