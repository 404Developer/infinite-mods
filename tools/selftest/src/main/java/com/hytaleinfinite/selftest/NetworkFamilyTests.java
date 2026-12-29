package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.transport.ItemFilter;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.ReturnTrip;
import java.util.UUID;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.api.world.Direction.*;

/** Optional family integrations use real devices, with a separate pack for a pending quote. */
final class NetworkFamilyTests {
    private static final String CU = "Ingredient_Bar_Copper", FE = "Ingredient_Bar_Iron";
    private static final long INPUT = pack(2054,195,2066), OUTPUT = pack(2056,195,2066), IO = pack(2058,195,2066),
        ACCESS = pack(2060,195,2066), EXTRA = pack(2062,195,2066), DRAWER = pack(2064,195,2064),
        HOPPER = offset(INPUT, UP), PIPE = offset(IO, NORTH), FILTER = offset(PIPE, NORTH), SUPPLY = offset(FILTER, NORTH),
        LINK = offset(EXTRA, SOUTH), TERMINAL = offset(LINK, SOUTH), ROVER = offset(OUTPUT, UP);
    private final World world;
    private final BiConsumer<Boolean, String> check;
    private final UUID actor = new UUID(0,44);
    private final SimpleItemContainer inventory = new SimpleItemContainer((short) 2);
    private final ReturnTrip.Slot bag = new ReturnTrip.Slot(inventory, (short) 0);
    private final ReturnTrip.Slot tag = new ReturnTrip.Slot(inventory, (short) 1);
    private ReturnTrip quote;

    NetworkFamilyTests(World world, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.check = check;
    }
    private void test(boolean ok, String text) { check.accept(ok, "Network family / " + text); }
    private void place(long p, String id, Direction face) {
        if (y(p) == 195) test(Blocks.place(world, x(p), y(p)-1, z(p), "Rock_Stone", UP), "Support " + id);
        test(Blocks.place(world, x(p), y(p), z(p), id, face), "Place " + id);
    }
    private ItemPort port(long p) { return ItemLookup.find(world, x(p), y(p), z(p), null); }
    private GlyphNode node(long p) { return GlyphNode.at(world, x(p), y(p), z(p)); }
    private int count() { return Cabinet.at(world, DRAWER).count(0); }

    void play(int step) {
        switch (step) {
            case 565 -> {
                place(HOPPER, "Signals_Hopper", UP);
                place(SUPPLY, Cabinet.CHEST, UP);
                place(FILTER, "Circuitry_Item_Filter", NORTH);
                place(PIPE, "Circuitry_Item_Pipe", UP);
                place(LINK, "Glyph_Link_Port", UP);
                place(TERMINAL, "Glyph_Terminal", UP);
            }
            case 575 -> {
                test(port(HOPPER).insert(new ItemStack(CU), false) == 1, "Hopper feed");
                test(port(SUPPLY).insert(new ItemStack(FE, 2), false) == 2
                    && port(SUPPLY).insert(new ItemStack(CU, 2), false) == 2, "Pipe feed");
                test(ItemFilter.at(world, x(FILTER), y(FILTER), z(FILTER)).remember(new ItemStack(CU)), "Select only copper");
                var result = PipeInteraction.adjust(world, x(PIPE), y(PIPE), z(PIPE), new BlockHit(NORTH, 0, 0, -.45));
                test("circuitry.routing.pull".equals(result), "Pull through item filter / " + result);
                var pc = node(TERMINAL);
                pc.save(world, "startup.lua", """
                    for _, name in ipairs(peripheral.getNames()) do
                        if peripheral.hasType(name, "Stowage_Store_Access") then
                            local it = peripheral.wrap(name).getItemDetail(1)
                            assert(it and it.name == "Ingredient_Bar_Copper")
                            print("access online")
                        end
                    end
                    """);
                pc.boot(world, actor);
            }
            case 658 -> {
                test(count() == 22 && ItemStack.isEmpty(port(HOPPER).extract(1, s -> true, true))
                    && port(SUPPLY).extract(2, s -> true, true).equals(new ItemStack(FE, 2)),
                    "Hopper and filtered pipe route three copper to the lock / " + count());
                var blank = new ItemStack(Pack.IRON);
                var pack = Pack.read(blank);
                test(pack.fit(new ItemStack(Pack.RESTOCK)) && pack.target(new ItemStack(CU), 5), "Restock target");
                inventory.setItemStackForSlot((short) 0, pack.write(blank), false);
                inventory.setItemStackForSlot((short) 1, new ItemStack(Pack.TAG), false);
                test(ReturnTrip.bind(world, ACCESS, actor, tag), "Bind using first access");
                quote = ReturnTrip.preview(world, EXTRA, actor, bag, tag, ReturnTrip.Mode.RESTOCK);
                test(quote.supplied() == 5, "Preview at second access");
                place(ROVER, "Glyph_Rover", UP);
                var rover = node(ROVER);
                rover.save(world, "startup.lua", "assert(turtle.suckDown(1)) print('rover collected')");
                rover.boot(world, actor);
            }
            case 789 -> {
                var pc = node(TERMINAL);
                var rover = node(ROVER);
                test(pc.screen().contains("access online"), "Read second access via a real Link Port / " + pc.screen());
                test(rover.screen().contains("rover collected") && count() == 21 && !quote.confirm() && !quote.confirm()
                    && Pack.read(bag.get()).items().isEmpty(), "Rover invalidates pending restock / " + rover.screen() + " / " + count());
                pc.powerOff(world);
                rover.powerOff(world);
                var now = ReturnTrip.preview(world, EXTRA, actor, bag, tag, ReturnTrip.Mode.RESTOCK);
                test(now.supplied() == 5 && now.confirm() && count() == 16 && !now.confirm(), "Re-quote after the Rover and transfer once");
                test(port(INPUT).insert(new ItemStack(CU, 3), false) == 3 && count() == 19, "Restore common fixture level");
            }
        }
    }
}
