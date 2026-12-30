package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.fluid.LiquidMeasure;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

/** One placed item hosts all three ports. Charge a real Circuitry tool when its owner is installed. */
final class PackUnitTests {
    private static final int X = 2066, Y = 210, Z = 2071;
    private static final String SHELL = "Stowage_Gold_Green_Pack", DRILL = "Circuitry_Electric_Drill";
    private final World world;
    private final PretendPlayer user;
    private final boolean family;
    private final BiConsumer<Boolean, String> check;
    private ItemContainer bar, pockets;
    private EnergyStorage energy;
    private FluidPort tank;

    PackUnitTests(World world, PretendPlayer user, boolean family, BiConsumer<Boolean, String> check) {
        this.world = world;
        this.user = user;
        this.family = family;
        this.check = check;
    }

    private void require(boolean ok, String message) { check.accept(ok, message + " / " + user.text("Notice")); }
    private ItemStack held() { return bar.getItemStack((short) 0); }
    private void hand(ItemStack stack) { bar.setItemStackForSlot((short) 0, stack, false); }
    private FluidPort tank(Direction side) { return FluidLookup.find(world, X, Y, Z, side); }
    private EnergyStorage energy(Direction side) { return EnergyLookup.find(world, X, Y, Z, side); }

    private void prepare() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hot = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0, ref, store);
        bar = hot.getInventory();
        pockets = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        user.stand(X+.5, Y, Z+2.5);
        for (int d = 0; d < 4; d++) require(Blocks.place(world,X,Y-1,Z+d,"Rock_Stone",Direction.UP), "Support service trial");
        var shell = new ItemStack(SHELL);
        var bag = Pack.read(shell);
        require(bag != null && bag.fit(new ItemStack("Stowage_Reservoir")) && bag.fit(new ItemStack("Stowage_Energy_Cell"))
            && bag.items().getCapacity() == 63, "Pay two rows for utility fittings");
        bag.items().setItemStackForSlot((short)0, new ItemStack(LiquidMeasure.WATER), false);
        if (family) bag.items().setItemStackForSlot((short)1, new ItemStack(DRILL), false);
        var ready = bag.write(shell);
        var cell = Rechargeable.find(ready);
        require(cell != null && cell.stored() == 0 && cell.accepts(1200) == 1024, "Placed and mobile charge share limits");
        hand(cell.add(1000));
        user.open(StorePage.carried(world, user.ref()));
    }

    private void place() {
        require(PretendPlayer.placeHeld(user.ref().getReference(),new Vector3i(X,Y,Z),RotationTuple.NONE), "Place paid utilities");
    }

    private void inspect() {
        tank = tank(Direction.SOUTH);
        energy = energy(Direction.SOUTH);
        require(tank != null && tank.amount() == 1000 && tank.capacity() == 8000 && "Water".equals(tank.fluid()),
            "Manual service emptied the bucket into the fitted reservoir");
        require(FluidLookup.identity(tank) == FluidLookup.identity(tank(Direction.NORTH)), "One tank across all faces");
        require(tank.insert("Lava", 1000, false) == 0 && tank.insert("Water", 9000, true) == 7000
            && tank.amount() == 1000 && tank.insert("Water", 750, false) == 750, "Reject mixing and preview remaining capacity");
        require(energy != null && energy.getAmount() == 1000 && energy.getCapacity() == 100000
            && energy.insert(9999, true) == 1024 && energy.getAmount() == 1000 && energy.insert(500, false) == 500,
            "Cable simulation and one paid deposit");
        try (var deny = MachinePermissions.register(contact -> MachinePermissions.Decision.DENY)) {
            require(tank.extract("Water", 50, false) == 0 && energy.extract(50, false) == 0, "Stored handles obey revoked permissions");
        }
        require(energy.getAmount() == 1500 && tank.amount() == 1750, "Reopen unchanged after denied transfers");
        user.open(StorePage.open(user.ref(), BlockModule.getBlockEntity(world,X,Y,Z)));
    }

    void play(int step) {
        switch (step) {
            case 0 -> prepare();
            case 4 -> user.click("Rig");
            case 8 -> user.click("Cargo",0,false);
            case 12 -> user.click("RigExit");
            case 16 -> user.click("Sockets",0,false);
            case 20 -> {
                require(Pack.read(held()).fitted("Stowage_Reservoir") && pockets.isEmpty(), "Cannot remove a filled fitting");
                user.dismiss();
            }
            case 24 -> place();
            case 30 -> inspect();
            case 34 -> user.click("Rig");
            case 38 -> user.click("RigUnitSide");
            case 42 -> {
                require(tank.amount() == 0 && tank(Direction.SOUTH) == null && tank(Direction.DOWN).amount() == 1750, "Closed tank face expires immediately");
                user.click("RigSockets",1,false);
            }
            case 46 -> { if (family) user.click("Cargo",1,false); }
            case 50 -> {
                require(energy.getAmount() == (family ? 988 : 1500), "A charged tool receives only its quota, remaining " + energy.getAmount());
                user.click("RigUnitFlow");
            }
            case 54 -> {
                require(!energy.canInsert() && !energy.canExtract() && energy.getCapacity() == 0
                    && energy.insert(1, false) == 0 && energy.extract(1, false) == 0, "Old cable expires on a flow change");
                energy = energy(Direction.SOUTH);
                require(energy != null && !energy.canExtract() && energy.canInsert() && energy.getAmount() == (family ? 988 : 1500),
                    "Input only, charge drill at partner rate");
                user.click("RigExit");
            }
            case 58 -> user.click("Lift");
            case 63 -> {
                require(energy.getCapacity() == 0 && !energy.canInsert() && tank(Direction.DOWN) == null, "Lift expires power and liquid ports");
                var stack = Containers.stacks(pockets).stream().filter(s -> SHELL.equals(s.getItemId())).findFirst().orElse(null);
                var bag = Pack.read(stack);
                require(bag != null && LiquidMeasure.BUCKET.equals(bag.items().getItemStack((short)0).getItemId()), "Keep container after lift");
                if (family) require(ItemEnergy.get(bag.items().getItemStack((short)1)) == 512
                    && (DRILL + "_Low").equals(bag.items().getItemStack((short)1).getItemId()), "Charged drill and charge band retained");
                pockets.clear();
                hand(stack);
                place();
            }
            case 70 -> {
                require(energy.getCapacity() == 0 && tank.amount() == 0, "New placement never reopens retired handles");
                verify();
            }
        }
    }

    void verify() {
        var tank = tank(Direction.DOWN);
        var cell = energy(Direction.NORTH);
        var items = ItemLookup.find(world,X,Y,Z,Direction.UP);
        check.accept(tank != null && tank.amount() == 1750 && "Water".equals(tank.fluid()) && tank(Direction.NORTH) == null,
            "Persist pack liquid and side");
        check.accept(cell != null && cell.getAmount() == (family ? 988 : 1500) && !cell.canExtract() && cell.canInsert(),
            "Persist pack energy and flow");
        check.accept(items != null && items.extract(1, s -> LiquidMeasure.BUCKET.equals(s.getItemId()), true) != null,
            "Pack item port remains separate");
    }
}
