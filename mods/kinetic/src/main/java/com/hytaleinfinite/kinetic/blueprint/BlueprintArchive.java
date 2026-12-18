package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;
import javax.annotation.Nullable;

/** Ten numbered files per builder. The operator's Shared shelf is read-only in game.
 * Files carry only the dimensions, palette, cell words and validated settings of a drawing. */
public final class BlueprintArchive {
    private static final int MAGIC = 0x4b425001; // KBP, format 1
    private static final int GLUED = 0x4b425002;
    private static final int LIMIT = 256 * 1024;
    public static final int SLOTS = 10;
    private static final Set<UUID> PENDING = ConcurrentHashMap.newKeySet();
    private static Path root;

    private BlueprintArchive() {}

    static void setup(Path directory) { root = directory.resolve("Blueprints"); }

    public record Result(String message, @Nullable byte[] data, boolean confirm) {
        private Result(String message) { this(message, null, false); }

        /** Run on the world thread, with a fresh reference to the visitor's own inventory. */
        public String copyTo(ItemContainer bag) {
            if (data == null) return message;
            var plan = unpack(data);
            if (plan == null) return "Invalid or incompatible drawing";
            for (short slot = 0; slot < bag.getCapacity(); slot++) {
                var sheet = bag.getItemStack(slot);
                if (!SurveyInteraction.blank(sheet)) continue;
                var printed = SurveyInteraction.finish(sheet, plan);
                return bag.replaceItemStackInSlot(slot, sheet, printed).succeeded()
                    ? "Copied " + plan.cells().size() + " blocks to your scroll" : "Blank scroll changed";
            }
            return "Carry one blank Blueprint to import";
        }
    }

    @Nullable
    private static BlueprintPlan unpack(byte[] file) {
        if (file.length < 18 || file.length > LIMIT) return null;
        var crc = new CRC32();
        crc.update(file, 0, file.length - 4);
        if (ByteBuffer.wrap(file, file.length - 4, 4).getInt() != (int) crc.getValue()) return null;
        try (var in = new DataInputStream(new ByteArrayInputStream(file, 0, file.length - 4))) {
            int magic = in.readInt();
            if (magic != MAGIC && magic != GLUED) return null;
            var drawing = new BlueprintPlan.Drawing();
            drawing.format = magic == GLUED ? 2 : 1;
            drawing.width = in.readUnsignedByte();
            drawing.height = in.readUnsignedByte();
            drawing.depth = in.readUnsignedByte();
            int colours = in.readUnsignedByte();
            if (colours == 0 || colours > BlueprintPlan.MATERIALS) return null;
            drawing.palette = new String[colours];
            for (int i = 0; i < colours; i++) drawing.palette[i] = in.readUTF();
            int cells = in.readUnsignedShort();
            if (cells == 0 || cells > BlueprintPlan.MAX_BLOCKS) return null;
            drawing.blocks = new Integer[cells];
            for (int i = 0; i < cells; i++) drawing.blocks[i] = in.readInt();
            int count = in.readUnsignedShort();
            if (count > cells) return null;
            drawing.settings = new String[count];
            for (int i = 0; i < count; i++) drawing.settings[i] = in.readUTF();
            if (magic == GLUED) {
                int faces = in.readUnsignedShort();
                if (faces < 1 || faces > 3 * cells) return null;
                drawing.faces = new Integer[faces];
                for (int i = 0; i < faces; i++) drawing.faces[i] = in.readInt();
            }
            return in.read() == -1 ? BlueprintPlan.decode(drawing) : null;
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    private static byte[] pack(BlueprintPlan.Drawing drawing) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(drawing.format == 2 ? GLUED : MAGIC);
            out.writeByte(drawing.width);
            out.writeByte(drawing.height);
            out.writeByte(drawing.depth);
            out.writeByte(drawing.palette.length);
            for (String id : drawing.palette) out.writeUTF(id);
            out.writeShort(drawing.blocks.length);
            for (int cell : drawing.blocks) out.writeInt(cell);
            out.writeShort(drawing.settings.length);
            for (String setting : drawing.settings) out.writeUTF(setting);
            if (drawing.format == 2) {
                out.writeShort(drawing.faces.length);
                for (int face : drawing.faces) out.writeInt(face);
            }
            var crc = new CRC32();
            crc.update(bytes.toByteArray());
            out.writeInt((int) crc.getValue());
        }
        return bytes.toByteArray();
    }

    /** No path components come from text fields or file contents. Only a server UUID and a slot. */
    public static CompletableFuture<Result> request(UUID owner, int slot, boolean shared, boolean write,
                                                     boolean overwrite, @Nullable ItemStack sheet) {
        if (slot < 1 || slot > SLOTS || owner == null || root == null || shared && write)
            return CompletableFuture.completedFuture(new Result("Unavailable file slot"));
        BlueprintPlan plan = write ? BlueprintPlan.read(sheet) : null;
        if (write && plan == null) return CompletableFuture.completedFuture(new Result("Insert a saved drawing first"));
        if (!PENDING.add(owner)) return CompletableFuture.completedFuture(new Result("Another file is in use"));
        var drawing = plan == null ? null : plan.drawing();
        Path base = root;
        return CompletableFuture.supplyAsync(() -> {
            try {
                return transfer(base, shared ? "Shared" : owner.toString(), slot, drawing, overwrite);
            } catch (FileAlreadyExistsException exists) {
                return new Result("File exists · Press Replace to confirm", null, true);
            } catch (NoSuchFileException absent) {
                return new Result("No drawing in file " + slot);
            } catch (IOException | RuntimeException error) {
                return new Result("File unavailable · Check server storage");
            } finally {
                PENDING.remove(owner);
            }
        });
    }

    private static Result transfer(Path root, String shelf, int slot, @Nullable BlueprintPlan.Drawing drawing,
                                   boolean overwrite) throws IOException {
        if (Files.isSymbolicLink(root)) throw new IOException();
        Path folder = root.resolve(shelf);
        if (Files.isSymbolicLink(folder)) throw new IOException();
        Path file = folder.resolve(slot + ".kplan");
        if (Files.isSymbolicLink(file)) throw new IOException();
        if (drawing == null) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new NoSuchFileException(file.toString());
            try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                var bytes = in.readNBytes(LIMIT + 1);
                if (bytes.length > LIMIT) return new Result("File exceeds 256 KB");
                return new Result("Importing", bytes, false);
            }
        }

        var bytes = pack(drawing);
        if (bytes.length > LIMIT) return new Result("Drawing exceeds 256 KB");
        Files.createDirectories(folder);
        Path pending = Files.createTempFile(folder, "writing-", ".tmp");
        try {
            Files.write(pending, bytes);
            if (overwrite) Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(pending, file);
            return new Result("Saved in file " + slot + " · " + drawing.blocks.length + " blocks");
        } finally {
            Files.deleteIfExists(pending);
        }
    }
}
