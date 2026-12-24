package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.Assembly;
import com.hytaleinfinite.api.assembly.AssemblyInteraction;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.Cores;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.machine.PoweredMachines;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.LinkedHashMap;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

/** Mixed core grades, ownership, rebuilding, carried parts and the actual processor module budget. */
record CoreTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BIO = "Circuitry_Bio_Generator";
    private static final String PISTON = "Circuitry_Piston";
    private static final String COPPER = "Circuitry_Core_Copper";
    private static final String PRISM = "Circuitry_Core_Prism";
    private static final List<String> CORES = List.of("Circuitry_Machine_Frame", COPPER, "Circuitry_Core_Steel",
        "Circuitry_Core_Silicon", "Circuitry_Core_Cobalt", "Circuitry_Core_Carbon", PRISM);
    private static final String OUTLINE = "Circuitry_Outline_Frame";

    int schedule() {
        test.step(0, this::clear);
        test.step(5, this::build);
        test.step(13, this::fitParts);
        test.step(20, this::blocked);
        test.step(28, () -> test.expect(Assembly.FIT.equals(Blocks.state(world, x + 9, y, z + 5))
            && Cores.bonusSlots(world, x + 9, y, z + 5) == 0, "a fitting assembler cannot power upgrades"));
        test.step(68, () -> test.expect(Assembly.UNFOLD.equals(Blocks.state(world, x + 9, y, z + 5)),
            "mixed cores allow the normal unfolding sequence"));
        test.step(130, this::removeCore);
        test.step(130, this::transferCore);
        // Harvested items have ejection velocity. Catch the moving drop as soon as the
        // item index observes it and keep collecting through the original deadline.
        var harvested = new SimpleItemContainer((short) 4);
        for (int tick = 131; tick <= 136; tick++) test.step(tick, () -> harvestArea(harvested));
        test.step(136, () -> replaceCore(harvested));
        test.step(143, () -> test.expect(Assembly.FIT.equals(Blocks.state(world, x + 3, y, z + 5)),
            "replacing a missing core restarts the fit"));
        test.step(180, this::rack);
        test.step(194, () -> {
            checkRack(7);
            put(8, 0, 5, PRISM);
        });
        test.step(236, () -> {
            checkRack(10);
            var machine = PoweredMachines.at(world, x + 9, y, z + 5);
            machine.setEnergy(20_050_000);
            test.expect(machine.getAmount() == 20_050_000 && machine.portableCapacity() >= machine.getAmount(),
                "ten capacitors can fill the enlarged reserve and the machine can carry it");
            put(8, 0, 5, Cores.FRAME);
            put(8, 1, 5, Cores.FRAME);
            test.expect(Cores.quality(world, x + 3, y, z + 5) == 2, "the replacement copper core determines the new tower grade");
        });
        test.step(260, () -> {
            long holder = Blocks.base(world, x + 18, y, z + 7);
            test.expect(BlockPos.x(holder) != x + 18 && Cores.quality(world, x + 18, y, z + 7) == 5
                && Blocks.state(world, x + 18, y, z + 7).startsWith("BuiltIndustrial_Chiller_544R"),
                "the remaining chiller reassembles around the same cobalt core");
        });
        test.step(279, () -> {
            checkRack(4);
            var machine = PoweredMachines.at(world, x + 9, y, z + 5);
            test.expect(machine.getAmount() == 20_050_000 && machine.insert(1, false) == 0,
                "switching to plain frames keeps the excess charge without allowing more in");
        });
        replay();
        test.step(320, this::clear);
        return 321;
    }

    private void clear() {
        for (int dx = 1; dx <= 19; dx++) {
            for (int dz = 3; dz <= 7; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    Blocks.place(world, x + dx, y + dy, z + dz, "air", UP);
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String block) {
        test.place(x + dx, y + dy, z + dz, block, UP);
    }

    private void build() {
        for (int i = 0; i < CORES.size(); i++) {
            String id = CORES.get(i);
            var loose = BlockType.getAssetMap().getAsset(id);
            var part = AssemblyPart.of(loose);
            if (!test.expect(part != null && OUTLINE.equals(part.outline()) && Cores.tier(id) == i + 1,
                    id + " has tier " + (i + 1) + " and a frame outline")) {
                continue;
            }
            test.expect(dropsSelf(loose, id) && dropsSelf(loose.getBlockForState(Assembly.BUILT), id),
                id + " drops itself once when loose or built");
            if (i > 0) {
                Item item = Item.getAssetMap().getAsset(id);
                String held = "Items/Infinite/Circuitry/" + id.substring("Circuitry_".length()) + "_Held";
                test.expect(item != null && (held + ".blockymodel").equals(item.getModel())
                    && (held + ".png").equals(item.getTexture()) && id.equals(new ItemStack(id, 1).getBlockKey()),
                    id + " has a static carried model and places its own block");
            }
        }
        put(3, -1, 5, "Rock_Stone");
        put(3, 0, 5, BIO);
        test.expect(Blocks.place(world, x + 9, y, z + 5, "Circuitry_Assembler", RotationTuple.NONE), "place test assembler");
        test.expect(Blocks.place(world, x + 15, y, z + 5, "Circuitry_Refinery", SignalPlacement.along(1, 0)),
            "place rotated test refinery");
        for (int side : new int[]{-1, 1}) {
            test.expect(Blocks.place(world, x + 18 + side, y, z + 7, "Circuitry_Industrial_Chiller",
                SignalPlacement.along(0, -side)), "place a chiller facing a shared frame site");
        }
        put(18, 0, 7, CORES.get(4));
    }

    private static boolean dropsSelf(BlockType type, String id) {
        if (type == null || type.getGathering() == null || type.getGathering().getBreaking() == null) {
            return false;
        }
        var breaking = type.getGathering().getBreaking();
        var drops = BlockHarvestUtils.getDrops(type, breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
        return drops.size() == 1 && id.equals(drops.getFirst().getItemId()) && drops.getFirst().getQuantity() == 1;
    }

    private void fitParts() {
        var sites = Assemblies.of(world).missing(x + 9, y, z + 5);
        test.expect(sites.size() == 3 && sites.stream().filter(site -> site.accepts(PRISM)).count() == 2
            && sites.stream().allMatch(site -> !site.accepts(null) && !site.accepts(BIO)),
            "a core fits the two frame outlines but never the piston");
        put(8, 0, 5, COPPER);
        put(8, 1, 5, PRISM);
        put(9, 1, 5, PRISM);
        put(3, 1, 5, PRISM);

        var tower = Assemblies.of(world).missing(x + 15, y, z + 5);
        test.expect(tower.size() == 9 && tower.stream().allMatch(site -> site.clear() && CORES.stream().allMatch(site::accepts)),
            "all seven tiers fit every frame in the rotated refinery");
        int index = 0;
        for (var site : tower) {
            long pos = site.pos();
            test.place(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), CORES.get(index++ % CORES.size()), UP);
        }
    }

    private void blocked() {
        var missing = Assemblies.of(world).missing(x + 9, y, z + 5);
        test.expect(missing.size() == 1 && PISTON.equals(missing.getFirst().part()) && !missing.getFirst().clear()
            && !Assemblies.isReady(world, x + 9, y, z + 5), "occupied core positions disappear, the wrong piston remains blocked");
        put(9, 1, 5, PISTON);
    }

    private void removeCore() {
        // Other yards above this row may have dropped items. Clear them before
        // harvesting and put a ceiling over the pickup volume for this sample.
        for (int dx = 1; dx <= 5; dx++) {
            for (int dz = 3; dz <= 7; dz++) {
                put(dx, 5, dz, "Rock_Stone");
            }
        }
        harvestArea(new SimpleItemContainer((short) 32));
        test.expect(Cores.quality(world, x + 15, y, z + 5) == 31f / 9 && Cores.bonusSlots(world, x + 15, y, z + 5) == 2,
            "a rotated mixed refinery averages all nine frames before rounding down");
        var at = new Vector3i(x + 3, y + 1, z + 5);
        test.expect(Cores.quality(world, at.x, at.y, at.z) == 7 && Inspector.inspect(world, at.x, at.y, at.z).stream()
            .anyMatch(line -> line.contains("Core quality 7.00")), "the fitted core and Probe resolve the same controller");
        BlockType type = Blocks.type(world, at.x, at.y, at.z);
        var drops = type.getGathering().getBreaking();
        int filler = Blocks.section(world, at.x, at.y, at.z).getFiller(at.x, at.y, at.z);
        BlockHarvestUtils.naturallyRemoveBlock(at, type, filler, drops.getQuantity(), drops.getItemId(), drops.getDropListId(), 0,
            Blocks.sectionRef(world, at.x, at.y, at.z), world.getEntityStore().getStore(), world.getChunkStore().getStore());
    }

    private void transferCore() {
        int owner = BlockPos.x(Blocks.base(world, x + 18, y, z + 7));
        int other = owner == x + 17 ? x + 19 : x + 17;
        var missing = Assemblies.of(world).missing(other, y, z + 7);
        if (test.expect((owner == x + 17 || owner == x + 19) && Cores.quality(world, owner, y, z + 7) == 5
                && Cores.quality(world, other, y, z + 7) == 1 && missing.size() == 1 && !missing.getFirst().clear(),
                "one core belongs to exactly one of two eligible controllers")) {
            test.place(owner, y, z + 7, "air", UP);
        }
    }

    private int harvestArea(SimpleItemContainer bag) {
        return DroppedItems.collect(world, new Vector3d(x + 1, y - 1, z + 3), new Vector3d(x + 6, y + 5, z + 8),
            ContainerPort.of(bag));
    }

    private void replaceCore(SimpleItemContainer bag) {
        var stacks = Containers.stacks(bag);
        int items = stacks.stream().mapToInt(ItemStack::getQuantity).sum();
        test.expect(items == 1 && stacks.size() == 1 && PRISM.equals(stacks.getFirst().getItemId()),
            "harvesting a fitted prism core returns the original item exactly once, collected " + items + " " + stacks);
        for (int dx = 1; dx <= 5; dx++) {
            for (int dz = 3; dz <= 7; dz++) {
                put(dx, 5, dz, "air");
            }
        }
        test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x + 3, y, z + 5)) && Cores.bonusSlots(world, x + 3, y, z + 5) == 0,
            "the tower immediately loses its grade and returns to the controller");
        put(3, 1, 5, COPPER);
    }

    private void rack() {
        test.expect(Cores.quality(world, x + 9, y, z + 5) == 4.5f && Cores.bonusSlots(world, x + 8, y + 1, z + 5) == 3,
            "copper and prism average 4.5 with the piston excluded");
        for (int dy = 0; dy <= 1; dy++) {
            for (int dx = 8; dx <= 9; dx++) {
                mount(dx, dy, 4, SOUTH);
                mount(dx, dy, 6, NORTH);
            }
            mount(10, dy, 5, WEST);
        }
    }

    private void mount(int dx, int dy, int dz, Direction support) {
        test.expect(Blocks.place(world, x + dx, y + dy, z + dz, "Circuitry_Capacitor", ModulePlacement.rotation(support)),
            "mount capacitor on the assembled machine");
    }

    private void checkRack(int expected) {
        var machine = PoweredMachines.at(world, x + 9, y, z + 5);
        test.expect(machine != null && machine.moduleLimit() == expected && machine.capacitors() == expected
                && machine.fittedCapacity() == 50_000L + 2_000_000L * expected,
            "the installed cores allow exactly " + expected + " of ten capacitors");
    }

    /** Restore saved controller and state IDs in reverse order without unloading another test's chunk. */
    private void replay() {
        var saved = new LinkedHashMap<Long, String>();
        test.step(242, () -> {
            long pos = BlockPos.pack(x + 15, y, z + 5);
            saved.put(pos, Blocks.type(world, x + 15, y, z + 5).getId());
            for (long p : Assemblies.parts(world, pos)) {
                saved.put(p, Blocks.type(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p)).getId());
            }
            for (long p : saved.keySet()) {
                test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), "air", UP);
            }
        });
        test.step(252, () -> saved.sequencedEntrySet().reversed().forEach(entry -> {
            long p = entry.getKey();
            test.expect(Blocks.place(world, BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), entry.getValue(),
                SignalPlacement.along(1, 0)), "restore graded part or controller");
        }));
        test.step(266, () -> test.expect(saved.size() == 10 && Assemblies.isReady(world, x + 15, y, z + 5)
            && Cores.quality(world, x + 15, y, z + 5) == 31f / 9, "loading built states reconstructs quality without another unfold"));
    }

    /** Use the empty space above the previous test, outside its still active outline watch. */
    static void use(SelfTest test, World world, PretendPlayer player, int x, int y, int z, Runnable then) {
        var entity = player.ref().getReference();
        var store = entity.getStore();
        var hotbar = store.getComponent(entity, InventoryComponent.Hotbar.getComponentType());
        hotbar.setActiveSlot((byte) 0, entity, store);
        hotbar.getInventory().clear();
        String ghost = OUTLINE + " " + (x + .5) + " " + (y + 2.5) + " " + (z + .5);
        player.forgetParticles();
        test.later(3, () -> test.place(x, y + 1, z, BIO, UP));
        test.later(7, () -> {
            test.expect(!player.particlesLeft().contains(ghost), "the unwatched tower has no outline with an empty hand");
            hotbar.getInventory().setItemStackForSlot((short) 0, new ItemStack(PRISM, 2));
        });
        test.later(15, () -> {
            test.expect(player.particlesLeft().contains(ghost), "an upgraded core in hand shows the frame outline");
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    if (chunk.getReferenceTo(i).equals(entity)) {
                        var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                        var context = InteractionContext.forInteraction(manager, entity, InteractionType.Use, buffer);
                        AssemblyInteraction.use(world, buffer, context, context.getHeldItem(), new Vector3i(x, y + 1, z));
                    }
                }
            });
        });
        test.later(22, () -> {
            var left = hotbar.getInventory().getItemStack((short) 0);
            var fitted = Blocks.withoutState(Blocks.type(world, x, y + 2, z));
            test.expect(left != null && PRISM.equals(left.getItemId()) && left.getQuantity() == 1
                && fitted != null && PRISM.equals(fitted.getId())
                && "BuiltBio_Generator_454R0".equals(Blocks.state(world, x, y + 2, z))
                && !player.particlesLeft().contains(ghost), "F installs one held prism, retains its tier and clears its outline");
            hotbar.getInventory().clear();
            Blocks.place(world, x, y + 1, z, "air", UP);
            Blocks.place(world, x, y + 2, z, "air", UP);
            // The assembly index releases the previous controller on its next world tick.
            test.later(3, () -> {
                test.expect(!Assemblies.of(world).isBuilt(x, y + 1, z), "the finished tower released this socket");
                new AssemblyPracticeTests(test, world, x, y + 1, z).safety(player);
                then.run();
            });
        });
    }
}
