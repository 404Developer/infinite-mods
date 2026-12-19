package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.blueprint.BlueprintArchive;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.SurveyInteraction;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Two clicks span four sections. Only three of the 45,448 positions hold building materials. */
record LargeDrawingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SCROLL = "Kinetic_Blueprint";

    private void useScroll(PretendPlayer visitor, Vector3i target) {
        var ref = visitor.ref().getReference();
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!chunk.getReferenceTo(i).equals(ref)) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Secondary, buffer);
                SurveyInteraction.use(world, buffer, context, context.getHeldItem(), target);
            }
        });
    }

    /** An independent writer for extended .kplan files, including invalid records with a correct CRC. */
    private static byte[] file(int width, int height, int depth, int cells, boolean duplicate) {
        byte[] id = "Rock_Stone".getBytes(StandardCharsets.UTF_8);
        var bytes = ByteBuffer.allocate(24 + id.length + 8 * cells);
        bytes.putInt(0x4b425003).putShort((short) width).putShort((short) height).putShort((short) depth);
        bytes.putShort((short) 1).putShort((short) id.length).put(id).putShort((short) cells);
        for (int i = 0; i < cells; i++) {
            int index = duplicate && i == cells - 1 ? i - 1 : i;
            bytes.putShort((short) (index / width / depth)).putShort((short) (index / width % depth));
            bytes.putShort((short) (index % width)).putShort((short) 0);
        }
        bytes.putShort((short) 0).putShort((short) 0);
        var crc = new CRC32();
        crc.update(bytes.array(), 0, bytes.position());
        bytes.putInt((int) crc.getValue());
        return bytes.array();
    }

    static ItemStack importSheet(byte[] file) {
        var bag = new SimpleItemContainer((short) 1);
        bag.setItemStackForSlot((short) 0, new ItemStack(SCROLL));
        new BlueprintArchive.Result("", file, false).copyTo(bag);
        return bag.getItemStack((short) 0);
    }

    private static byte[] corruptCount(byte[] file, int n) {
        var changed = ByteBuffer.wrap(file.clone());
        // One palette entry. Keep the outer checksum valid to exercise the compressed table's own bounds.
        changed.putShort(14 + Short.toUnsignedInt(changed.getShort(12)), (short) n);
        var crc = new CRC32();
        crc.update(changed.array(), 0, file.length - 4);
        changed.putInt(file.length - 4, (int) crc.getValue());
        return changed.array();
    }

    /** Reuse the uppermost section once the sparse survey has completed. */
    private void cube(PretendPlayer visitor, Runnable done) {
        var low = new Vector3i(x & ~31, (y + 103) & ~31, z & ~31);
        for (int dy = 0; dy < 32; dy++) for (int dz = 0; dz < 32; dz++) for (int dx = 0; dx < 32; dx++)
            Blocks.place(world, low.x + dx, low.y + dy, low.z + dz, "Rock_Stone", UP);
        var sheet = BlueprintStation.survey(world, low, new Vector3i(low).add(31, 31, 31));
        if (!test.expect(sheet != null, "survey all 32,768 stone blocks in a single drawing")) {
            done.run();
            return;
        }
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(sheet, new ExtraInfo()), new ExtraInfo());
        com.hypixel.hytale.server.core.inventory.ItemMetadataValidation.requireValid(saved.getMetadata());
        var reader = new BlueprintStation();
        reader.inventory().setItemStackForSlot((short) 0, saved);
        test.expect(reader.total() == 32768 && "32 × 32 × 32".equals(reader.dimensions())
            && reader.materials().equals(java.util.List.of(new BlueprintStation.Material("Rock_Stone", 32768, 0))),
            "a saved cube includes the last layer and charges every block");
        var owner = java.util.UUID.randomUUID();
        var read = BlueprintArchive.request(owner, 8, false, true, true, saved)
            .thenCompose(write -> BlueprintArchive.request(owner, 8, false, false, false, null));
        var header = read.thenCompose(file -> BlueprintArchive.inspect(owner, 8, false));
        test.when(header::isDone, 120, () -> {
            var info = header.getNow(null);
            var result = read.getNow(null);
            var file = result == null ? null : result.data();
            if (test.expect(info != null && info.detail().contains("32768 blocks") && file != null
                    && file.length < 256 * 1024 && ByteBuffer.wrap(file).getInt() == 0x4b425005,
                    "the shelf lists a compressed section under the file limit · " + (file == null ? "missing" : file.length))) {
                var blank = new ItemStack(SCROLL);
                test.expect(saved.equals(importSheet(file)), "a full section round-trips through the shelf");
                test.expect(blank.equals(importSheet(corruptCount(file, 1))) && blank.equals(importSheet(corruptCount(file, 65535))),
                    "rejected short and oversized expansions leave the blank untouched");
            }
            new TallDrawingTests(test, world, visitor, low.x, low.y - 33, low.z).run(done);
        });
    }

    /** Saved orders used the raw archive before compression was introduced. Check that exact byte layout. */
    private boolean legacyKey(BlueprintStation station, Vector3i printer, byte[] original) {
        if (!station.running()) return false;
        var data = BlueprintStation.CODEC.encode(station, new ExtraInfo()).asDocument();
        var order = data.getDocument("Order", null);
        if (order == null) return false;
        var dimension = world.getWorldConfig().getUuid();
        var header = ByteBuffer.allocate(32).putLong(dimension.getMostSignificantBits()).putLong(dimension.getLeastSignificantBits())
            .putLong(BlockPos.pack(printer.x + 1, printer.y, printer.z)).putInt(0).putInt(0);
        try {
            var digest = java.security.MessageDigest.getInstance("SHA-256");
            digest.update(header.array());
            return java.util.HexFormat.of().formatHex(digest.digest(original)).equals(order.getString("Layout").getValue());
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new AssertionError(error);
        }
    }

    private void dense(PretendPlayer visitor, Runnable finish) {
        var blank = new ItemStack(SCROLL);
        var limit = file(32, 32, 32, 32763, false);
        var over = file(32, 32, 32, 32764, false);
        var reader = new BlueprintStation();
        var nearLimit = importSheet(limit);
        boolean valid = false;
        try {
            com.hypixel.hytale.server.core.inventory.ItemMetadataValidation.requireValid(nearLimit.getMetadata());
            valid = true;
        } catch (RuntimeException invalid) {
            test.log("Invalid near-limit drawing · " + invalid.getClass().getSimpleName());
        }
        test.expect(valid, "a maximum-size portable drawing also passes native item metadata validation");
        test.expect(limit.length == 262138 && reader.accepts(0, nearLimit) && over.length == 262146
            && blank.equals(importSheet(over)), "the file limit accepts six spare bytes and rejects two bytes over without replacing the blank");
        test.expect(blank.equals(importSheet(file(10, 1, 1, 11, false))) && blank.equals(importSheet(file(10, 1, 1, 10, true))),
            "reject a valid checksum on a duplicate or out-of-bounds cell");
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        Player.setGameMode(ref, GameMode.Creative, store);
        var p = new Vector3i(x + 1, y + 25, z);
        visitor.stand(p.x + .5, p.y + 2, p.z + .5);
        Blocks.place(world, p.x, p.y, p.z, "Kinetic_Blueprint_Printer", UP);
        var last = new Vector3i(p).add(19, 11, 17);
        Blocks.place(world, last.x, last.y, last.z, "Rock_Basalt", UP);
        test.later(4, () -> {
            var station = BlueprintStation.at(world, p.x, p.y, p.z);
            if (!test.expect(station != null, "set up a printer for the dense drawing")) {
                Player.setGameMode(ref, mode, store);
                finish.run();
                return;
            }
            var original = file(19, 12, 18, 4104, false);
            station.inventory().setItemStackForSlot((short) 0, importSheet(original));
            station.configure(world, p, new int[]{0, 0, 1, 0, 0});
            java.util.function.Consumer<String> click = key -> station.click(world, p.x, p.y, p.z, visitor.ref(), key);
            for (int turn = 0; turn < 3; turn++) click.accept("Obstructions");
            test.expect(station.mode() == BlueprintStation.Mode.STRICT, "use Stop to reject a late obstruction");
            click.accept("Preview");
            click.accept("Print");
            test.expect(station.total() == 4104 && station.status().startsWith("Checking site") && !station.running(),
                "a 4,104-block preview defers printing while the remaining positions are unchecked");
            test.later(9, () -> {
                test.expect(station.status().contains("Blocked") && station.progress() == 0
                    && Blocks.type(world, p.x + 1, p.y, p.z) == BlockType.EMPTY, "an obstruction in the final batch prevents the first placement");
                Blocks.place(world, last.x, last.y, last.z, "air", UP);
                click.accept("Preview");
            });
            test.later(17, () -> {
                test.expect(station.status().contains("Print to confirm") && !station.running(), "the completed site check waits for confirmation");
                click.accept("Print");
                click.accept("Stop");
            });
            test.later(24, () -> {
                test.expect(!station.running() && station.progress() == 0 && Blocks.type(world, p.x + 1, p.y, p.z) == BlockType.EMPTY,
                    "Stop also cancels an in-flight site recheck");
                click.accept("Preview");
            });
            test.later(32, () -> click.accept("Print"));
            test.later(39, () -> {
                test.expect(station.running() && station.progress() > 0 && station.progress() < 4104,
                    "one confirmation rechecks the site then starts the same drawing · " + station.status());
                test.expect(legacyKey(station, p, original), "legacy job identity stays stable when an imported drawing is compressed");
                click.accept("Stop");
                station.inventory().clear();
                Blocks.place(world, p.x, p.y, p.z, "air", UP);
                Player.setGameMode(ref, mode, store);
                finish.run();
            });
        });
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var original = motion.getMovementStates();
        var old = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        byte active = bar.getActiveSlot();
        var saved = bar.getInventory().getItemStack((short) 0);
        var states = new MovementStates();
        states.onGround = true;
        visitor.keepUp(true);
        motion.setMovementStates(states);
        visitor.stand(x + 11.5, y + 52, z + 9.5);
        var low = new Vector3i(x, y, z);
        var high = new Vector3i(x + 22, y + 103, z + 18);
        Blocks.place(world, x, y, z, "Rock_Stone", UP);
        Blocks.place(world, x + 1, y, z, "Rock_Basalt", UP);
        Blocks.place(world, high.x, high.y, high.z, "Wood_Hardwood_Planks", UP);
        test.expect(Bonds.join(world, BlockPos.pack(x, y, z), BlockPos.pack(x + 1, y, z)) == 1, "join the foot of a tall drawing");
        bar.setActiveSlot((byte) 0, ref, store);
        var hand = bar.getInventory();
        hand.setItemStackForSlot((short) 0, new ItemStack(SCROLL), false);
        useScroll(visitor, low);
        var corner = hand.getItemStack((short) 0);
        useScroll(visitor, high);
        test.expect(corner.getFromMetadataOrNull("KineticCorner", Codec.LONG) != null
            && corner.equals(hand.getItemStack((short) 0)), "a tall selection keeps its corner while surveying");
        var reader = new BlueprintStation();
        Runnable finish = () -> {
            hand.setItemStackForSlot((short) 0, saved, false);
            bar.setActiveSlot(active, ref, store);
            motion.setMovementStates(original);
            visitor.stand(old.x, old.y, old.z);
            Blocks.place(world, x, y, z, "air", UP);
            Blocks.place(world, x + 1, y, z, "air", UP);
            Blocks.place(world, high.x, high.y, high.z, "air", UP);
            then.run();
        };
        test.later(2, () -> bar.setActiveSlot((byte) 1, ref, store));
        test.later(4, () -> bar.setActiveSlot((byte) 0, ref, store));
        test.later(17, () -> {
            test.expect(corner.equals(hand.getItemStack((short) 0)), "swapping away cancels the scan even after returning to that slot");
            useScroll(visitor, high);
            test.when(() -> reader.accepts(0, hand.getItemStack((short) 0)), 60, () -> {
                var item = hand.getItemStack((short) 0);
                if (!test.expect(reader.accepts(0, item), "resume from the original corner and complete the survey")) {
                    finish.run();
                    return;
                }
                var savedSheet = ItemStack.CODEC.decode(ItemStack.CODEC.encode(item, new ExtraInfo()), new ExtraInfo());
                reader.inventory().setItemStackForSlot((short) 0, savedSheet);
                test.expect(reader.total() == 3 && "23 × 104 × 19".equals(reader.dimensions()),
                    "keep three sparse blocks in a 104-high drawing through an item save · " + reader.dimensions());
                String payload = item.getFromMetadataOrNull("KineticDrawing", Codec.STRING);
                test.expect(payload != null && payload.startsWith("KBP3:") && payload.length() < 300
                    && !reader.accepts(0, item.withMetadata("KineticDrawing", Codec.STRING, payload.substring(0, payload.length() - 4))),
                    "a compact drawing rejects a truncated checksum");
                var owner = visitor.ref().getUuid();
                var transfer = BlueprintArchive.request(owner, 9, false, true, true, savedSheet)
                    .thenCompose(done -> BlueprintArchive.request(owner, 9, false, false, false, null));
                test.when(transfer::isDone, 90, () -> {
                    var result = transfer.getNow(null);
                    var bag = new SimpleItemContainer((short) 1);
                    bag.setItemStackForSlot((short) 0, new ItemStack(SCROLL));
                    test.expect(result != null && result.copyTo(bag).startsWith("Copied 3")
                        && savedSheet.equals(bag.getItemStack((short) 0)), "large drawings keep both glued faces and distant coordinates in file 9");
                    cube(visitor, () -> dense(visitor,
                        () -> new BeltDrawingTests(test, world, x + 3, y + 55, z + 6).run(visitor, finish)));
                });
            });
        });
    }
}
