package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** A partner canister and a serialised lens compete with four cached machine handles. */
final class PartnerChargeTests {
    private static final int X = 2075, Y = 219, Z = 2057;
    private static final String BRINE = "Trial:Brine";
    private static final int ROUNDS = 100;
    private final World world;
    private final PretendPlayer user;
    private final BiConsumer<Boolean,String> check;
    private ItemPort gate, cargo;
    private EnergyStorage inlet, outlet;
    private FluidPort fill, draw;
    private int step;
    private long paused;

    PartnerChargeTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
    }

    private void test(boolean ok, String action) {
        check.accept(ok, "Partner charge " + step + " / " + action + (ok ? "" : " / " + user.text("Notice")));
    }

    private static ItemStack lens(long charge) {
        return new ItemStack("Trial_Lens").withMetadata("TrialSerial", Codec.STRING, "C-71")
            .withMetadata("TrialCharge", Codec.LONG, charge);
    }

    private void prepare() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var belt = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        belt.getInventory().clear();
        store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory().clear();
        belt.setActiveSlot((byte)0,ref,store);
        user.stand(X+.5,Y,Z+2.5);
        for (int x=X-1; x<=X; x++) for (int y=Y-1; y<=Y; y++)
            test(Blocks.type(world,x,y,Z)==BlockType.EMPTY, "Reserve clear ground outside the 256-link wall");
        test(Blocks.place(world,X,Y-1,Z,"Rock_Stone",UP) && Blocks.place(world,X-1,Y-1,Z,"Rock_Stone",UP)
            && Blocks.place(world,X-1,Y,Z,"Trial_Bench",UP), "Place a neighbour with a working claim");
        var shell = new ItemStack("Stowage_Gold_Pack");
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack("Stowage_Reservoir")) && bag.fit(new ItemStack("Stowage_Energy_Cell")),
            "Fit the Reservoir before the Energy Cell");
        test(Rechargeable.find(new ItemStack("Trial_Lens"))==null && Rechargeable.find(lens(0)).rate()==137,
            "The provider distinguishes a powered attachment from a plain lens");
        bag.items().setItemStackForSlot((short)1, lens(0), false);
        belt.getInventory().setItemStackForSlot((short)0,bag.write(shell),false);
        user.open(StorePage.carried(world, user.ref()));
    }

    private void ports() {
        gate = ItemLookup.find(world,X-1,Y,Z,DOWN.toWorld(Blocks.rotation(world,X-1,Y,Z)));
        cargo = ItemLookup.find(world,X,Y,Z,UP);
        inlet = EnergyLookup.find(world,X,Y,Z,SOUTH);
        outlet = EnergyLookup.find(world,X,Y,Z,NORTH);
        fill = FluidLookup.find(world,X,Y,Z,EAST);
        draw = FluidLookup.find(world,X,Y,Z,WEST);
        test(gate!=null && cargo!=null, "Neighbour control and pack inventory");
        test(inlet!=null && outlet!=null && fill!=null && draw!=null, "Four live connections");
    }

    private long charge() {
        var tool = cargo.extract(1, i -> "Trial_Lens".equals(i.getItemId()), true);
        var meter = Rechargeable.find(tool);
        test(meter != null && lens(meter.stored()).equals(tool), "Retain the serial and the exact meter");
        return meter.stored();
    }

    private void close() {
        test(gate.insert(new ItemStack("Trial_Stopper"),false)==1, "Claim both service slots");
        test(inlet.insert(1,false)==0 && outlet.extract(1,false)==0 && fill.insert(BRINE,1,false)==0
            && draw.extract(BRINE,1,false)==0 && cargo.extract(1,i -> true,false)==null, "Reject all cached handles");
    }

    private void open() {
        test(new ItemStack("Trial_Stopper").equals(gate.extract(1,i -> true,false)), "Release both service slots");
    }

    private void audit(int n) {
        test(inlet.getAmount()+charge()==512L+n*(271-89), "Conserve all supplied energy through round " + n);
        test(BRINE.equals(fill.fluid()) && draw.amount()==FluidContainers.VOLUME+n*(73-42)
            && cargo.extract(1, FluidContainers::empty, true)!=null, "Conserve brine and return one canister");
    }

    private void round(int n) {
        var before = outlet.getAmount();
        int amount = draw.amount();
        test(inlet.insert(271,true)==271 && outlet.extract(89,true)==Math.min(89,before) && fill.insert(BRINE,73,true)==73
            && draw.extract(BRINE,42,true)==42 && inlet.getAmount()==before && fill.amount()==amount, "Previews cost nothing");
        test(inlet.insert(271,false)==271 && outlet.extract(89,true)==89 && outlet.extract(89,false)==89 && fill.insert(BRINE,73,false)==73
            && draw.extract(BRINE,42,false)==42 && fill.insert("Water",1,false)==0, "Competing sides share the same balance");
        audit(n);
    }

    void play(int tick) {
        step = tick;
        switch (tick) {
            case 0 -> prepare();
            case 4 -> user.click("Rig");
            case 8 -> user.click("RigUnitFlow");
            case 12 -> user.click("RigUnitAuto");
            case 16 -> user.click("RigSockets",1,false);
            case 20 -> user.click("Cargo",1,true);
            case 24 -> user.click("RigUnitAuto");
            case 28 -> user.dismiss();
            case 35 -> test(PretendPlayer.placeHeld(user.ref().getReference(),new Vector3i(X,Y,Z),RotationTuple.NONE),
                "Place both active units");
            case 41 -> {
                ports();
                var full = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), BRINE);
                test(cargo.insert(full,false)==1 && inlet.insert(512,false)==512, "Seed with exactly one canister and 512 E");
                close();
            }
            case 83 -> {
                open();
                test(charge()==0 && fill.amount()==0 && outlet.getAmount()==512, "Claim held through four service pulses");
            }
            case 93 -> {
                audit(0);
                test(charge()==0, "Only the first socket works on a pulse");
            }
            case 150 -> {
                test(charge()==512 && inlet.getAmount()==0 && draw.extract(BRINE,1,false)==0, "Input only");
                user.open(StorePage.open(user.ref(),BlockModule.getBlockEntity(world,X,Y,Z)));
            }
            case 154 -> user.click("Rig");
            // Cycling through Output with an enabled pump can immediately refill the canister.
            // Pause only that fitting during the change, then run it again in two-way mode.
            case 158,170 -> user.click("RigUnitAuto");
            case 161,164,167 -> user.click("RigUnitFlow");
            case 174 -> {
                test(fill.capacity()==0 && draw.capacity()==0, "The input-only taps now stay closed");
                test(user.text("RigUnitFlowText").contains("Both"), "The final mode is bidirectional");
                user.dismiss();
            }
            case 178 -> {
                ports();
                test(fill.canInsert() && draw.canExtract(), "Only the new taps have two-way access");
            }
            case 512 -> {
                audit(40);
                paused = charge();
                test(paused>0 && paused<12_037, "Mid-charge");
                close();
            }
            case 577 -> {
                open();
                audit(40);
                test(charge()==paused, "An occupied claim suspended service mid-charge");
            }
            case 1240 -> verify();
        }
        if (tick>=192 && tick<512 && (tick-192)%8==0) round(1+(tick-192)/8);
        if (tick>=584 && tick<1064 && (tick-584)%8==0) round(41+(tick-584)/8);
    }

    void verify() {
        ports();
        audit(ROUNDS);
        test(charge()==12_037 && outlet.getAmount()==6_675 && fill.amount()==4_100,
            "Exact charge limit, remaining energy and liquid");
    }
}
