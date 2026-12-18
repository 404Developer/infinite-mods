package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.building.Cladding;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.BlockPos.*;

final class CladdingTests {
    private static final String STONE = "Rock_Basalt";
    private static final List<String> SHAPES = List.of("Block", "Step", "Panel", "Bars");
    private final SelfTest test;
    private final World world;
    private final long origin;
    private final SimpleItemContainer hand = new SimpleItemContainer((short) 1);
    private final long[] frames = new long[SHAPES.size()];
    private final short slot = 0;

    CladdingTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        origin = pack(x, y, z);
        for (int i = 0; i < frames.length; i++) frames[i] = offset(origin, 0, 0, 4 * i);
    }

    int schedule() {
        test.step(0, this::build);
        test.step(8, this::finish);
        test.step(15, this::move);
        test.step(21, this::strip);
        test.step(25, this::remove);
        test.step(31, this::recover);
        return 32;
    }

    private void build() {
        for (int i = 0; i < frames.length; i++) {
            long p = frames[i];
            for (int dx = -1; dx <= 2; dx++) {
                for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                    int x = x(p) + dx, y = y(p) + dy, z = z(p) + dz;
                    if (Blocks.type(world, x, y, z) != BlockType.EMPTY)
                        Blocks.place(world, x, y, z, "air", RotationTuple.NONE);
                }
                test.place(x(p) + dx, y(p) - 1, z(p), "Rock_Stone", Direction.UP);
            }
            test.place(x(p), y(p), z(p), "Kinetic_Cladding_" + SHAPES.get(i), Direction.UP);
        }
    }

    private void finish() {
        var marked = new ItemStack(STONE).withMetadata("Lot", Codec.INTEGER, 61);
        for (var rejected : List.of(marked, new ItemStack("Kinetic_Motor"), new ItemStack("Rock_Basalt_Half"))) {
            hand.setItemStackForSlot(slot, rejected);
            Cladding.use(world, origin, false, hand, slot);
            test.expect(rejected.equals(hand.getItemStack(slot)) && Cladding.at(world, origin).contents().isEmpty(),
                "refuse marked items, machines and half blocks before charging");
        }
        hand.setItemStackForSlot(slot, new ItemStack(STONE, frames.length));
        for (int i = 0; i < frames.length; i++) {
            long p = frames[i];
            var bare = Blocks.type(world, x(p), y(p), z(p));
            String result = Cladding.use(world, p, false, hand, slot);
            var covered = Blocks.type(world, x(p), y(p), z(p));
            var part = Cladding.at(world, p);
            test.expect("Finish fitted".equals(result) && covered != bare && Blocks.withoutState(covered) == bare
                && covered.getHitboxTypeIndex() == bare.getHitboxTypeIndex()
                && covered.getCustomModelTexture()[0].getTexture().equals(BlockType.getAssetMap().getAsset(STONE).getTextures()[0].getNorth())
                && STONE.equals(part.material()), "keep the " + SHAPES.get(i) + " profile under the paid rock texture · " + result);
            var saved = Cladding.CODEC.decode(Cladding.CODEC.encode(part, new ExtraInfo()), new ExtraInfo());
            test.expect(part.clone().contents().equals(saved.contents()) && saved.contents().equals(List.of(new ItemStack(STONE))),
                "the cladding sample survives save and clone");
        }
        test.expect(ItemStack.isEmpty(hand.getItemStack(slot)), "one material block per frame");
    }

    private void move() {
        test.expect(BlockMotion.carry(world, frames, Direction.EAST), "carry all four finished profiles");
    }

    private void strip() {
        for (long start : frames) {
            long p = offset(start, Direction.EAST);
            var part = Cladding.at(world, p);
            test.expect(part != null && part.material().equals(STONE) && "Finish_Rock_Basalt".equals(Blocks.state(world, x(p), y(p), z(p)))
                && Blocks.type(world, x(start), y(start), z(start)) == BlockType.EMPTY, "preserve the appearance and material in transit");
        }
        long p = offset(origin, Direction.EAST);
        test.expect("Finish removed".equals(Cladding.use(world, p, true, hand, slot))
            && new ItemStack(STONE).equals(hand.getItemStack(slot)) && Cladding.at(world, p).contents().isEmpty()
            && Blocks.DEFAULT_STATE.equals(Blocks.state(world, x(p), y(p), z(p))), "strip a finish back to the empty hand once");
    }

    private void remove() {
        for (long start : frames) {
            long p = offset(start, Direction.EAST);
            Blocks.place(world, x(p), y(p), z(p), "air", RotationTuple.NONE);
        }
    }

    private void recover() {
        var port = ContainerPort.of(new SimpleItemContainer((short) 8));
        int count = DroppedItems.collect(world, new Vector3d(x(origin) - 3, y(origin) - 4, z(origin) - 3),
            new Vector3d(x(origin) + 4, y(origin) + 5, z(origin) + 16), port);
        test.expect(count == 3 && new ItemStack(STONE, 3).equals(port.extract(3, s -> true, false)),
            "no loose duplicates from movement or stripping, only the three covered frames drop stone · " + count);
    }
}
