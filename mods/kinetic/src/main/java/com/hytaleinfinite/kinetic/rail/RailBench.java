package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.builtin.crafting.component.BenchBlock;
import com.hypixel.hytale.builtin.crafting.component.ProcessingBenchBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.mobile.TravellingBench;
import java.util.List;
import javax.annotation.Nullable;
import org.bson.BsonDocument;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A closed workbench travels with its paid upgrades and the native processor save. */
final class RailBench implements BlockMotion.Settings {
    static final BuilderCodec<RailBench> CODEC = BuilderCodec.builder(RailBench.class, RailBench::new)
        .append(new KeyedCodec<>("Table", Codec.BSON_DOCUMENT), (b, v) -> b.table = v, b -> b.table)
        .documentation("Bench tier and paid upgrades.").add()
        .append(new KeyedCodec<>("Processor", Codec.BSON_DOCUMENT), (b, v) -> b.processor = v, b -> b.processor)
        .documentation("Native cooking or processing inventory, fuel and progress.").add()
        .append(new KeyedCodec<>("State", Codec.STRING), (b, v) -> b.state = v, b -> b.state)
        .documentation("Appearance of the mounted bench.").add()
        .build();

    private BsonDocument table;
    private BsonDocument processor;
    private String state = "";
    private float elapsed;
    private boolean waiting;

    private RailBench() {}

    static boolean processing(String id) {
        if (id.contains("Bench_") && WagonFurniture.tier(BlockType.getAssetMap().getAsset(id)))
            id = Blocks.withoutState(BlockType.getAssetMap().getAsset(id)).getId();
        return switch (id) {
            case "Bench_Furnace", "Bench_Campfire", "Bench_Salvage", "Bench_Tannery" -> true;
            default -> false;
        };
    }

    @Nullable static RailBench capture(World world, long pos, String id) {
        var base = BlockEntities.get(BenchBlock.getComponentType(), world, x(pos), y(pos), z(pos));
        if (base == null || !base.getWindows().isEmpty()) return null;
        var result = new RailBench();
        result.table = BenchBlock.CODEC.encode(base, new ExtraInfo()).asDocument();
        result.state = Blocks.state(world, x(pos), y(pos), z(pos));
        if (Blocks.DEFAULT_STATE.equals(result.state) || WagonFurniture.tier(BlockType.getAssetMap().getAsset(id))) result.state = "";
        if (processing(id)) {
            var live = BlockEntities.get(ProcessingBenchBlock.getComponentType(), world, x(pos), y(pos), z(pos));
            if (live == null || live.getItemContainer() == null) return null;
            result.processor = ProcessingBenchBlock.CODEC.encode(live, new ExtraInfo()).asDocument();
        }
        return result.valid(id) ? result : null;
    }

    boolean valid(String id) {
        if (!WagonFurniture.bench(id) || table == null || processing(id) != (processor != null)) return false;
        var type = BlockType.getAssetMap().getAsset(id);
        if (type == null || !state.isEmpty() && type.getBlockForState(state) == null) return false;
        var bench = BenchBlock.CODEC.decode(table, new ExtraInfo());
        if (bench == null || bench.getTierLevel() < 1) return false;
        if (processor == null) return true;
        var live = ProcessingBenchBlock.CODEC.decode(processor, new ExtraInfo());
        return live != null && live.initializeBenchConfig(type) && live.getInputContainer() != null
            && live.getOutputContainer() != null && Float.isFinite(live.getFuelTime()) && Float.isFinite(live.getInputProgress());
    }

    @Nullable BenchBlock installed() {
        return table == null ? null : BenchBlock.CODEC.decode(table, new ExtraInfo());
    }

    RailBench copy() {
        var copy = new RailBench();
        copy.table = table.clone();
        if (processor != null) copy.processor = processor.clone();
        copy.state = state;
        copy.elapsed = elapsed;
        return copy;
    }

    boolean advance(World world, String id) {
        if (waiting || processor == null || !processor.getBoolean("Active", org.bson.BsonBoolean.FALSE).getValue()) return false;
        elapsed += 1f / Math.max(1, world.getTps());
        if (elapsed < .2f) return false;
        int tier = table.getInt32("TierLevel", new org.bson.BsonInt32(1)).getValue();
        var next = TrainKitchen.advance(world, id, processor, tier, elapsed);
        elapsed = 0;
        if (next == null) {
            // These sealed slots can change only after set-down. Avoid re-simulating a full tray every tick.
            waiting = true;
            return false;
        }
        processor = next;
        if (!processor.getBoolean("Active").getValue()) state = "";
        return true;
    }

    String model(String id) {
        var block = BlockType.getAssetMap().getAsset(id);
        var variant = state.isEmpty() || block == null ? null : block.getBlockForState(state);
        return variant == null ? id : variant.getId();
    }

    void drops(List<ItemStack> into) {
        var upgrades = BenchBlock.CODEC.decode(table, new ExtraInfo()).getUpgradeItems();
        if (upgrades != null) for (var item : upgrades) if (!ItemStack.isEmpty(item)) into.add(item);
        if (processor == null) return;
        var work = ProcessingBenchBlock.CODEC.decode(processor, new ExtraInfo());
        into.addAll(Containers.stacks(work.getInputContainer()));
        if (work.getFuelContainer() != null) into.addAll(Containers.stacks(work.getFuelContainer()));
        into.addAll(Containers.stacks(work.getOutputContainer()));
    }

    @Override public boolean lift(World world, long pos) {
        var base = BlockEntities.get(BenchBlock.getComponentType(), world, x(pos), y(pos), z(pos));
        if (base == null || !base.getWindows().isEmpty()) return false;
        if (processor != null && !new TravellingBench(processor).lift(world, pos)) return false;
        base.setUpgradeItems(new ItemStack[0]);
        return true;
    }

    @Override public void withdraw(World world, long pos) {
        lift(world, pos);
    }

    @Override public boolean restore(World world, long pos) {
        if (!state.isEmpty() && !Blocks.setState(world, x(pos), y(pos), z(pos), state)) return false;
        var base = BlockEntities.get(BenchBlock.getComponentType(), world, x(pos), y(pos), z(pos));
        if (base == null || !base.getWindows().isEmpty()) return false;
        BenchBlock.CODEC.decode(table, base, new ExtraInfo());
        BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
        return processor == null || new TravellingBench(processor).restore(world, pos);
    }
}
