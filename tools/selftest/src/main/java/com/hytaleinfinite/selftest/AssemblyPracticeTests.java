package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.RootDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.assembly.AssemblyInteraction;
import com.hytaleinfinite.api.assembly.AssemblyPart;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.fluid.FluidStore;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.energy.Batteries;
import com.hytaleinfinite.circuitry.fluid.FluidPump;
import com.hytaleinfinite.circuitry.fluid.FluidTank;
import com.hytaleinfinite.circuitry.fluid.TankItems;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.storage.BulkStore;
import com.hytaleinfinite.circuitry.storage.CarryCase;
import com.hytaleinfinite.circuitry.storage.IndustrialStorage;
import com.hytaleinfinite.circuitry.storage.PortableTank;
import com.hytaleinfinite.signals.SignalPlacement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import javax.annotation.Nonnull;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Actual Use with a held part, including a protection plugin changing the job inside Place. */
record AssemblyPracticeTests(SelfTest test, World world, int x, int y, int z) {
    private static final List<Direction> FACES = List.of(Direction.SOUTH, Direction.EAST, Direction.NORTH, Direction.WEST);
    private static final String TOWER = "Circuitry_Bio_Generator", PRISM = "Circuitry_Core_Prism";
    private static final ScopedValue<Consumer<PlaceBlockEvent>> INSPECT = ScopedValue.newInstance();

    static final class Placement extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Placement() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public Set<Dependency<EntityStore>> getDependencies() { return RootDependency.lastSet(); }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                           @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (INSPECT.isBound()) INSPECT.get().accept(event);
        }
    }

    void visit(Runnable next) {
        var visitor = new PretendPlayer(91);
        visitor.join();
        test.when(visitor::hasJoined, 60 * world.getTps(), () -> {
            if (!test.expect(visitor.hasJoined(), "connect the machine installer")) {
                next.run();
                return;
            }
            visitor.keepUp(true);
            test.later(15, () -> {
                safety(visitor);
                // The room's fixed ceiling runs through the drill top and Archive's crown.
                // Clear that exact shelf after the other layout tests have vacated the bay.
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
                    clear(BlockPos.pack(x + dx, y + 2, z + dz));
                }
                boolean floor = Blocks.type(world, x, y - 2, z) == BlockType.EMPTY;
                if (floor) test.place(x, y - 2, z, "Rock_Stone", Direction.UP);
                grandGuard(visitor);
                grand(visitor, 0, () -> {
                    if (floor) test.place(x, y - 2, z, "air", Direction.UP);
                    obstructed(visitor, () -> manual(visitor, 0, next));
                });
            });
        });
    }

    private InventoryComponent.Hotbar hotbar(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        return ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
    }

    private void use(PretendPlayer visitor, Vector3i at) {
        var ref = visitor.ref().getReference();
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) if (chunk.getReferenceTo(i).equals(ref)) {
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Use, buffer);
                AssemblyInteraction.use(world, buffer, context, context.getHeldItem(), at);
            }
        });
    }

    void safety(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var original = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var bar = hotbar(visitor);
        bar.setActiveSlot((byte) 0, ref, ref.getStore());
        try {
            attempt(visitor, "a native claim veto", event -> event.setCancelled(true));
            attempt(visitor, "a redirected part", event -> event.setTargetBlock(new Vector3i(x + 1, y + 1, z)));
            attempt(visitor, "a removed controller", event -> test.place(x, y, z, "air", Direction.UP));
            attempt(visitor, "a new identical controller", event -> {
                test.place(x, y, z, "air", Direction.UP);
                test.place(x, y, z, TOWER, Direction.UP);
            });
            attempt(visitor, "a player entering the socket", event -> visitor.stand(x + .5, y + 1, z + .5));
            visitor.stand(x + .5, y, z + 2.5);
            payment(visitor, ItemEnergy.with(new ItemStack("Circuitry_Battery"), 713, 50_000), 713,
                () -> Batteries.at(world, x, y, z).getAmount());
            var water = new FluidStore(FluidTank.CAPACITY);
            water.set("Water", 724);
            payment(visitor, TankItems.packed(new ItemStack(FluidTank.BLOCK), water), 724,
                () -> FluidTank.at(world, x, y, z).fluidPort(null).amount());
            var tank = new PortableTank();
            tank.insert("Water", 724, false);
            payment(visitor, tank.packed(), 724, () -> PortableTank.at(world, x, y, z).amount());
            var tray = new CarryCase();
            tray.insert(new ItemStack("Ingredient_Stick", 3), false);
            payment(visitor, tray.packed(), 1, () -> CarryCase.at(world, x, y, z).used());
            var store = new BulkStore();
            store.insert(new ItemStack("Ingredient_Stick", 11), false);
            payment(visitor, store.packed(), 11, () -> BulkStore.at(world, x, y, z).count());
            payment(visitor, ItemEnergy.with(new ItemStack("Circuitry_Fluid_Pump"), 717, 50_000), 718, () -> {
                var pump = FluidPump.at(world, x, y, z);
                var data = FluidPump.CODEC.encode(pump).asDocument();
                return pump.getAmount() + (data.isString("Builder") ? 1 : 0);
            });
            test.place(x, y, z - 1, Batteries.HIGH_CAPACITY, Direction.UP);
            String parts = "Circuitry_Bank_Module,Circuitry_Bank_Module";
            var heart = new ItemStack("Circuitry_Heart_Module").withMetadata("CircuitryFittings", Codec.STRING, parts);
            payment(visitor, heart, 2, () -> {
                var data = MachineModule.CODEC.encode(MachineModule.at(world, x, y, z)).asDocument();
                var fittings = data.getString("Fittings").getValue();
                return (parts.equals(fittings) ? 1 : fittings.isEmpty() ? 0 : -3) + (data.isString("Builder") ? 1 : 0);
            });
            clear(BlockPos.pack(x, y, z - 1));
        } finally {
            visitor.stand(original.x, original.y, original.z);
            bar.getInventory().clear();
        }
    }

    private void attempt(PretendPlayer visitor, String reason, Consumer<PlaceBlockEvent> interruption) {
        var spot = new Vector3i(x, y + 1, z);
        visitor.stand(x + .5, y, z + 2.5);
        test.place(x, y, z, TOWER, Direction.UP);
        var hand = hotbar(visitor).getInventory();
        var paid = new ItemStack(PRISM, 2);
        hand.setItemStackForSlot((short) 0, paid, false);
        var seen = new AtomicBoolean();
        ScopedValue.where(INSPECT, event -> {
            if (spot.equals(event.getTargetBlock())) {
                seen.set(true);
                interruption.accept(event);
            }
        }).run(() -> use(visitor, new Vector3i(x, y, z)));
        test.expect(seen.get() && paid.equals(hand.getItemStack((short) 0))
                && Blocks.type(world, x, y + 1, z) == BlockType.EMPTY,
            "manual fitting preserves both cores and open socket after " + reason);
        for (int dy = 1; dy >= 0; dy--) if (Blocks.type(world, x, y + dy, z) != BlockType.EMPTY)
            test.place(x, y + dy, z, "air", Direction.UP);
    }

    /** A listener can move the held item after Place but before native payment. */
    private void payment(PretendPlayer visitor, ItemStack stock, long stored, LongSupplier balance) {
        var target = new Vector3i(x, y, z);
        var hand = hotbar(visitor).getInventory();
        var id = stock.getItemId();
        test.expect(install(visitor, stock, target, RotationTuple.NONE) && balance.getAsLong() == stored,
            "native payment restores the exact balance before the first update for " + id);
        collectPayment(stock, true);

        var seen = new AtomicBoolean();
        boolean placed = ScopedValue.where(INSPECT, event -> {
            if (!target.equals(event.getTargetBlock())) return;
            seen.set(true);
            hand.setItemStackForSlot((short) 0, new ItemStack("Ingredient_Stick"), false);
            hand.setItemStackForSlot((short) 1, stock, false);
        }).call(() -> install(visitor, stock, target, RotationTuple.NONE));
        if (test.expect(seen.get() && !placed && stock.equals(hand.getItemStack((short) 1))
                && Blocks.type(world, x, y, z) == BlockType.EMPTY,
                "changing hands before payment keeps the paid item and target intact for " + id)) {
            test.place(x, y, z, id, Direction.UP);
            test.expect(balance.getAsLong() == 0 && stock.equals(hand.getItemStack((short) 1)),
                "failed payment cannot copy the balance to another block for " + id);
        }
        collectPayment(stock, false);
        hand.clear();
    }

    // The next workshop test installs a depot directly below this position. Capture and
    // verify the contents of each removal before a loose item can fall onto its tray.
    private void collectPayment(ItemStack stock, boolean paid) {
        var drops = new ArrayList<ItemStack>();
        var id = stock.getItemId();
        List<ItemStack> expected = List.of();
        if (IndustrialStorage.isStorage(id)) {
            expected = List.of(paid ? stock : new ItemStack(id));
        } else if ("Circuitry_Heart_Module".equals(id)) {
            expected = paid ? List.of(new ItemStack(id), new ItemStack("Circuitry_Bank_Module"),
                new ItemStack("Circuitry_Bank_Module")) : List.of(new ItemStack(id));
        }
        boolean removed = ScatterOnBreak.collect(world, BlockPos.pack(x, y, z),
            () -> Blocks.place(world, x, y, z, "air", Direction.UP), drops::add);
        test.expect(removed && drops.equals(expected) && Blocks.type(world, x, y, z) == BlockType.EMPTY,
            "only the expected contents leave the " + (paid ? "paid " : "blank ") + id + " · " + drops);
    }

    private boolean install(PretendPlayer visitor, String id, Vector3i at, RotationTuple turn) {
        return install(visitor, new ItemStack(id), at, turn);
    }

    private boolean install(PretendPlayer visitor, ItemStack stock, Vector3i at, RotationTuple turn) {
        var actor = visitor.ref().getReference();
        var hand = hotbar(visitor).getInventory();
        hand.setItemStackForSlot((short) 0, stock, false);
        var rotation = new BlockRotation(turn.yaw().toPacket(), turn.pitch().toPacket(), turn.roll().toPacket());
        boolean placed = BlockPlaceUtils.placeBlock(actor, stock, stock.getBlockKey(), hand,
            new Vector3i(0, 1, 0), new Vector3i(at), rotation, (byte) 0, true,
            Blocks.sectionRef(world, at.x, at.y, at.z), world.getChunkStore().getStore(), actor.getStore(),
            false, false, false);
        return placed && ItemStack.isEmpty(hand.getItemStack((short) 0));
    }

    private boolean at(long pos, String id) {
        var block = Blocks.withoutState(Blocks.type(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos)));
        return block != null && id.equals(block.getId());
    }

    private void clear(long pos) {
        int px = BlockPos.x(pos), py = BlockPos.y(pos), pz = BlockPos.z(pos);
        if (Blocks.type(world, px, py, pz) != BlockType.EMPTY) test.place(px, py, pz, "air", Direction.UP);
    }

    private boolean sees(PretendPlayer visitor, String effect, long pos) {
        return visitor.particlesLeft().contains(effect + " " + (BlockPos.x(pos) + .5)
            + " " + (BlockPos.y(pos) + .5) + " " + (BlockPos.z(pos) + .5));
    }

    private void obstructed(PretendPlayer visitor, Runnable next) {
        visitor.stand(x + .5, y, z + 2.5);
        visitor.forgetParticles();
        var hand = hotbar(visitor).getInventory();
        hand.clear();
        var tower = new Vector3i(x, y, z);
        long upper = BlockPos.pack(x, y + 1, z);
        var core = new ItemStack(PRISM);
        test.place(x, y, z, TOWER, Direction.UP);
        test.place(x, y + 1, z, "Rock_Stone", Direction.UP);
        hand.setItemStackForSlot((short) 0, core, false);
        use(visitor, tower);
        test.later(4, () -> {
            test.expect(sees(visitor, "Infinite_Outline_In_The_Way", upper)
                    && core.equals(hand.getItemStack((short) 0)) && at(upper, "Rock_Stone"),
                "an occupied socket turns red and keeps a graded part in hand");
            clear(upper);
            test.later(4, () -> {
                var expected = AssemblyPart.of(BlockType.getAssetMap().getAsset("Circuitry_Machine_Frame"));
                test.expect(sees(visitor, expected.outline(), upper)
                        && !sees(visitor, "Infinite_Outline_In_The_Way", upper),
                    "the frame outline replaces the obstruction as soon as the socket clears");
                use(visitor, tower);
                test.expect(at(upper, PRISM) && hand.isEmpty(), "a single Use fits and debits the selected Prism core");
                clear(BlockPos.pack(x, y, z));
                clear(upper);
                test.later(3, next);
            });
        });
    }

    private void manual(PretendPlayer visitor, int index, Runnable next) {
        var names = MachineShapeTests.names();
        if (index == names.size()) {
            next.run();
            return;
        }
        String name = names.get(index);
        String id = "Circuitry_" + name;
        var face = FACES.get(index % 4);
        var turn = SignalPlacement.along(face.dx, face.dz);
        var pos = new Vector3i(x, y, z);
        long owner = BlockPos.pack(x, y, z);
        var bill = AssemblyCard.parts(name, pos, face);
        visitor.stand(x + .5, y, z + 3.5);
        visitor.forgetParticles();
        var hand = hotbar(visitor).getInventory();
        hand.clear();
        boolean placed = install(visitor, id, pos, turn);
        test.expect(placed && at(owner, id) && turn.equals(Blocks.rotation(world, x, y, z)),
            "one paid manual controller " + id + " faces " + face + " at " + Blocks.type(world, x, y, z).getId());
        use(visitor, pos);
        test.later(4, () -> {
            var sites = Assemblies.of(world).missing(x, y, z);
            boolean shown = AssemblyCard.matches(bill, sites);
            for (var entry : bill.entrySet()) {
                var part = AssemblyPart.of(BlockType.getAssetMap().getAsset(entry.getValue()));
                shown &= part != null && sees(visitor, part.outline(), entry.getKey());
            }
            test.expect(shown, name + " previews every missing part in place · " + bill.size());
            boolean paid = true;
            var totals = new java.util.LinkedHashMap<String, Integer>();
            for (var part : bill.values()) totals.merge(part, 1, Integer::sum);
            for (var row : totals.entrySet()) {
                int count = row.getValue();
                hand.setItemStackForSlot((short) 0, new ItemStack(row.getKey(), count), false);
                while (count-- > 0) {
                    use(visitor, pos);
                    var left = hand.getItemStack((short) 0);
                    paid &= count == 0 ? ItemStack.isEmpty(left) : new ItemStack(row.getKey(), count).equals(left);
                }
            }
            test.expect(paid && Assemblies.of(world).missing(x, y, z).isEmpty()
                    && bill.entrySet().stream().allMatch(entry -> at(entry.getKey(), entry.getValue())),
                name + " installs and pays exactly " + totals);
            hand.clear();
            test.later(4, () -> {
                boolean hidden = bill.keySet().stream().noneMatch(cell -> visitor.particlesLeft().stream()
                    .anyMatch(effect -> effect.contains("_Outline_") && effect.endsWith(" " + (BlockPos.x(cell) + .5)
                        + " " + (BlockPos.y(cell) + .5) + " " + (BlockPos.z(cell) + .5))));
                test.expect(hidden, name + " retracts its preview as each socket fills");
                clear(owner);
                bill.keySet().forEach(this::clear);
                test.later(3, () -> manual(visitor, index + 1, next));
            });
        });
    }

    private void grand(PretendPlayer visitor, int index, Runnable next) {
        if (index == FACES.size()) {
            next.run();
            return;
        }
        var face = FACES.get(index);
        var turn = SignalPlacement.along(face.dx, face.dz);
        visitor.stand(x + .5, y, z + 3.5);
        var centre = new Vector3i(x, y + 1, z);
        long root = BlockPos.pack(x, y + 1, z);
        var crown = AssemblyCard.parts("Grand_Archive", centre, face);
        var cells = new java.util.HashSet<>(crown.keySet());
        for (int dx = -1; dx <= 1; dx++) for (int dy = -2; dy <= 0; dy++) for (int dz = -1; dz <= 1; dz++) {
            cells.add(BlockPos.offset(root, dx, dy, dz));
        }
        var covered = new java.util.HashSet<Long>();
        var paid = new AtomicBoolean();
        ScopedValue.where(INSPECT, event -> {
            var p = event.getTargetBlock();
            if (p != null) covered.add(BlockPos.pack(p.x, p.y, p.z));
        }).run(() -> paid.set(install(visitor, ArcaneMachines.GRAND, new Vector3i(x, y - 1, z), turn)));
        test.expect(paid.get() && covered.containsAll(cells) && at(root, ArcaneMachines.GRAND)
                && turn.equals(Blocks.rotation(world, x, y + 1, z)),
            "one floor click pays for a whole Grand Archive facing " + face + " · " + covered.size() + " contacts");
        test.later(8, () -> {
            boolean full = Assemblies.isReady(world, x, y + 1, z) && Assemblies.parts(world, root).length == 5
                && cells.size() == 32;
            for (long pos : cells) {
                int px = BlockPos.x(pos), py = BlockPos.y(pos), pz = BlockPos.z(pos);
                full &= Blocks.base(world, px, py, pz) == root
                    && at(pos, crown.getOrDefault(pos, ArcaneMachines.GRAND))
                    && Blocks.origin(world, px, py, pz) == (crown.containsKey(pos) ? pos : root);
            }
            test.expect(full, "the Grand Archive owns exactly 27 body and five crown cells facing " + face);
            var ports = AssemblyCard.ports(world, root);
            test.expect(ports.equals(AssemblyCard.expectedPorts("Grand_Archive")), "Grand Archive ports " + face + " " + ports);
            test.place(x + 1, y + 2, z, "Rock_Stone", Direction.UP);
            test.later(5, () -> {
                test.expect(!Assemblies.isReady(world, x, y + 1, z) && at(BlockPos.pack(x + 1, y + 2, z), "Rock_Stone"),
                    "a blocked crown suspends the Archive without overwriting the obstruction facing " + face);
                test.place(x + 1, y + 2, z, "air", Direction.UP);
                // Clearing a plain obstruction has no part event. Allow one 30-tick survey.
                test.later(35, () -> {
                    test.expect(Assemblies.isReady(world, x, y + 1, z) && Assemblies.parts(world, root).length == 5,
                        "clearing the obstruction repairs all five integral parts facing " + face);
                    clear(root);
                    test.later(6, () -> {
                        test.expect(cells.stream().allMatch(cell -> at(cell, BlockType.EMPTY.getId())),
                            "dismantling one controller frees all 32 cells facing " + face);
                        cells.forEach(this::clear);
                        test.later(3, () -> grand(visitor, index + 1, next));
                    });
                });
            });
        });
    }

    private void grandGuard(PretendPlayer visitor) {
        visitor.stand(x + .5, y, z + 3.5);
        var actor = visitor.ref().getReference();
        var at = new Vector3i(x, y + 1, z);
        for (var denied : java.util.List.of(new Vector3i(x + 1, y + 2, z), new Vector3i(x - 1, y - 1, z + 1))) {
            var event = new PlaceBlockEvent(world.getChunkStore(), new ItemStack(ArcaneMachines.GRAND), new Vector3i(at), RotationTuple.NONE);
            var seen = new AtomicBoolean();
            ScopedValue.where(INSPECT, candidate -> {
                if (denied.equals(candidate.getTargetBlock())) {
                    seen.set(true);
                    candidate.setCancelled(true);
                }
            }).run(() -> actor.getStore().invoke(actor, event));
            test.expect(seen.get() && event.isCancelled() && Blocks.type(world, x, y + 1, z) == BlockType.EMPTY,
                "a native veto on one Grand Archive body or crown cell stops direct placement at " + denied);
        }
    }
}
