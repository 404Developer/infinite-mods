package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.stowage.Cabinet;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Only loaded by stowageFamily. Separate decks below the older workshop, in one pinned section. */
final class PartnerTests {
    static final String COPPER = "Ingredient_Bar_Copper", IRON = "Ingredient_Bar_Iron";
    final World world;
    final PretendPlayer user;
    final UUID actor = new UUID(0, 44);
    private final BiConsumer<Boolean,String> check;
    private final PartnerMachines machines;
    private final PartnerCrops crops;
    private final PartnerCases cases;
    private int tick;
    ItemContainer bar, pockets;

    PartnerTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.user = user;
        this.check = check;
        PeerWorld.prepare(world, 2060, 168, 2060, () -> true);
        machines = new PartnerMachines(this);
        crops = new PartnerCrops(this);
        cases = new PartnerCases(this);
    }

    void test(boolean ok, String message) { check.accept(ok, "Partners " + tick + " / " + message); }
    static long site(int i, int y, int j) { return pack(2051 + i, y, 2051 + j); }
    void support(long p) {
        var below = Blocks.type(world,x(p),y(p)-1,z(p));
        if (below == null || !"Rock_Stone".equals(below.getId())) place(offset(p, DOWN), "Rock_Stone", UP);
    }
    void put(long p, String id) { put(p, id, UP); }
    void put(long p, String id, Direction d) { support(p); place(p, id, d); }
    void place(long p, String id, Direction d) {
        test(Blocks.place(world, x(p), y(p), z(p), id, d), "Place " + id + " at " + x(p) + "," + y(p) + "," + z(p));
    }
    ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), null); }
    FluidPort tank(long p, Direction side) { return FluidLookup.find(world, x(p), y(p), z(p), side); }
    GlyphNode node(long p) { return GlyphNode.at(world, x(p), y(p), z(p)); }
    Cabinet store(long p) { return Cabinet.at(world, p); }
    void stand(long p) {
        for (int i = 1; i <= 3; i++) support(offset(p,0,0,i));
        user.stand(x(p)+.5, y(p), z(p)+2.5);
    }
    void hand(ItemStack item) { bar.setItemStackForSlot((short)0, item, false); }
    void placeHeld(long p) {
        test(PretendPlayer.placeHeld(user.ref().getReference(), new Vector3i(x(p),y(p),z(p)), RotationTuple.NONE),
            "Place paid host at " + p);
    }
    void clear() {
        var ref = user.ref().getReference();
        var store = ref.getStore();
        Player.setGameMode(ref, GameMode.Adventure, store);
        var hot = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0, ref, store);
        bar = hot.getInventory();
        pockets = store.getComponent(ref, InventoryComponent.Storage.getComponentType()).getInventory();
        bar.clear();
        pockets.clear();
    }

    void play(int step) {
        tick = step;
        if (step == 0) clear();
        machines.play(step);
        crops.play(step);
        cases.play(step);
    }
    void verify() {
        tick = -1;
        machines.verify();
        crops.verify();
        cases.verify();
    }
}
