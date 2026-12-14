package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.kinetic.belt.BeltGate;
import com.hytaleinfinite.kinetic.belt.GatePlacement;
import com.hytaleinfinite.kinetic.vault.ItemVault;
import com.hytaleinfinite.kinetic.vault.ItemVaults;
import com.hytaleinfinite.kinetic.vault.VaultPlacement;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.EAST;
import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.api.world.Direction.WEST;

/** Real sections, full stacks, cached ports, block removal and an automated pipe-to-funnel run. */
final class ItemVaultTests {
    private static final String STICK = "Ingredient_Stick";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String COPPER = "Ingredient_Bar_Copper";
    private static final String DEPOT = "Kinetic_Depot";
    private static final String PIPE = "Circuitry_Item_Pipe";

    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private ItemPort near, middle, far;

    ItemVaultTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule() {
        test.step(315, this::clear);
        test.step(318, this::build);
        test.step(324, this::shapes);
        test.step(330, this::load);
        test.step(338, this::full);
        test.step(346, this::separate);
        test.step(350, this::broken);
        test.step(358, this::rejoin);
        test.step(366, this::joined);
        test.step(452, this::transport);
        test.step(485, this::clear);
        return 486;
    }

    private void clear() {
        // Clear only these rigs. A prior interrupted run can have left a filled section here.
        for (int i = 0; i <= 25; i++) {
            for (int k = 0; k <= 19; k++) {
                if (k > 5 && k < 9 || k > 5 && i > 9 && i < 15) {
                    continue;
                }
                for (int j = 1; j <= (k >= 9 && i <= 9 ? 4 : 3); j++) {
                    ItemVault section = section(i, j, k);
                    if (section != null) {
                        while (section.extract(Integer.MAX_VALUE, stack -> true, false) != null) {
                            // Drain before cleanup so only the removal under test scatters a stack.
                        }
                    }
                    Blocks.place(world, x + i, y + j, z + k, "air", UP);
                }
            }
        }
    }

    private ItemVault section(int i, int j, int k) {
        return ItemVault.at(world, x + i, y + j, z + k);
    }

    private ItemPort port(int i, int j, int k) {
        return ItemLookup.find(world, x + i, y + j, z + k, DOWN);
    }

    private SignalReadings.Reading read(int i, int j, int k) {
        return SignalReadings.read(world, x + i, y + j, z + k, SignalReadings.Kind.AUTO);
    }

    private void place(int i, int j, int k, String id) {
        test.place(x + i, y + j, z + k, id, UP);
    }

    private void vault(int i, int k, int width, int length) {
        for (int slice = length - 1; slice >= 0; slice--) {
            for (int row = width - 1; row >= 0; row--) {
                for (int col = width - 1; col >= 0; col--) {
                    place(i + col, 2 + row, k + slice, ItemVault.BLOCK);
                }
            }
        }
    }

    private void build() {
        sweep();
        vault(1, 1, 1, 4);
        for (int dx = 6; dx <= 10; dx++) {
            for (int dz = 0; dz <= 4; dz++) {
                place(dx, 1, dz, "Rock_Stone");
            }
        }
        vault(8, 1, 1, 3);
        for (int i = 13; i <= 15; i++) {
            vault(i, 3, 1, 1);
        }
        vault(1, 10, 2, 7);
        vault(6, 10, 3, 9);
        vault(18, 10, 1, 3);
        place(16, 2, 10, DEPOT);
        place(17, 2, 10, PIPE);
        place(19, 1, 12, DEPOT);
        test.expect(Blocks.place(world, x + 19, y + 2, z + 12, "Kinetic_Funnel", GatePlacement.towards(WEST)),
            "point a funnel into the last section of the vault");
        vault(22, 10, 1, 2);
        place(23, 2, 11, PIPE);
        place(24, 2, 11, DEPOT);
    }

    private void shapes() {
        ItemVault line = section(1, 2, 1);
        ItemVault medium = section(2, 3, 15);
        ItemVault large = section(8, 4, 18);
        test.expect(line.length() == 3 && line.capacity() == 60 && section(1, 2, 4).capacity() == 20,
            "three narrow sections share sixty slots and the fourth starts a second vault");
        test.expect(medium.width() == 2 && medium.length() == 6 && medium.capacity() == 480
            && section(1, 2, 16).capacity() == 80, "two by two vaults stop at six sections long");
        test.expect(large.width() == 3 && large.length() == 9 && large.capacity() == 1620
            && read(6, 2, 10).level() == 0, "nine complete three by three slices share 1620 slots");
        test.expect("Middle".equals(Blocks.state(world, x + 1, y + 2, z + 2))
            && "WideMiddle".equals(Blocks.state(world, x + 7, y + 3, z + 14)), "connected rails show their correct middle skins");
        for (int i = 13; i <= 15; i++) {
            test.expect(ItemVaults.turn(world, x + i, y + 2, z + 3), "turn one section onto the east-west axis");
        }
        for (int i : new int[]{17, 23}) {
            int k = i == 17 ? 10 : 11;
            String result = PipeInteraction.adjust(world, x + i, y + 2, z + k, new BlockHit(WEST, -.45, 0, 0));
            test.expect("circuitry.routing.pull".equals(result), "connect a pulling pipe beside storage at " + i);
        }
        var gate = BeltGate.at(world, x + 19, y + 2, z + 12);
        if (!gate.feeding()) {
            gate.cycleFlow();
        }
    }

    private boolean fill(ItemPort port, String id, int stacks) {
        int max = new ItemStack(id, 1).getItem().getMaxStack();
        for (int i = 0; i < stacks; i++) {
            if (port.insert(new ItemStack(id, max), false) != max) {
                return false;
            }
        }
        return true;
    }

    private void load() {
        var aligned = VaultPlacement.align(world, new Vector3i(x + 16, y + 2, z + 3));
        test.expect(aligned != null && Direction.of(Blocks.rotate(aligned, 0, 0, 1)) == EAST
            && section(15, 2, 3).capacity() == 60 && "AcrossMiddle".equals(Blocks.state(world, x + 14, y + 2, z + 3)),
            "a new section finds the axis selected with the wrench");
        ItemPort inlet = port(1, 2, 3);
        test.expect(inlet.insert(new ItemStack(IRON, 3), true) == 3 && read(1, 2, 1).level() == 0, "a simulated insertion stores nothing");
        test.expect(fill(inlet, IRON, 30) && read(1, 2, 1).amount() == 30 && read(1, 2, 2).level() == 8,
            "an exactly half-full vault gives a comparator level of eight on every face");
        test.expect(fill(inlet, STICK, 30) && inlet.insert(new ItemStack(STICK, 1), false) == 0 && read(1, 2, 3).level() == 15,
            "a completely full vault refuses more and reports fifteen");
        near = port(8, 2, 1);
        middle = port(8, 2, 2);
        far = port(8, 2, 3);
        test.expect(fill(far, STICK, 20) && near.insert(new ItemStack(COPPER, 3), false) == 3
            && section(8, 2, 2).contents().size() == 1 && section(8, 2, 3).contents().isEmpty(),
            "a remote write lands in the first free physical slot");
        test.expect(port(8, 4, 18).insert(new ItemStack(STICK, 9), false) == 9 && read(6, 2, 10).level() == 1,
            "a nearly empty vault reports one across all nine slices");
        test.expect(port(16, 2, 10).insert(new ItemStack(IRON, 3), false) == 3
            && port(22, 2, 10).insert(new ItemStack(COPPER, 6), false) == 6, "supply both item pipe lines");
    }

    private void full() {
        test.expect("MiddleFull".equals(Blocks.state(world, x + 1, y + 2, z + 2))
            && "WideMiddleLoaded".equals(Blocks.state(world, x + 7, y + 3, z + 14)), "status jewels follow shared contents");
        test.expect(Inspector.inspect(world, x + 1, y + 2, z + 2).stream().anyMatch(s -> s.contains("60 / 60") && s.contains("100%")),
            "the Probe shows used slots and fullness");
        ItemVault source = section(8, 2, 2);
        ItemVault saved = ItemVault.CODEC.decode(ItemVault.CODEC.encode(source, new ExtraInfo()), new ExtraInfo());
        test.expect(saved.capacity() == 20 && is(saved.extract(8, i -> true, false), COPPER, 3)
            && is(source.clone().extract(8, i -> true, false), COPPER, 3)
            && is(far.extract(8, i -> COPPER.equals(i.getItemId()), true), COPPER, 3), "each section saves only its own independent inventory");
        test.expect(is(port(1, 2, 1).extract(2, s -> STICK.equals(s.getItemId()), false), STICK, 2)
            && read(1, 2, 3).level() == 14, "a filtered extraction reaches beyond the first twenty occupied slots");
        test.expect(is(port(6, 2, 10).extract(10, i -> true, false), STICK, 9)
            && port(8, 4, 18).extract(10, i -> true, false) == null, "two collectors cannot take the same stack");
    }

    private void separate() {
        test.expect(ItemVaults.turn(world, x + 8, y + 2, z + 2), "split the line at its loaded middle with a wrench");
        test.expect(far.extract(1, i -> true, false) == null && is(middle.extract(9, i -> true, true), COPPER, 3)
            && far.insert(new ItemStack(IRON, 7), false) == 7, "old port references immediately respect the new boundaries");
        place(8, 2, 2, "air");
    }

    private void broken() {
        test.expect(!middle.canExtract() && middle.insert(new ItemStack(STICK, 1), false) == 0
            && middle.extract(4, i -> true, false) == null, "the removed section's cached port is closed");
        test.expect(section(8, 2, 1).capacity() == 20 && section(8, 2, 3).capacity() == 20
            && near.extract(9, i -> IRON.equals(i.getItemId()), true) == null && is(far.extract(9, i -> true, true), IRON, 7),
            "the two surviving sections keep their own items after the split");
        int count = 0;
        for (var ref : DroppedItems.within(world, new Vector3d(x + 6, y, z), new Vector3d(x + 11, y + 5, z + 5))) {
            var item = world.getEntityStore().getStore().getComponent(ref, ItemComponent.getComponentType());
            if (item != null && COPPER.equals(item.getItemStack().getItemId())) {
                count += item.getItemStack().getQuantity();
            }
        }
        test.expect(count == 3, "only the broken section scatters its three copper bars, got " + count);
        sweep();
    }

    private void sweep() {
        // The test world persists between runs, including loose drops around the split.
        DroppedItems.collect(world, new Vector3d(x + 6, y, z), new Vector3d(x + 11, y + 5, z + 5),
            ContainerPort.of(new SimpleItemContainer((short) 16)));
    }

    private void rejoin() {
        place(8, 2, 2, ItemVault.BLOCK);
    }

    private void joined() {
        test.expect(section(8, 2, 2).capacity() == 60 && is(near.extract(9, i -> IRON.equals(i.getItemId()), false), IRON, 7)
            && far.extract(9, i -> IRON.equals(i.getItemId()) || COPPER.equals(i.getItemId()), false) == null,
            "rejoining restores shared access without recreating removed items");
        test.expect(!middle.canInsert(), "replacing the section never revives its old port");
    }

    private void transport() {
        test.expect(is(port(19, 1, 12).extract(64, i -> true, false), IRON, 3)
            && port(18, 2, 11).extract(64, i -> true, false) == null, "a pipe fills a vault and a funnel drains the opposite end onto a depot");
        test.expect(is(port(24, 2, 11).extract(64, i -> true, false), COPPER, 6)
            && read(22, 2, 10).amount() == 0, "an item pipe extracts from another section of the same vault");
    }

    private static boolean is(ItemStack stack, String id, int count) {
        return !ItemStack.isEmpty(stack) && id.equals(stack.getItemId()) && stack.getQuantity() == count;
    }
}
