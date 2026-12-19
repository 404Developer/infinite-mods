package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.blueprint.BlueprintArchive;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.glue.Bonds;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;
import static com.hytaleinfinite.selftest.LargeDrawingTests.importSheet;

/** Reuse the stone section above the printer. One more layer puts both ends of a joint past index 65,535. */
record TallDrawingTests(SelfTest test, World world, PretendPlayer visitor, int x, int y, int z) {
    private static final String STONE = "Rock_Stone", CORNER = "Rock_Basalt";
    private static final int LAYER = 32 * 32, FULL = 64 * LAYER, TALL = FULL + LAYER;

    private long point(int i) {
        return BlockPos.pack(x + i % 32, y + i / LAYER, z + i / 32 % 32);
    }

    private void fill(int start, int end, String id) {
        for (int i = start; i < end; i++) Blocks.place(world, x + i % 32, y + i / LAYER, z + i / 32 % 32, id, UP);
    }

    private static byte[] bytes(ItemStack sheet) {
        String value = sheet.getFromMetadataOrNull("KineticDrawing", Codec.STRING);
        return Base64.getDecoder().decode(value.substring(value.indexOf(':') + 1));
    }

    @SuppressWarnings("deprecation")
    private static ItemStack reload(ItemStack sheet) {
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(sheet, new ExtraInfo()), new ExtraInfo());
        ItemMetadataValidation.requireValid(saved.getMetadata());
        return saved;
    }

    private ItemStack survey(int count, boolean marked) {
        var a = new Vector3i(x, count == TALL ? y : y + 1, z);
        var sheet = BlueprintStation.survey(world, a, new Vector3i(x + 31, y + 64, z + 31));
        if (!test.expect(sheet != null, "capture " + count + " blocks in one scroll")) return null;
        var saved = reload(sheet);
        var archive = bytes(saved);
        var reader = new BlueprintStation();
        reader.inventory().setItemStackForSlot((short) 0, saved);
        var bill = marked ? List.of(new BlueprintStation.Material(STONE, count - 1, 0),
            new BlueprintStation.Material(CORNER, 1, 0)) : List.of(new BlueprintStation.Material(STONE, count, 0));
        test.expect(reader.total() == count && reader.materials().equals(bill) && archive.length <= 256 * 1024
            && ByteBuffer.wrap(archive).getInt() == (count < FULL ? 0x4b425005 : 0x4b425006)
            && saved.equals(importSheet(archive)), "item and archive keep all " + count
                + (marked ? " cells with a basalt corner" : " stone cells") + " · " + archive.length + " bytes");
        return saved;
    }

    /** Recalculate the checksum so bad indexes and lengths have to fail the inner validator. */
    private static boolean rejected(byte[] file, int offset, int value) {
        var changed = ByteBuffer.wrap(file.clone());
        changed.putInt(offset, value);
        var crc = new CRC32();
        crc.update(changed.array(), 0, file.length - 4);
        changed.putInt(file.length - 4, (int) crc.getValue());
        return new ItemStack("Kinetic_Blueprint").equals(importSheet(changed.array()));
    }

    private void damage(byte[] file) {
        var buffer = ByteBuffer.wrap(file);
        int count = 12;
        for (int n = Short.toUnsignedInt(buffer.getShort(10)); n > 0; n--)
            count += 2 + Short.toUnsignedInt(buffer.getShort(count));
        int length = buffer.getInt(count + 4);
        test.expect(buffer.getInt(count) == TALL && rejected(file, count, TALL - 1)
            && rejected(file, count, -1) && rejected(file, count, Integer.MAX_VALUE)
            && rejected(file, count + 4, length - 1) && rejected(file, count + 4, length + 1),
            "reject excess expansion, impossible counts, partial streams and trailing compressed bytes");
        test.expect(rejected(file, file.length - 8, TALL) && rejected(file, file.length - 12, -1)
            && rejected(file, file.length - 12, 0), "refuse out-of-range and non-adjacent wide glue indexes");
    }

    /** Independently encode a six-digit setting index, including a valid stream one word beyond the safety budget. */
    private static byte[] boundary(int cells) {
        var words = ByteBuffer.allocate(cells * Long.BYTES);
        for (int i = 0; i < cells; i++) {
            words.putShort((short) (i / LAYER)).putShort((short) (i / 32 % 32)).putShort((short) (i % 32));
            words.putShort((short) (i == cells - 1 ? 256 : 0));
        }
        var table = new ByteArrayOutputStream();
        var file = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(file)) {
            try (var stream = new DeflaterOutputStream(table)) { stream.write(words.array()); }
            out.writeInt(0x4b425006);
            out.writeShort(32);
            out.writeShort(Math.ceilDiv(cells, LAYER));
            out.writeShort(32);
            out.writeShort(2);
            out.writeUTF(STONE);
            out.writeUTF("Kinetic_Creative_Motor");
            out.writeInt(cells);
            out.writeInt(table.size());
            table.writeTo(out);
            out.writeShort(1);
            out.writeUTF((cells - 1) + ":16");
            out.writeShort(0);
            var crc = new CRC32();
            crc.update(file.toByteArray());
            out.writeInt((int) crc.getValue());
        } catch (IOException error) {
            throw new AssertionError(error);
        }
        return file.toByteArray();
    }

    private static boolean endsWithSetting(ItemStack sheet, String setting) {
        var archive = bytes(sheet);
        // After the only setting are the empty joint count and the checksum.
        return setting.equals(new String(archive, archive.length - 6 - setting.length(), setting.length(),
            StandardCharsets.US_ASCII));
    }

    private void limits() {
        int limit = 131_072;
        var exact = boundary(limit);
        var over = boundary(limit + 1);
        var blank = new ItemStack("Kinetic_Blueprint");
        var sheet = reload(importSheet(exact));
        var reader = new BlueprintStation();
        reader.inventory().setItemStackForSlot((short) 0, sheet);
        test.expect(exact.length <= 256 * 1024 && reader.total() == limit
            && reader.materials().equals(List.of(new BlueprintStation.Material(STONE, limit - 1, 0),
                new BlueprintStation.Material("Kinetic_Creative_Motor", 1, 0)))
            && endsWithSetting(sheet, "131071:16"),
            "a six-digit setting survives import at the one MiB table boundary · " + exact.length + " bytes");
        test.expect(over.length <= 256 * 1024 && blank.equals(importSheet(over)),
            "the expanded table rejects one extra cell even inside a small file · " + over.length + " bytes");
    }

    private BlueprintStation printer() { return BlueprintStation.at(world, x + 3, y - 8, z + 3); }

    private void click(String button) {
        printer().click(world, x + 3, y - 8, z + 3, visitor.ref(), button);
    }

    private void mode(GameMode mode) {
        var ref = visitor.ref().getReference();
        Player.setGameMode(ref, mode, ref.getStore());
    }

    void run(Runnable next) {
        var ref = visitor.ref().getReference();
        var original = ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode();
        visitor.stand(x + 3.5, y - 6, z + 3.5);
        Runnable done = () -> {
            if (printer() != null) {
                click("Stop");
                printer().inventory().clear();
            }
            Blocks.place(world, x + 3, y - 8, z + 3, "air", UP);
            Bonds.release(world, point(TALL - 1));
            fill(0, TALL - 32 * LAYER, "air");
            mode(original);
            next.run();
        };
        fill(LAYER, TALL - 32 * LAYER, STONE);
        fill(TALL - 1, TALL, "air");
        survey(FULL - 1, false);
        fill(TALL - 1, TALL, STONE);
        var full = survey(FULL, false);
        fill(TALL - 1, TALL, CORNER);
        survey(FULL, true);
        fill(0, LAYER, STONE);
        test.expect(Bonds.join(world, point(TALL - 2), point(TALL - 1)) == 1
            && Bonds.join(world, point(FULL - 1), point(TALL - 1)) == 1,
            "join the unique corner to its neighbours across and above the short index boundary");
        var tall = survey(TALL, true);
        if (full == null || tall == null) {
            done.run();
            return;
        }
        damage(bytes(tall));
        limits();
        UUID owner = UUID.randomUUID();
        var read = BlueprintArchive.request(owner, 7, false, true, true, tall)
            .thenCompose(write -> BlueprintArchive.request(owner, 7, false, false, false, null));
        var header = read.thenCompose(file -> BlueprintArchive.inspect(owner, 7, false));
        test.when(header::isDone, 120, () -> {
            var info = header.getNow(null);
            var result = read.getNow(null);
            if (!test.expect(info != null && info.detail().contains("32 × 65 × 32") && info.detail().contains(TALL + " blocks")
                    && result != null && result.data() != null, "shelf reports the large count and all three dimensions")) {
                done.run();
                return;
            }
            var restored = importSheet(result.data());
            test.expect(restored.equals(tall), "recover the same scroll from a single large shelf file");
            Bonds.release(world, point(TALL - 1));
            fill(0, TALL, "air");
            Blocks.place(world, x + 3, y - 8, z + 3, "Kinetic_Blueprint_Printer", UP);
            mode(GameMode.Creative);
            test.later(6, () -> print(restored, 8, () -> resume(full, done), done));
        });
    }

    private void print(ItemStack scroll, int height, Runnable started, Runnable done) {
        var p = printer();
        if (!test.expect(p != null && p.configure(world, new Vector3i(x + 3, y - 8, z + 3),
                new int[]{0, 0, -3, height, -3}), "align the tall drawing at its lower corner")) {
            done.run();
            return;
        }
        p.inventory().setItemStackForSlot((short) 0, scroll);
        click("Preview");
        test.when(() -> !p.status().startsWith("Checking site"), 150, () -> {
            if (!test.expect(p.status().contains("Print to confirm"), "check the whole site · " + p.status())) {
                done.run();
                return;
            }
            click("Print");
            test.when(p::running, 150, () -> {
                if (test.expect(p.running(), "one confirmation starts " + p.total() + " placements · " + p.status())) started.run();
                else done.run();
            });
        });
    }

    private void resume(ItemStack full, Runnable done) {
        var p = printer();
        test.when(() -> p.progress() >= FULL || !p.running(), 450, () -> {
            click("Pause");
            var type = ChunkStore.REGISTRY.getData().getComponentType("KineticBlueprint");
            int cursor = p.progress();
            if (!test.expect(cursor >= FULL && cursor < TALL && p.paused()
                    && CabinGlueTests.reload(world, BlockPos.pack(x + 3, y - 8, z + 3), type, null)
                    && printer().paused() && printer().progress() == cursor && printer().total() == TALL,
                    "the paused job and its progress survive a reload at " + cursor + " · " + p.status())) {
                done.run();
                return;
            }
            test.later(4, () -> {
                click("Pause");
                test.when(() -> !printer().running(), 90, () -> finish(full, done));
            });
        });
    }

    private void finish(ItemStack full, Runnable done) {
        int placed = 0;
        for (int i = 0; i < TALL; i++) {
            var block = Blocks.type(world, x + i % 32, y + i / LAYER, z + i / 32 % 32);
            if (block != null && (i == TALL - 1 ? CORNER : STONE).equals(block.getId())) placed++;
        }
        test.expect(placed == TALL && printer().progress() == TALL && !printer().running()
            && Bonds.linked(world, point(TALL - 2), point(TALL - 1)) && Bonds.linked(world, point(FULL - 1), point(TALL - 1)),
            "one resumed print restores every cell, the distinct corner and both joints · " + placed + " · " + printer().status());
        Bonds.release(world, point(TALL - 1));
        fill(TALL - 1, TALL, "air");
        mode(GameMode.Adventure);
        var p = printer();
        p.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE));
        p.inventory().setItemStackForSlot((short) 2, new ItemStack(BlueprintStation.POWDER));
        print(full, 9, () -> {
            test.expect(p.materials().equals(List.of(new BlueprintStation.Material(STONE, 1, 1, FULL))),
                "the 65,536-block bill charges only the missing last stone");
            test.when(() -> !p.running(), 1300, () -> {
                test.expect(p.progress() == FULL && !p.running() && p.contents().size() == 1 && p.shots() == 399
                    && STONE.equals(Blocks.type(world, x + 31, y + 64, z + 31).getId()),
                    "a single 65,536-block survival job pays for the final cell once · " + p.status());
                done.run();
            });
        }, done);
    }
}
