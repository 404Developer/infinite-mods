package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.mining.MiningMachine;
import com.hytaleinfinite.circuitry.mining.MiningMachines;
import com.hytaleinfinite.circuitry.mining.QuarryWork;
import com.hytaleinfinite.circuitry.ui.MiningPage;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.joml.Vector3i;

/** One paid cut and one drilled product. No sample items are injected into either tray. */
record MiningOutputTests(SelfTest test, World world, int x, int y, int z) {
    private static final int DRILL = 0, LASER = 8;
    private static final String NODE = "Circuitry_Resource_Node_BlueCrystal";
    private static final String STONE = "Rock_Stone";

    private MiningMachine machine(int dx) { return MiningMachines.at(world, x + dx, y, z); }
    private boolean ready(int dx) { return Assemblies.isReady(world, x + dx, y, z); }
    private void stand(int dx, PretendPlayer viewer) { viewer.stand(x + dx + 2.5, y + .5, z + 1.5); }
    private ItemPort tray(int dx, Direction side) { return ItemLookup.find(world, x + dx, y, z, side); }

    private void fit(int dx) {
        for (var part : Assemblies.of(world).missing(x + dx, y, z)) {
            test.place(BlockPos.x(part.pos()), BlockPos.y(part.pos()), BlockPos.z(part.pos()), part.part(), Direction.UP);
        }
    }

    void run(PretendPlayer owner, PretendPlayer guest, Runnable next) {
        for (int dx : List.of(DRILL, LASER)) {
            stand(dx, owner);
            var id = dx == DRILL ? MiningMachines.DRILL : MiningMachines.LASER;
            if (!test.expect(owner.place(new ItemStack(id), new Vector3i(x + dx, y, z), RotationTuple.NONE),
                    "install the owner's " + id + " for item routing")) {
                next.run();
                return;
            }
        }
        test.place(x, y - 1, z - 1, NODE, Direction.UP);
        test.place(x + LASER, y, z + 5, STONE, Direction.UP);
        test.later(6, () -> { fit(DRILL); fit(LASER); });
        test.later(15, () -> test.when(() -> ready(DRILL) && ready(LASER), 600, () -> {
            var drill = machine(DRILL);
            var laser = machine(LASER);
            test.expect(QuarryWork.configure(world, x + LASER, y, z, owner.ref(), QuarryWork.Action.START),
                "authorize one output-routing laser cut");
            laser.setEnergy(MiningMachine.laserCost(STONE));
            drill.setEnergy(19 * 1024);
            test.when(() -> drill.progressShare() == .95f, 120, () -> {
                drill.setEnergy(1024);
                test.when(() -> !laser.output().isEmpty() && !drill.output().isEmpty(), 240, () -> {
                    test.expect(laser.getAmount() == 0 && drill.getAmount() == 0 && NODE.equals(Blocks.type(world, x, y - 1, z - 1).getId()),
                        "each output comes from a paid cycle and the crystal node remains");
                    if (laser.running()) QuarryWork.configure(world, x + LASER, y, z, owner.ref(), QuarryWork.Action.STOP);
                    ports(DRILL, owner, guest, () -> ports(LASER, owner, guest, next));
                });
            });
        }));
    }

    private boolean open(int dx, PretendPlayer viewer) {
        stand(dx, viewer);
        var at = new Vector3i(x + dx, y, z + (dx == LASER ? 1 : -1));
        var page = dx == DRILL ? MiningPage.drill(viewer.ref(), world, at) : MiningPage.laser(viewer.ref(), world, at);
        if (page != null) viewer.open(page);
        return page != null;
    }

    private boolean below(int dx) {
        for (var side : Direction.ALL) if ((tray(dx, side) != null) != (side == Direction.DOWN)) return false;
        return tray(dx, null) != null;
    }

    private void ports(int dx, PretendPlayer owner, PretendPlayer guest, Runnable next) {
        var item = new ItemStack(dx == DRILL ? "Ingredient_Crystal_Blue" : "Rock_Stone_Cobble");
        String host = machine(dx).kind().name();
        if (!test.expect(below(dx) && Containers.stacks(machine(dx).output()).equals(List.of(item))
                && open(dx, guest) && open(dx, owner), host + " starts with a single paid product and bottom output")) {
            next.run();
            return;
        }
        test.later(5, () -> {
            test.expect("Output below".equals(owner.text("Ports #ProgramText")), host + " shows its default output below");
            guest.click("Ports");
        });
        test.later(10, () -> {
            guest.dismiss();
            test.expect(below(dx), host + " keeps the owner's routing when a visitor clicks the button");
            var veto = new AtomicBoolean();
            var guard = MachinePermissions.register(c -> {
                if (world == c.world() && c.x() == x + dx && c.y() == y && c.z() == z && "Output".equals(c.product())) {
                    veto.set(true);
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            owner.click("Ports");
            test.later(5, () -> {
                guard.close();
                test.expect(veto.get() && below(dx), host + " rechecks access to the physical output control");
                owner.click("Ports");
                test.later(5, () -> enabled(dx, owner, item, next));
            });
        });
    }

    private void enabled(int dx, PretendPlayer owner, ItemStack item, Runnable next) {
        var m = machine(dx);
        String host = m.kind().name();
        test.expect("All faces".equals(owner.text("Ports #ProgramText"))
                && Inspector.inspect(world, x + dx, y, z).contains("Item output · All faces"),
            host + " shows its selected output on screen and on the Probe");
        for (var side : Direction.ALL) {
            var at = tray(dx, side);
            var part = ItemLookup.find(world, x + dx, y, z + (dx == DRILL ? -1 : 1), side);
            test.expect(at != null && part != null && !at.canInsert() && at.insert(item, false) == 0
                    && !part.canInsert() && part.insert(item, true) == 0 && at.canExtract() && part.canExtract()
                    && item.equals(at.extract(1, item::equals, true)) && item.equals(part.outputsOnly().extract(1, item::equals, true))
                    && at.extract(1, ignored -> false, false) == null && Containers.stacks(m.output()).equals(List.of(item)),
                host + " previews the paid output from both base and fitted part through " + side);
        }
        var saved = MiningMachine.CODEC.encode(m.cloneSerializable(), new ExtraInfo()).asDocument();
        var restored = MiningMachine.CODEC.decode(saved, new ExtraInfo());
        saved.remove("AllFaces");
        test.expect(restored.port(Direction.NORTH) != null && MiningMachine.CODEC.decode(saved, new ExtraInfo()).port(Direction.NORTH) == null,
            host + " persists All faces and defaults older saves to bottom");
        var held = tray(dx, Direction.EAST);
        if (held != null) {
            var revoked = new AtomicBoolean();
            try (var guard = MachinePermissions.register(c -> {
                if (world == c.world() && c.x() == x + dx && c.y() == y && c.z() == z
                        && owner.ref().getUuid().equals(c.builder()) && c.direction() == Direction.EAST && revoked.get()) {
                    return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            })) {
                var result = held.extract(1, stack -> {
                    revoked.set(true);
                    return true;
                }, false);
                test.expect(revoked.get() && result == null && expired(held) && Containers.stacks(m.output()).equals(List.of(item)),
                    host + " rechecks the owner's claim after the item filter");
            }
            var closed = new AtomicBoolean();
            long revision = m.outputRevision();
            long pos = BlockPos.pack(x + dx, y, z);
            var result = held.extract(1, stack -> {
                closed.set(m.toggleOutput(world, pos, owner.ref(), revision));
                return true;
            }, false);
            test.expect(closed.get() && result == null && !m.toggleOutput(world, pos, owner.ref(), revision)
                    && Containers.stacks(m.output()).equals(List.of(item)),
                host + " cannot export across a closed side or replay a stale routing change");
        } else owner.click("Ports");
        test.later(5, () -> {
            test.expect(below(dx) && expired(held), host + " closes a previously acquired side view");
            owner.click("Ports");
            test.later(5, () -> {
                owner.dismiss();
                var reopened = tray(dx, Direction.UP);
                if (!test.expect(reopened != null && expired(held), host + " requires a new view even after reopening")) {
                    next.run();
                    return;
                }
                remount(dx, reopened, item, next);
            });
        });
    }

    private boolean expired(ItemPort port) {
        return port != null && !port.canExtract() && port.extract(1, i -> true, false) == null;
    }

    private void remount(int dx, ItemPort held, ItemStack item, Runnable next) {
        var at = new Vector3i(x + dx, y, z + (dx == DRILL ? -1 : 1));
        var type = Blocks.type(world, at.x, at.y, at.z);
        var drop = type.getGathering().getBreaking();
        var section = Blocks.section(world, at.x, at.y, at.z);
        BlockHarvestUtils.naturallyRemoveBlock(at, type, section.getFiller(at.x, at.y, at.z),
            drop.getQuantity(), drop.getItemId(), drop.getDropListId(), 0,
            Blocks.sectionRef(world, at.x, at.y, at.z), world.getEntityStore().getStore(), world.getChunkStore().getStore());
        test.later(6, () -> {
            test.expect(!ready(dx) && expired(held), "folding closes the " + dx + " output");
            fit(dx);
            test.later(6, () -> test.when(() -> ready(dx), 480, () -> {
                var m = machine(dx);
                var live = tray(dx, Direction.WEST);
                test.expect(expired(held) && live != null && Containers.stacks(m.output()).equals(List.of(item)),
                    m.kind() + " retains the item and routing without reviving old ports");
                var inner = new AtomicReference<ItemStack>();
                var taken = live == null ? null : live.extract(1, stack -> {
                    inner.set(tray(dx, Direction.UP).extract(1, item::equals, false));
                    return true;
                }, false);
                test.expect(item.equals(inner.get()) && taken == null && m.output().isEmpty(),
                    m.kind() + " releases only one product if the filter collects from another face");
                next.run();
            }));
        });
    }
}
