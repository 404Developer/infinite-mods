package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.CisternPage;
import java.util.function.BiConsumer;

/** Two live sections, a load-bearing rack, a neighbouring supply and an independent XP bank. */
final class StowageTankTests {
    private static final int X = 2060, Y = 218, Z = 2070;
    private static final String FIELD = "Stowage_Field_Cistern", KIT = "Stowage_Gold_Kit";
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> test;
    private ItemContainer bar, pockets;
    private FluidPort retained;
    private Runnable cleanup;
    private boolean denied;
    private int tick;
    private int initial;
    private ExperienceProvider provider;

    StowageTankTests(World world, PretendPlayer user, BiConsumer<Boolean,String> test) {
        this.world=world;
        this.user=user;
        this.test=test;
    }

    private void check(boolean ok, String key) {
        test.accept(ok,"Tank fittings " + tick + " / " + key + (ok ? "" : " / " + user.text("Notice") + " / " + user.text("TankInfo")));
    }

    private void hold(String id, int n) {
        bar.clear();
        pockets.clear();
        check(bar.setItemStackForSlot((short)0,new ItemStack(id,n),false).succeeded(),"Equip " + id);
    }

    private int kits() {
        int n=0;
        for (var inv : java.util.List.of(bar,pockets)) for (short i=0; i<inv.getCapacity(); i++) {
            var item=inv.getItemStack(i);
            if (!ItemStack.isEmpty(item) && KIT.equals(item.getItemId())) n+=item.getQuantity();
        }
        return n;
    }

    private FluidPort tank(int x, int y) { return FluidLookup.find(world,x,y,Z,Direction.SOUTH); }
    private FluidPort bank() { return tank(X,Y); }
    private FluidPort xp() { return tank(X+2,Y); }

    private void open(int x, int y) {
        user.stand(x+.5,Y,Z+2.5);
        var page=CisternPage.open(user.ref(),BlockModule.getBlockEntity(world,x,y,Z));
        check(page!=null,"Open cistern");
        user.open(page);
    }

    private void prepare() {
        var ref=user.ref().getReference();
        var store=ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hot=store.getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,store);
        bar=hot.getInventory();
        pockets=store.getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        store.getComponent(ref,InventoryComponent.Armor.getComponentType()).getInventory().clear();
        hold(KIT,1);
        for (int x:new int[]{X-1,X,X+2}) {
            check(Blocks.place(world,x,Y-1,Z,"Rock_Stone",Direction.UP),"Support at " + x);
            check(Blocks.place(world,x,Y,Z,FIELD,Direction.UP),"Field tank at " + x);
        }
        check(Blocks.place(world,X,Y+1,Z,FIELD,Direction.WEST),"Upper Field section");
    }

    private void vetoAfterPayment() {
        var event=bar.registerChangeEvent(e -> denied=true);
        var protection=MachinePermissions.register(c -> denied && c.world()==world && c.x()==X && c.z()==Z
            && c.y()==Y+1 && c.kind()==MachinePermissions.Kind.BREAK
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        cleanup=() -> { event.unregister(); protection.close(); };
    }

    void play(int step) {
        tick=step;
        switch (step) {
            case 0 -> prepare();
            case 4 -> {
                retained=bank();
                check(retained!=null && retained.capacity()==16000 && retained.insert("Water",10999,false)==10999,
                    "Fill both Field sections");
                open(X,Y+1);
            }
            case 8 -> user.click("TankUpgrade");
            case 12 -> {
                check(kits()==1 && bank().capacity()==16000,"Two sections require two kits");
                user.dismiss();
                hold(LiquidMeasure.BUCKET,1);
            }
            case 14 -> {
                var ref = BlockModule.getBlockEntity(world,X,Y+1,Z);
                check(CisternPage.use(user.ref(),ref)==null && bank().amount()==9999
                    && bar.getItemStack((short)0).getItemId().equals(LiquidMeasure.WATER), "Use collects one bucket without a menu");
                check(CisternPage.use(user.ref(),ref)==null && bank().amount()==10999
                    && bar.getItemStack((short)0).getItemId().equals(LiquidMeasure.BUCKET), "Use returns one bucket without a menu");
                hold(KIT,2);
            }
            case 16 -> open(X,Y+1);
            case 20 -> user.click("TankUpgrade");
            case 24 -> {
                check(user.text("TankScope").contains("2 kits") && kits()==2,"Preview names the full charge");
                vetoAfterPayment();
                user.click("TankUpgrade");
            }
            case 28 -> {
                cleanup.run();
                check(denied && kits()==2 && bank().capacity()==16000 && bank().amount()==10999,
                    "Revoking the upper section after debit refunds both kits");
                user.dismiss();
                hold(KIT,2);
            }
            case 32 -> open(X,Y);
            case 36,40 -> user.click("TankUpgrade");
            case 44 -> {
                check(kits()==0 && retained.capacity()==0 && bank().capacity()==64000 && bank().amount()==10999
                    && FluidLookup.identity(bank())==FluidLookup.identity(tank(X,Y+1)), "Loaded Field to Gold with one new bank");
                check(Blocks.type(world,X,Y+1,Z).getId().equals("Stowage_Gold_Cistern"),"Upgrade upper skin");
                user.dismiss();
                hold("Stowage_Stack_2",1);
            }
            case 48 -> open(X,Y);
            case 52 -> user.click("TankFit");
            case 56 -> {
                check(bank().capacity()==128000 && bank().insert("Water",60001,false)==60001, "Two sections share a single stack fitting");
                user.dismiss();
                hold("Stowage_Advanced_Pump",1);
            }
            case 60 -> open(X,Y+1);
            case 64 -> user.click("TankFit");
            case 68 -> {
                check(bank().capacity()==128000 && bank().amount()==71000 && user.text("Notice").contains("Drain"),
                    "Removal blocked through upper section");
                user.click("TankNext");
            }
            case 72 -> user.click("TankFit");
            case 76 -> {
                check(tank(X-1,Y).insert("Water",203,false)==203,"West supply");
                user.click("TankMode");
            }
            case 114 -> {
                check(tank(X-1,Y).amount()==0 && bank().amount()==71203,"Pump from the fitted lower section only");
                user.dismiss();
                hold("Stowage_Disposal",1);
            }
            case 118 -> open(X,Y);
            case 122,126 -> user.click("TankNext");
            case 130 -> user.click("TankFit");
            case 134 -> {
                check(bank().insert("Water",60000,true)==56797,"Tank overflow initially refused");
                user.click("TankArm");
            }
            case 138 -> {
                check(user.text("TankScope").contains("destroy") && bank().insert("Water",60000,true)==56797,
                    "Warning cannot spend any liquid");
                user.click("TankArm");
            }
            case 142 -> {
                check(bank().insert("Water",60000,false)==60000 && bank().amount()==128000
                    && bank().insert("Lava",1,false)==0,"One consent for matching overflow only");
                user.dismiss();
                hold("Stowage_Experience_Pump",1);
            }
            case 146 -> open(X+2,Y);
            case 150 -> user.click("TankFit");
            case 154 -> {
                provider=ExperienceProvider.current();
                check(user.text("TankPart").toLowerCase(java.util.Locale.ROOT).contains("pump"),"Fit an XP pump without a hard dependency");
                if (provider==null || provider.liquid()==null) {
                    user.click("TankArm");
                } else {
                    var ref=user.ref().getReference();
                    initial=provider.points(ref);
                    check(initial>=0 && provider.exchange(ref, initial, 7, () -> true),"Set aside seven trial points");
                    user.click("TankArm");
                }
            }
            case 158 -> {
                if (provider!=null && provider.liquid()!=null) {
                    check(provider.points(user.ref().getReference())==7 && xp().amount()==0,"XP preview is free");
                    user.click("TankArm");
                } else check(xp().amount()==0 && user.text("Notice").contains("XP"),"No provider leaves an empty tank");
            }
            case 162 -> {
                if (provider!=null && provider.liquid()!=null) {
                    var ref=user.ref().getReference();
                    check(provider.points(ref)==0 && xp().amount()==7*provider.liquid().millibucketsPerPoint()
                        && xp().fluid().equals(provider.liquid().id()),"Provider rate paid once");
                    check(initial==0 || provider.exchange(ref,0,initial,() -> true),"Restore previous trial account");
                }
                user.dismiss();
                bar.clear();
                pockets.clear();
            }
            case 166 -> {
                hold(KIT,1);
                check(Blocks.place(world,X+4,Y-1,Z,"Rock_Stone",Direction.UP)
                    && Blocks.place(world,X+4,Y,Z,FIELD,Direction.UP),"One separate Field tank");
                for (int i=1;i<=5;i++) check(Blocks.place(world,X+4,Y+i,Z,"Stowage_Gold_Cistern",Direction.UP),
                    "Existing neighbouring Gold section "+i);
            }
            case 170 -> {
                check(tank(X+4,Y).insert("Water",500,false)==500
                    && tank(X+4,Y+5).insert("Water",130000,false)==130000,"Two independent tier balances");
                open(X+4,Y);
            }
            case 174 -> {
                var claim=MachinePermissions.register(c -> c.world()==world && c.x()==X+4 && c.z()==Z
                    && c.y()==Y+5 && c.kind()==MachinePermissions.Kind.USE
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                cleanup=claim::close;
                user.click("TankUpgrade");
            }
            case 178 -> {
                cleanup.run();
                check(kits()==1 && user.text("Notice").contains("access") && tank(X+4,Y).capacity()==8000,
                    "Refuse a split whose displaced top section is claimed");
                user.click("TankUpgrade");
            }
            case 182 -> {
                check(user.text("TankInfo").contains("Regroups 5") && kits()==1,"Disclose the five affected neighbours");
                check(tank(X+4,Y+1).extract("Water",1,false)==1,"Neighbour changed during review");
                user.click("TankUpgrade");
            }
            case 186 -> {
                check(kits()==1 && tank(X+4,Y).capacity()==8000 && user.text("Notice").contains("changed"),
                    "Reject a stale neighbour without charging a kit");
                user.click("TankUpgrade");
            }
            case 190 -> user.click("TankUpgrade");
            case 194 -> {
                check(kits()==0,"Upgrade the single paid section after a fresh quote");
                user.dismiss();
                bar.clear();
                pockets.clear();
            }
            case 216 -> verify();
        }
    }

    void verify() {
        var water=bank();
        test.accept(water!=null && water.amount()==128000 && water.capacity()==128000 && water.fluid().equals("Water")
            && water.insert("Water",1,true)==1 && water.insert("Lava",1,true)==0
            && FluidLookup.identity(water)==FluidLookup.identity(tank(X,Y+1)), "Gold bank retains amount, gear and overflow consent");
        var current=ExperienceProvider.current();
        int expected=current==null || current.liquid()==null ? 0 : 7*current.liquid().millibucketsPerPoint();
        test.accept(xp()!=null && xp().amount()==expected,"Separate XP tank retains the exact paid amount");
        var merged=tank(X+4,Y);
        var top=tank(X+4,Y+5);
        test.accept(merged!=null && top!=null && merged.capacity()==160000 && top.capacity()==32000
            && merged.amount()+top.amount()==130499 && FluidLookup.identity(merged)!=FluidLookup.identity(top),
            "Neighbour split preserves every paid unit on the two sides of the five-section boundary");
    }
}
