package com.hytaleinfinite.circuitry.machine;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.asset.type.item.config.container.ItemDropContainer;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.StockFitting;
import com.hytaleinfinite.api.world.StorageTransfer;
import com.hytaleinfinite.api.world.TreePlants;
import com.hytaleinfinite.circuitry.machine.FieldMachine.Kind;
import com.hytaleinfinite.circuitry.machine.FieldWork.Cell;
import com.hytaleinfinite.circuitry.machine.FieldWork.Job;
import com.hytaleinfinite.circuitry.storage.IndustrialStorage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.bson.BsonDocument;

/** Keep the server's actual harvest and break rules. Only the spawns inside this operation are ours. */
final class FieldDrops extends RefSystem<EntityStore> {
    private static final ScopedValue<List<Ref<EntityStore>>> SPAWNS = ScopedValue.newInstance();

    /** Reserve the maximum yield on a separate inventory, including rare seeds. Never reroll a full bin. */
    static boolean room(FieldMachine m, Job job) {
        if (FieldPower.carrying(job)) return FieldPower.fits(m, job);
        if (MachineModule.lifting(job)) {
            return MachineModule.room(m, job);
        }
        if (job.drops().isEmpty()) {
            return true;
        }
        return fit(m, job.drops()) == job.drops().size();
    }

    /** A large tree can be unloaded between strokes. Reserve each stroke before breaking its first block. */
    static int fit(FieldMachine m, List<Cell> drops) {
        int count = 0;
        var copy = new SimpleItemContainer((short) m.outputSlots());
        Containers.copy(m.output(), copy);
        var bin = ContainerPort.of(copy);
        for (Cell cell : drops) {
            var loot = loot(m, cell);
            if (loot == null) return count;
            if (!loot.reserve(bin, id -> false) && !(m.kind() == Kind.BREAKER && m.digDepth() > 0
                    && drops.size() == 1 && fitsChoices(m, loot))) return count;
            count++;
        }
        return count;
    }

    /** The union of a table's alternatives can exceed four slots even when one roll always fits. */
    private static boolean fitsChoices(FieldMachine m, HarvestLoot loot) {
        if (loot.table() == null) return false;
        int free = 0;
        for (short i = 0; i < m.output().getCapacity(); i++) if (ItemStack.isEmpty(m.output().getItemStack(i))) free++;
        if (loot.jungle()) free--; // One independent mango, in addition to the ordinary table.
        if (free <= 0) return false;
        int per = 1;
        for (var stack : loot.maximum()) {
            var goods = loot.reward(stack);
            per = Math.max(per, Math.ceilDiv(goods.getQuantity(), Math.max(1, goods.getItem().getMaxStack())));
        }
        var table = ItemDropList.getAssetMap().getAsset(loot.table());
        if (table == null || table.getContainer() == null || per > free) return false;
        var plan = ItemDropContainer.CODEC.encode(table.getContainer(), new ExtraInfo());
        return plan.isDocument() && simultaneous(plan.asDocument(), free / per) <= free / per;
    }

    /** Read the authored branching rules without sampling, rerolling or modifying the native loot. */
    private static int simultaneous(BsonDocument table, int limit) {
        if (limit < 0 || !table.isString("Type")) return limit + 1;
        String kind = table.getString("Type").getValue();
        if (kind.equals("Single")) return 1;
        if (kind.equals("Empty")) return 0;
        boolean choice = kind.equals("Choice");
        if (!choice && !kind.equals("Multiple") || !table.isArray("Containers")) return limit + 1;
        int count = 0;
        for (var option : table.getArray("Containers")) {
            if (!option.isDocument()) return limit + 1;
            int amount = simultaneous(option.asDocument(), limit);
            count = choice ? Math.max(count, amount) : count + amount;
            if (count > limit) return limit + 1;
        }
        String max = choice ? "RollsMax" : "MaxCount";
        int rolls = table.isNumber(max) ? table.getNumber(max).intValue() : 1;
        if (rolls < 0 || rolls > limit) return limit + 1;
        return count * rolls;
    }

    private static HarvestLoot loot(FieldMachine m, Cell cell) {
        if (m.kind() == Kind.BREAKER && m.crops()) return HarvestLoot.crop(cell.block(), m.uproot(), m.yieldLevel());
        var block = m.kind() == Kind.BREAKER && m.digDepth() > 0 ? Blocks.withoutState(cell.block()) : cell.block();
        String id = block.getId();
        // These items are supplied by the component removal observer, with an empty native drop table.
        var fitting = StockFitting.of(id);
        if (m.kind() == Kind.BREAKER && m.digDepth() > 0
                && (BlockMotion.stockStorage(block) != null || SignalStock.of(id) == SignalStock.SURFACE
                    || fitting != null && fitting.suppliesDrop()))
            return HarvestLoot.single(id, 0);
        if (IndustrialStorage.isStorage(id) || Splicing.HEART.equals(id)) return HarvestLoot.single(id, 0);
        if (m.kind() == Kind.BREAKER && m.digDepth() > 0) return HarvestLoot.digging(block, m.yieldLevel());
        return HarvestLoot.inspect(block, false, m.yieldLevel());
    }

    /** Finish the approved edit and its payment before any tray listener can change the
     * world, take the stock, replace the head or provide energy for a new stroke. */
    record Tray(World world, Cell head, FieldMachine machine, @Nullable UUID owner,
                SimpleItemContainer output, List<Runnable> settled) {
        Tray(World world, long pos, FieldMachine machine, List<Runnable> settled) {
            this(world, Cell.read(world, pos, FieldWork.block(world, pos)), machine,
                machine.builder, machine.output(), settled);
        }

        boolean live() {
            return head.unchanged(world) && FieldMachines.at(world, head.x(), head.y(), head.z()) == machine
                && Objects.equals(owner, machine.builder) && machine.output() == output;
        }

        void give(Cell cell, ItemStack stack) {
            settled.add(() -> deliver(world, cell.pos(), live() ? output : null, stack));
        }
    }

    static void deliver(World world, long pos, @Nullable SimpleItemContainer output, ItemStack stack) {
        int stored = output == null ? 0 : ContainerPort.of(output).insert(stack, false);
        if (stored < stack.getQuantity()) DroppedItems.drop(world,
            BlockPos.x(pos) + .5, BlockPos.y(pos) + .5, BlockPos.z(pos) + .5, stack.withQuantity(stack.getQuantity() - stored));
    }

    /** The approved tray replaces the native payment, including any delayed box refund. */
    static int recover(World world, FieldMachine machine, Job job, ItemStack result, Tray tray) {
        var at = job.at();
        var output = ContainerPort.of(machine.output());
        if (output.insert(result, true) != 1 || !at.unchanged(world) || StorageTransfer.moving(world, at.pos())) return 0;
        boolean removed = StorageTransfer.during(world, pos -> pos == at.pos(),
            () -> Blocks.place(world, at.x(), at.y(), at.z(), "air", Direction.UP));
        if (!removed) return 0;
        tray.give(at, result);
        return job.cost();
    }

    static int harvest(World world, FieldMachine m, Job job, Tray tray) {
        if (MachineModule.lifting(job)) return MachineModule.lift(world, m, job, tray);
        if (FieldPower.carrying(job)) return FieldPower.collect(world, m, job, tray);
        if (m.kind() == Kind.BREAKER && m.digDepth() > 0 && BlockMotion.stockStorage(job.at().block()) != null) {
            return recover(world, m, job, new ItemStack(job.at().block().getId()), tray);
        }
        if (m.kind() == Kind.BREAKER && m.crops()) {
            var crop = CropHarvest.inspect(world, job.at().pos(), m);
            return crop != null && crop.type() == job.at().block() && crop.fits(m.output())
                && crop.collect(world, m.output(), item -> tray.give(job.at(), item)) ? job.cost() : 0;
        }
        var store = world.getEntityStore().getStore();
        boolean hold = m.kind() == Kind.CUTTER && FieldTree.holdLimbs(world, job);
        int spent = 0;
        for (Cell cell : job.drops()) {
            if (!tray.live() || m.job != job) break;
            if (!cell.unchanged(world)) {
                if (TreePlants.winterBush(cell.block())) break;
                continue;
            }
            if (m.kind() == Kind.CUTTER) {
                if (!FieldTree.leaves(cell) && !FieldTree.safeWood(world, cell)) break;
                // A callback can change a later berry or install a new one after the survey.
                // Refuse its support until the authorized plant has actually been removed.
                if (TreePlants.winterBush(cell.block()) && !TreePlants.fruit(world, cell.pos(), cell.block())
                        || TreePlants.crystal(cell.block()) && TreePlants.winterBush(
                            Blocks.type(world, cell.x(), cell.y() + 1, cell.z()))) break;
            }
            var loot = loot(m, cell);
            if (loot == null) break;
            if (loot.recoverIntact() && m.kind() == Kind.BREAKER) return MachineModule.lift(world, m, job, tray);
            var spawned = new ArrayList<Ref<EntityStore>>();
            boolean picked = ScopedValue.where(SPAWNS, spawned).call(() -> {
                if (hold) return FieldTree.cutOne(world, cell);
                return ScatterOnBreak.collect(world, cell.pos(), () -> {
                    BlockBreaking.shatter(world, cell.x(), cell.y(), cell.z());
                    return FieldWork.block(world, cell.pos()) != cell.block();
                }, stack -> tray.give(cell, stack));
            });
            if (!picked) {
                break;
            }
            spent += m.kind() == Kind.CUTTER ? FieldTree.leaves(cell) ? 10 : 100 : job.cost();
            if (loot.jungle() && JungleFruit.yields(loot.bonus())) {
                tray.give(cell, new ItemStack(JungleFruit.MANGO));
            }
            for (Ref<EntityStore> ref : spawned) {
                if (!ref.isValid() || ref.getStore() != store) {
                    continue;
                }
                var item = store.getComponent(ref, ItemComponent.getComponentType());
                var stack = item == null ? null : item.getItemStack();
                if (ItemStack.isEmpty(stack)) {
                    continue;
                }
                // A listener must never see both a loose item and the same item in the tray.
                store.removeEntity(ref, RemoveReason.REMOVE);
                tray.give(cell, loot.reward(stack));
            }
        }
        if (m.kind() == Kind.CUTTER) {
            m.tree = spent == job.cost() ? job.change() : "";
        }
        return spent;
    }

    @Override
    public Query<EntityStore> getQuery() {
        return ItemComponent.getComponentType();
    }

    @Override
    public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
                              @Nonnull CommandBuffer<EntityStore> buffer) {
        if (reason == AddReason.SPAWN && SPAWNS.isBound()) {
            SPAWNS.get().add(ref);
        }
    }

    @Override
    public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
                               @Nonnull CommandBuffer<EntityStore> buffer) {}
}
