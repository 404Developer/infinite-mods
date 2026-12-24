package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.circuitry.ui.FieldPage;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** Place while online, leave the world and log out, then work under native protection listeners. */
record FieldContactTests(SelfTest test, World world, int x, int y, int z) {
    private static final int BRIDGE = 3, PAYLOAD = 8, FIXTURE = 13, BENCH = 16, SWAP = 18, BREAK = 23, SAW = 27;
    private static final int GRASS = 5, DRY = 10, DRAIN = 20;
    private static final String STONE = "Rock_Stone";
    private static final String LOG = "Wood_Oak_Trunk";
    private static final List<Integer> SITES = List.of(BRIDGE, GRASS, PAYLOAD, DRY, FIXTURE, BENCH, SWAP, DRAIN, BREAK, SAW);
    private static volatile Trial active;

    private static final class Trial {
        final FieldContactTests rig;
        final UUID owner;
        int cancelled, redirected, swapped, filler;
        Trial(FieldContactTests rig, UUID owner) { this.rig = rig; this.owner = owner; }
    }

    static final class Protection extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Protection() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override
        public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            ConstructionPowerTests.interrupt(store.getExternalData().getWorld(), event);
            NativeSurvivalTests.veto(store.getExternalData().getWorld(), event);
            FieldRetryTests.veto(store.getExternalData().getWorld(), event);
            MushroomFieldTests.veto(store.getExternalData().getWorld(), chunk.getComponent(i, PlayerRef.getComponentType()), event);
            var trial = active;
            if (trial == null || trial.rig.world != store.getExternalData().getWorld()
                    || !trial.owner.equals(chunk.getComponent(i, PlayerRef.getComponentType()).getUuid())) return;
            var rig = trial.rig;
            var at = event.getTargetBlock();
            if (at == null || at.y != rig.y || at.z != rig.z + 1) return;
            switch (at.x - rig.x) {
                case BRIDGE -> {
                    trial.cancelled++;
                    event.setCancelled(true);
                }
                case PAYLOAD -> {
                    trial.redirected++;
                    event.setTargetBlock(new Vector3i(at).add(1, 0, 0));
                }
                case BENCH - 1 -> {
                    trial.filler++;
                    event.setCancelled(true);
                }
                case SWAP -> {
                    trial.swapped++;
                    rig.head(SWAP).input().setItemStackForSlot((short) 0, new ItemStack("Rock_Quartzite"), false);
                    rig.head(SWAP).setEnergy(0);
                }
            }
        }
    }

    void install(PretendPlayer owner) {
        for (int dx : SITES) {
            var pos = new Vector3i(x + dx, y, z);
            var id = switch (dx) {
                case SAW -> FieldMachines.CUTTER;
                case BREAK -> FieldMachines.BREAKER;
                case GRASS, DRY, DRAIN -> FieldMachines.FERTILIZER;
                default -> FieldMachines.PLACER;
            };
            owner.stand(x + dx + .5, y, z - 1.5);
            test.expect(owner.place(new ItemStack(id), pos, RotationTuple.NONE),
                "install the protected field head at " + dx);
            if (dx != BRIDGE && dx != FIXTURE) test.place(x + dx, y - 1, z + 1, STONE, Direction.UP);
        }
        test.place(x + BENCH - 1, y - 1, z + 1, STONE, Direction.UP);
        test.place(x + BREAK, y, z + 1, STONE, Direction.UP);
        test.place(x + SAW, y - 1, z + 1, "Soil_Dirt", Direction.UP);
        for (int i = 0; i < 3; i++) test.place(x + SAW, y + i, z + 1, LOG, Direction.UP);
        test.place(x + SAW, y + 3, z + 1, "Plant_Leaves_Oak", Direction.UP);
        test.place(x + GRASS, y, z + 6, FieldMachines.CUTTER, Direction.UP);
        test.place(x + GRASS, y - 1, z + 7, "Soil_Dirt", Direction.UP);
        for (int i = 0; i < 3; i++) test.place(x + GRASS, y + i, z + 7, LOG, Direction.UP);
        test.place(x + GRASS, y + 3, z + 7, "Plant_Leaves_Oak", Direction.UP);
        test.later(6, () -> {
            for (int dx : SITES) for (var part : Assemblies.of(world).missing(x + dx, y, z)) {
                test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
            }
        });
    }

    private FieldMachine head(int dx) { return FieldMachines.at(world, x + dx, y, z); }
    private boolean empty(int dx) { return Blocks.type(world, x + dx, y, z + 1) == BlockType.EMPTY; }

    void run(PretendPlayer visitor, UUID owner, Runnable next) {
        var trial = new Trial(this, owner);
        var tank = PortableTank.unpack(new ItemStack(PortableTank.LARGE));
        tank.insert("Diesel", 13_457, false);
        var packed = tank.packed();
        visitor.stand(x + BRIDGE + .5, y, z - 1.5);
        for (int dx : List.of(BRIDGE, PAYLOAD, FIXTURE, BENCH, SWAP)) {
            var stock = dx == PAYLOAD ? packed : new ItemStack(dx == FIXTURE ? "Furniture_Crude_Chest_Small"
                : dx == BENCH ? "Bench_WorkBench" : STONE);
            var port = ItemLookup.find(world, x + dx, y, z, Direction.UP);
            test.expect(port != null && port.insert(stock, false) == 1, "feed one unit at field head " + dx);
        }
        head(BRIDGE).setEnergy(400);
        fertilizers(owner);
        crowdedSapling();
        lowCharge();
        head(FIXTURE).toggleBridge();
        head(FIXTURE).setEnergy(400);
        var leaf = new Vector3i(x + SAW, y + 3, z + 1);
        var crown = BreakGuard.protect(world, leaf);
        head(SAW).setEnergy(310);
        visitor.open(FieldPage.placer(visitor.ref(), world, new Vector3i(x + BRIDGE, y, z)));
        test.later(2 * world.getTps(), () -> {
            crown.close();
            test.expect(crown.denied() > 0 && owner.equals(crown.actor()) && head(SAW).getAmount() == 310
                    && head(SAW).output().isEmpty() && !empty(SAW)
                    && "Plant_Leaves_Oak".equals(Blocks.type(world, leaf.x, leaf.y, leaf.z).getId()),
                "a native leaf veto under the logged-out cutter owner holds the entire stroke");
            test.expect("Grounded".equals(visitor.text("Bridge #Caption")) && !head(BRIDGE).bridge()
                    && head(BRIDGE).getAmount() == 400 && empty(BRIDGE), "original Grounded mode waits for a floor");
            test.expect("Input above".equals(visitor.text("Ports #Caption")) && !head(BRIDGE).allFaces(),
                "field input is still on top by default");
            active = trial;
            var veto = BreakGuard.protect(world, new Vector3i(x + BREAK, y, z + 1));
            visitor.click("Bridge");
            visitor.click("Ports");
            head(PAYLOAD).setEnergy(400);
            head(BENCH).setEnergy(400);
            head(SWAP).setEnergy(400);
            if (head(BREAK).crops()) head(BREAK).toggleCrops();
            head(BREAK).cycleMode();
            head(BREAK).setEnergy(5240);
            test.later(8, () -> {
                var saved = FieldMachine.CODEC.decode(FieldMachine.CODEC.encode(head(BRIDGE), new ExtraInfo()), new ExtraInfo());
                test.expect("Bridge".equals(visitor.text("Bridge #Caption")) && saved.bridge() && head(BRIDGE).clone().bridge(),
                    "select Bridge from the real screen and retain it across a reload");
                test.expect("All faces".equals(visitor.text("Ports #Caption")) && saved.allFaces()
                        && ItemLookup.find(world, x + BRIDGE, y, z, Direction.WEST) != null,
                    "the transfer button enables the Placer's side tray without changing Bridge");
                visitor.dismiss();
            });
            test.later(4 * world.getTps(), () -> {
                active = null;
                veto.close();
                test.expect(trial.cancelled > 0 && head(BRIDGE).getAmount() == 400 && !head(BRIDGE).input().isEmpty()
                        && empty(BRIDGE), "the absent builder's ordinary placement event can veto Bridge");
                test.expect(trial.redirected > 0 && empty(PAYLOAD) && empty(PAYLOAD + 1)
                        && head(PAYLOAD).getAmount() == 400 && packed.equals(head(PAYLOAD).input().getItemStack((short) 0)),
                    "redirecting a packed tank preserves both target cells, all liquid and the original charge");
                test.expect(trial.filler > 0 && empty(BENCH - 1) && empty(BENCH) && head(BENCH).getAmount() == 400
                        && new ItemStack("Bench_WorkBench").equals(head(BENCH).input().getItemStack((short) 0)),
                    "the absent builder's native veto on the second bench cell preserves the item and payment");
                test.expect(trial.swapped == 1 && empty(SWAP)
                        && new ItemStack("Rock_Quartzite").equals(head(SWAP).input().getItemStack((short) 0)),
                    "a listener changing the item and power invalidates the approved stroke");
                test.expect(veto.denied() > 0 && owner.equals(veto.actor()) && !empty(BREAK)
                        && head(BREAK).getAmount() == 5240 && head(BREAK).output().isEmpty(),
                    "native break denial retains a real block and all energy under the correct UUID");
                test.later(4 * world.getTps(), () -> {
                    test.expect(STONE.equals(Blocks.type(world, x + BRIDGE, y, z + 1).getId())
                            && head(BRIDGE).input().isEmpty() && head(BRIDGE).getAmount() == 0,
                        "a permitted self-supporting block spans the gap for one payment");
                    var installed = PortableTank.at(world, x + PAYLOAD, y, z + 1);
                    test.expect(installed != null && packed.equals(installed.packed()) && head(PAYLOAD).input().isEmpty()
                            && head(PAYLOAD).getAmount() == 0 && empty(PAYLOAD + 1),
                        "authorized placement consumes the machine payload exactly once without touching a hotbar");
                    test.expect(head(FIXTURE).getAmount() == 400 && empty(FIXTURE) && !head(FIXTURE).input().isEmpty(),
                        "a chest still needs a floor with Bridge selected");
                    test.expect(!empty(BENCH) && !empty(BENCH - 1) && head(BENCH).getAmount() == 0
                            && head(BENCH).input().isEmpty(), "the approved bench fills both cells with one item");
                    var drops = Containers.stacks(head(BREAK).output());
                    test.expect(empty(BREAK) && head(BREAK).getAmount() == 0 && drops.size() == 1
                            && drops.getFirst().equals(new ItemStack("Rock_Stone_Cobble")),
                        "a permitted offline breaker pays and delivers once");
                    int logs = Containers.stacks(head(SAW).output()).stream().filter(s -> LOG.equals(s.getItemId()))
                        .mapToInt(ItemStack::getQuantity).sum();
                    test.expect(empty(SAW) && logs == 3 && head(SAW).getAmount() == 0,
                        "clearing the leaf veto delivers exactly three logs for 310 E");
                    test.expect(world.getPlayerRefs().size() == 1 && world.getPlayerRefs().contains(visitor.ref()),
                        "no synthetic field operator remains");
                    new BreakerControlTests(test, world, x + BREAK, y, z).run(visitor, owner, next);
                });
            });
        });
    }

    /** The head rejects an obstructed stroke. Once accepted, a native growth attempt uses its
     * supplies even when the full mature tree cannot fit under the higher stone ceiling. */
    void crowdedSapling() {
        int cx = x + DRAIN, cz = z + 13;
        test.place(cx, y, cz - 1, FieldMachines.FERTILIZER, Direction.UP);
        test.place(cx, y - 1, cz, "Soil_Dirt", Direction.UP);
        test.place(cx, y, cz, "Plant_Sapling_Oak", Direction.UP);
        test.place(cx, y + 1, cz, STONE, Direction.UP);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            test.place(cx + dx, y + 3, cz + dz, STONE, Direction.UP);
        }
        var bag = new ItemStack("Tool_Fertilizer").withDurability(3);
        var pulse = FieldMachines.at(world, cx, y, cz - 1);
        pulse.input().setItemStackForSlot((short) 0, bag, false);
        pulse.inlet().insert("Water", FieldMachine.DOSE, false);
        pulse.setEnergy(2640);
        test.later(2 * world.getTps(), () -> {
            test.expect(pulse.getAmount() == 2640 && pulse.inlet().amount() == FieldMachine.DOSE
                    && bag.equals(pulse.input().getItemStack((short) 0)),
                "a sapling obstructed at the head cannot start a paid attempt");
            test.place(cx, y + 1, cz, "air", Direction.UP);
        });
        test.later(8 * world.getTps(), () -> {
            var tree = Blocks.type(world, cx, y, cz);
            test.expect(tree != null && tree.getId().equals("Plant_Sapling_Oak")
                    && STONE.equals(Blocks.type(world, cx, y + 3, cz).getId())
                    && pulse.getAmount() == 0 && pulse.inlet().amount() == 0
                    && bag.withDurability(2).equals(pulse.input().getItemStack((short) 0)),
                "a failed mature oak attempt uses one pulse and preserves both seedling and ceiling");
        });
    }

    /** A partial charge can pay for foliage and one log before the next deposit arrives. */
    private void lowCharge() {
        var cutter = FieldMachines.at(world, x + GRASS, y, z + 6);
        cutter.setEnergy(110);
        test.later(Math.ceilDiv(world.getTps(), 10), () -> test.expect(cutter.getAmount() == 0
                && Blocks.type(world, x + GRASS, y + 2, z + 7) == BlockType.EMPTY
                && LOG.equals(Blocks.type(world, x + GRASS, y + 1, z + 7).getId()),
            "a leaf and one log fit in two cutter steps at " + world.getTps() + " TPS"));
        test.later(3 * world.getTps(), () -> {
            var saved = FieldMachine.CODEC.encode(cutter, new ExtraInfo());
            var copy = FieldMachine.CODEC.decode(saved, new ExtraInfo());
            test.expect(saved.asDocument().isString("Tree") && !saved.asDocument().getString("Tree").getValue().isEmpty()
                    && copy.getAmount() == 0 && Blocks.type(world, x + GRASS, y + 2, z + 7) == BlockType.EMPTY
                    && LOG.equals(Blocks.type(world, x + GRASS, y + 1, z + 7).getId()),
                "110 E cuts a leaf and one log and saves the other two for a later stroke");
            @SuppressWarnings("unchecked")
            var type = (ComponentType<ChunkStore, FieldMachine>) ChunkStore.REGISTRY.getData().getComponentType(FieldMachine.ID);
            var block = BlockModule.getBlockEntity(world, x + GRASS, y, z + 6);
            block.getStore().putComponent(block, type, copy);
            copy.setEnergy(200);
            test.later(Math.ceilDiv(world.getTps(), 10), () -> test.expect(copy.getAmount() == 0
                    && Blocks.type(world, x + GRASS, y, z + 7) == BlockType.EMPTY,
                "the saved two-log remainder takes two steps at " + world.getTps() + " TPS"));
            test.later(3 * world.getTps(), () -> {
                int logs = Containers.stacks(copy.output()).stream().filter(s -> LOG.equals(s.getItemId()))
                    .mapToInt(ItemStack::getQuantity).sum();
                test.expect(FieldMachines.at(world, x + GRASS, y, z + 6) == copy && copy.getAmount() == 0 && logs == 3
                        && Blocks.type(world, x + GRASS, y, z + 7) == BlockType.EMPTY,
                    "the reloaded cutter spends the next 200 E to finish the crownless tree without paying twice");
            });
        });
    }

    /** Veto the empty grass cell, change feed at approval and compare bare-soil watering with growth. */
    private void fertilizers(UUID owner) {
        var bag = new ItemStack("Tool_Fertilizer").withDurability(5);
        for (int dx : List.of(GRASS, DRY, DRAIN)) {
            test.place(x + dx, y - 1, z + 1, dx == DRY ? "Soil_Dirt_Tilled" : "Soil_Grass", Direction.UP);
            var rig = head(dx);
            rig.toggleFaces();
            rig.input().setItemStackForSlot((short) 0, bag, false);
            rig.inlet().insert(dx == DRAIN ? "MineralSlurry" : "Water", FieldMachine.DOSE, false);
            rig.setEnergy(2640);
        }
        CanisterTests.FORBID.set(new Vector3i(x + GRASS, y, z + 1));
        var drained = new AtomicBoolean();
        var feed = head(DRAIN);
        var claim = MachinePermissions.register(contact -> {
            if (contact.world() == world && owner.equals(contact.builder()) && contact.x() == x + DRAIN
                    && contact.z() == z + 1 && contact.y() == y && contact.kind() == MachinePermissions.Kind.USE
                    && feed.progressShare() >= .99 && !drained.get()) {
                drained.set(feed.inlet().extract("MineralSlurry", FieldMachine.DOSE, false) == FieldMachine.DOSE);
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(4 * world.getTps(), () -> {
            claim.close();
            CanisterTests.FORBID.remove();
            test.expect(empty(GRASS) && head(GRASS).getAmount() == 2640 && head(GRASS).inlet().amount() == FieldMachine.DOSE
                    && bag.equals(head(GRASS).input().getItemStack((short) 0)),
                "a native veto on the future grass cell preserves bag, power and water for the offline builder");
            test.expect(drained.get() && empty(DRAIN) && feed.getAmount() == 2640 && feed.inlet().amount() == 0
                    && bag.equals(feed.input().getItemStack((short) 0)),
                "withdrawing slurry inside the contact check cannot yield a free growth pulse");
            test.expect(head(DRY).getAmount() == 0 && head(DRY).inlet().amount() == 0
                    && bag.equals(head(DRY).input().getItemStack((short) 0)),
                "watering dry tilled soil pays for one dose without using fertilizer");
            feed.inlet().insert("MineralSlurry", FieldMachine.DOSE, false);
            test.later(4 * world.getTps(), () -> {
                for (int dx : List.of(GRASS, DRAIN)) {
                    var grown = Blocks.type(world, x + dx, y, z + 1);
                    test.expect(grown != null && grown.getId().equals("Plant_Grass_Lush_Tall") && head(dx).getAmount() == 0
                            && head(dx).inlet().amount() == 0 && bag.withDurability(4).equals(head(dx).input().getItemStack((short) 0)),
                        "authorized growth consumes exactly one dose and one bag use at " + dx);
                }
            });
        });
    }
}
