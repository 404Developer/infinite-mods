package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Finish;
import com.hytaleinfinite.stowage.FinishPage;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** One brush, a mixed route and a second transaction for just one divider. */
final class PanelTests {
    private static final long HUB = pack(2061,157,2057), DRAWER = offset(HUB,1,0,0), WET = offset(HUB,-1,0,0),
        CHEST = offset(HUB,0,0,-1), RACK = offset(HUB,0,0,1), BENCH = offset(HUB,-2,0,1);
    private static final long PRESS = offset(HUB,2,0,2), TALL = offset(HUB,3,0,2), ACCESS = offset(HUB,-2,0,3);
    private static final String REDWOOD = Finish.Timber.Redwood.plank();
    private static final String FIRST = "Panels_LRB", SECOND = "Panels_LRR";
    private final World world;
    private final BiConsumer<Boolean,String> check;
    private final PretendPlayer user = new PretendPlayer(953);
    private ItemContainer bar, pockets;
    private MachinePermissions.Registration veto;
    private UUID identity;
    private int origin = -1;
    private boolean done;

    PanelTests(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
    }

    private void test(boolean valid, String label) {
        check.accept(valid, "Panel frame " + label + (valid ? "" : " / " + user.text("Summary") + " / " + user.text("Notice")));
    }

    private void put(int n, String id, int count) { bar.setItemStackForSlot((short)n,new ItemStack(id,count),false); }
    private int count(String material) {
        return java.util.stream.Stream.of(bar,pockets).flatMap(bag -> Containers.stacks(bag).stream())
            .filter(stack -> stack.getItemId().equals(material)).mapToInt(ItemStack::getQuantity).sum();
    }
    private void bill(int pale, int red, int dark) {
        test(count(Finish.LIGHT) == pale && count(REDWOOD) == red && count(Finish.DARK) == dark,
            "Expected planks " + pale + "/" + red + "/" + dark + ", held "
            + count(Finish.LIGHT) + "/" + count(REDWOOD) + "/" + count(Finish.DARK));
    }
    private void place(long p, String id) {
        test(Blocks.place(world,x(p),y(p)-1,z(p),"Rock_Stone",UP)
            && Blocks.place(world,x(p),y(p),z(p),id,UP),"Place " + id);
    }
    private void start() {
        user.keepUp(true);
        user.stand(x(HUB)+.5,y(HUB),z(HUB)+2.5);
        var ref = user.ref().getReference();
        var hot = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,ref.getStore());
        bar = hot.getInventory();
        pockets = ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
        put(0,Finish.BRUSH,1);
        put(1,Finish.LIGHT,5);
        put(2,REDWOOD,2);
        put(3,Finish.DARK,5);
        place(HUB,Cabinet.CONTROLLER);
        place(DRAWER,Cabinet.DRAWER + "_4");
        place(WET,"Stowage_Fluid_Drawer_2");
        place(CHEST,Cabinet.CHEST);
        place(RACK,"Stowage_Armoury");
        place(BENCH,Finish.BENCH);
    }
    private void open(long p) {
        var page = FinishPage.open(world,user.ref(),new Vector3i(x(p),y(p),z(p)));
        test(page != null, "Open bench or brush");
        user.open(page);
    }
    private String finish(long p) { return Blocks.finish(world,x(p),y(p),z(p)); }
    private FluidPort liquid() { return FluidLookup.findAll(world,x(WET),y(WET),z(WET),SOUTH).get(1); }
    private void painted(String route, String drawer) {
        test(finish(RACK).equals(route) && finish(WET).equals(route) && finish(DRAWER).equals(drawer)
            && finish(CHEST).isEmpty(), "Matching item and liquid faces, incompatible chest spared");
        var tray = Cabinet.at(world,DRAWER);
        test(tray != null && tray.finish().equals(drawer) && tray.locked(0) && tray.count(0) == 23
            && (identity == null || identity.equals(tray.id())), "Lock, drawer identity and paid contents");
        var port = liquid();
        test(port.amount() == 1234 && port.fluid().equals("Water"), "Liquid remains in the second compartment");
    }
    private Direction facing(long p) { return SOUTH.toWorld(Blocks.rotation(world,x(p),y(p),z(p))); }
    private void turn(long p, RotationTuple pose, String code) {
        test((pose.equals(Blocks.rotation(world,x(p),y(p),z(p))) || Blocks.reorient(world,x(p),y(p),z(p),pose))
            && pose.equals(Blocks.rotation(world,x(p),y(p),z(p))) && code.equals(finish(p)),
            "Rotate framed front " + pose.index() + " at " + p);
    }
    private void turns(int n) {
        // Hytale lists alternatives only. The original south-facing rotation is always separate.
        var all = Blocks.type(world,x(DRAWER),y(DRAWER),z(DRAWER)).getVariantRotation().getRotations();
        var compass = Blocks.type(world,x(HUB),y(HUB),z(HUB)).getVariantRotation().getRotations();
        if (n == 0) test(all.length == 63 && compass.length == 3, "All 64 and four native orientations");
        var pose = n == 0 ? RotationTuple.NONE : n == 64
            ? java.util.Arrays.stream(all).filter(r -> SOUTH.toWorld(r) == UP).findFirst().orElseThrow()
            : all[n-1];
        turn(PRESS,pose,SECOND);
        turn(TALL,pose,SECOND);
        turn(DRAWER,pose,SECOND);
        turn(WET,pose,FIRST);
        if (n <= compass.length || n == 64) {
            var yaw = n == 0 ? RotationTuple.NONE : n == 64
                ? java.util.Arrays.stream(compass).filter(r -> SOUTH.toWorld(r) == NORTH).findFirst().orElseThrow()
                : compass[n-1];
            turn(HUB,yaw,FIRST);
            turn(ACCESS,yaw,SECOND);
            turn(RACK,yaw,FIRST);
        }
        painted(FIRST,SECOND);
    }

    void play(int tick) {
        if (tick == 0) user.join();
        if (done) return;
        if (tick == 259) throw new AssertionError("Panel trial timed out");
        if (origin < 0) {
            if (!user.hasJoined()) return;
            origin = tick + 12;
        }
        switch (tick-origin) {
            case 0 -> start();
            case 6 -> {
                identity = Cabinet.at(world,DRAWER).id();
                var ore = new ItemStack("Ore_Copper",23);
                test(ItemLookup.find(world,x(DRAWER),y(DRAWER),z(DRAWER),SOUTH).insert(ore,false) == 23
                    && Cabinet.toggleLock(world,DRAWER,user.ref().getUuid(),ore.withQuantity(1)), "Fill and lock");
                test(liquid().insert("Water",1234,false) == 1234,"Fill liquid compartment");
                open(BENCH);
            }
            case 11 -> user.click("Woods");
            case 16, 36 -> user.click("Panels");
            case 21, 26, 31 -> user.click("Panel0");
            case 34 -> user.click("SingleWood");
            case 41 -> {
                test("Lightwood".equals(user.text("Zone0")) && "Redwood".equals(user.text("Zone1"))
                    && "Blackwood".equals(user.text("Zone2")), "Draft preview");
                user.click("Save");
            }
            case 46 -> {
                test(FIRST.equals(Finish.read(bar.getItemStack((short)0)).code()), "Read back three-piece brush");
                user.dismiss();
            }
            case 51 -> open(HUB);
            case 56 -> {
                test(user.text("Summary").startsWith("3 of 4") && user.text("Summary").endsWith("9 surfaces"),
                    "Exactly three compatible targets");
                user.click("Apply");
            }
            case 61 -> {
                painted("","");
                bill(5,2,5);
                test(user.text("Notice").contains("Missing"), "Short by one plank, no partial charge");
                put(2,REDWOOD,5);
                veto = MachinePermissions.register(c -> c.world() == world && c.x() == x(WET) && c.z() == z(WET)
                    && c.y() == y(WET) && Finish.BRUSH.equals(c.action()) && count(Finish.LIGHT) < 5
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
                user.click("Apply");
            }
            case 66 -> {
                veto.close();
                painted("","");
                bill(5,5,5);
                test(user.text("Notice").contains("returned"), "Liquid veto during payment refunds whole route");
                user.click("Apply");
            }
            case 71 -> {
                painted(FIRST,FIRST);
                bill(2,2,2);
                user.click("Apply");
            }
            case 76 -> {
                bill(2,2,2);
                test(user.text("Summary").startsWith("0 of 4"), "Identical designs are free");
                test(finish(HUB).isEmpty(), "Controller stays independent");
                user.click("Scope");
            }
            case 81 -> {
                test(user.text("Summary").startsWith("1 of 1"), "Controller-only quote");
                user.click("Apply");
            }
            case 86 -> {
                bill(1,1,1);
                test(finish(HUB).equals(FIRST), "Controller panels");
                user.dismiss();
            }
            case 91 -> open(BENCH);
            case 96 -> user.click("Panel2");
            case 101 -> user.click("Save");
            case 106 -> user.dismiss();
            case 111 -> open(DRAWER);
            case 116 -> {
                test(user.text("Summary").endsWith("1 surface"),"Single divider quote");
                user.click("Apply");
            }
            case 121 -> {
                bill(1,0,1);
                painted(FIRST,SECOND);
                user.dismiss();
            }
            case 126 -> {
                put(4,Finish.LIGHT,3);
                put(5,REDWOOD,6);
                place(PRESS,"Stowage_Compacting_Drawer_2");
                place(TALL,"Stowage_Compacting_Drawer_3");
                place(ACCESS,"Stowage_Store_Access");
            }
            case 131 -> open(PRESS);
            case 146 -> open(TALL);
            case 161 -> open(ACCESS);
            case 136,151,166 -> user.click("Apply");
            case 141,156,171 -> user.dismiss();
            case 176 -> {
                bill(1,0,1);
                test(ItemLookup.find(world,x(ACCESS),y(ACCESS),z(ACCESS),SOUTH) == null,
                    "Paint grants no connection to a standalone access point");
                user.disconnect();
            }
            case 213 -> {
                turns(64);
                done = true;
            }
            default -> {
                int step = tick - origin - 181;
                if (step >= 0 && step < 32) {
                    turns(2 * step);
                    turns(2 * step + 1);
                }
            }
        }
    }
    void verify() {
        painted(FIRST,SECOND);
        test(finish(HUB).equals(FIRST) && facing(HUB) == NORTH && finish(ACCESS).equals(SECOND) && facing(ACCESS) == NORTH,
            "Controller and access point independently retained on restart");
        test(finish(PRESS).equals(SECOND) && finish(TALL).equals(SECOND)
            && facing(PRESS) == UP && facing(TALL) == UP && facing(DRAWER) == UP && facing(WET) == UP,
            "Both presses, loaded drawer and liquid frame retain vertical fronts on restart");
    }
}
