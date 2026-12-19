package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hytaleinfinite.kinetic.KineticSettings;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import javax.annotation.Nullable;

/** Ten numbered files per builder. The operator's Shared shelf is read-only in game.
 * Files carry only the dimensions, palette, cell words and validated settings of a drawing. */
public final class BlueprintArchive {
    private static final int MAGIC = 0x4b425001; // KBP, format 1
    private static final int GLUED = 0x4b425002;
    private static final int EXTENDED = 0x4b425003;
    private static final int NAMED = 0x4b425004;
    // Same header and settings as EXTENDED, with a length-prefixed zlib stream of cell words.
    private static final int COMPRESSED = 0x4b425005;
    // As COMPRESSED, but with a 32-bit block count and two 32-bit indexes per glued joint.
    private static final int LARGE = 0x4b425006;
    static final int LIMIT = 256 * 1024;
    /** Default number of files on each shelf. Read slots(shared) to get the live limit. */
    public static final int SLOTS = 10;

    public static int slots(boolean shared) {
        var settings = KineticSettings.current();
        return shared ? settings.sharedBlueprintSlots() : settings.blueprintFileSlots();
    }

    private static final Set<UUID> PENDING = ConcurrentHashMap.newKeySet();
    private static Path root;

    private BlueprintArchive() {}

    static void setup(Path directory) { root = directory.resolve("Blueprints"); }

    public record Result(String message, @Nullable byte[] data, boolean confirm) {
        private Result(String message) { this(message, null, false); }

        /** Run on the world thread, with a fresh reference to the visitor's own inventory. */
        public String copyTo(ItemContainer bag) {
            if (data == null) return message;
            var contents = contents(data);
            if (contents == null) return "Invalid or incompatible drawing";
            var plan = unpack(contents.drawing);
            if (plan == null) return "Invalid or incompatible drawing";
            return writeBlank(bag, plan, contents.title);
        }
    }

    private record Contents(String title, byte[] drawing) {}

    private static boolean validTitle(String name) {
        return !name.isBlank() && name.length() <= 32 && name.codePoints().noneMatch(c ->
            Character.isISOControl(c) || Character.getType(c) == Character.FORMAT || c == '<' || c == '>');
    }

    /** Only the scroll editor's short title travels with an exported file. Do not include the pin or owner. */
    static String title(ItemStack sheet, BlueprintPlan plan) {
        var display = sheet.getDisplayName();
        String value = display == null ? null : display.getRawText();
        String suffix = " · " + plan.dimensions();
        if (value == null || !value.endsWith(suffix)) return "";
        String name = value.substring(0, value.length() - suffix.length());
        return validTitle(name) ? name : "";
    }

    /** Duplicate one drawing onto an actual blank. The new copy has no pin or stored world location. */
    static String duplicate(ItemStack source, ItemContainer bag) {
        var plan = BlueprintPlan.read(source);
        if (plan == null) return "Choose a saved drawing";
        return writeBlank(bag, plan, title(source, plan));
    }

    private static String writeBlank(ItemContainer bag, BlueprintPlan plan, String title) {
        for (short slot = 0; slot < bag.getCapacity(); slot++) {
            var sheet = bag.getItemStack(slot);
            if (!SurveyInteraction.blank(sheet)) continue;
            ItemStack printed;
            try {
                printed = SurveyInteraction.finish(sheet, plan);
            } catch (IllegalArgumentException invalid) {
                return "Invalid or incompatible drawing";
            }
            if (!title.isEmpty()) printed = SurveyInteraction.title(printed, plan, title);
            return bag.replaceItemStackInSlot(slot, sheet, printed).succeeded()
                ? "Copied " + plan.cells().size() + (plan.cells().size() == 1 ? " block" : " blocks") + " to your scroll"
                : "Blank scroll changed";
        }
        return "Carry one blank Blueprint to import";
    }

    private static byte[] named(String title, byte[] drawing) throws IOException {
        if (title.isEmpty()) return drawing;
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            out.writeInt(NAMED);
            out.writeUTF(title);
            out.write(drawing);
            var crc = new CRC32();
            crc.update(bytes.toByteArray());
            out.writeInt((int) crc.getValue());
        }
        return bytes.toByteArray();
    }

    private static boolean checksum(byte[] file) {
        if (file.length < 18 || file.length > LIMIT) return false;
        var crc = new CRC32();
        crc.update(file, 0, file.length - 4);
        return ByteBuffer.wrap(file, file.length - 4, 4).getInt() == (int) crc.getValue();
    }

    @Nullable private static Contents contents(byte[] data) {
        if (!checksum(data)) return null;
        if (ByteBuffer.wrap(data).getInt() != NAMED) return new Contents("", data);
        try (var in = new DataInputStream(new ByteArrayInputStream(data, 4, data.length - 8))) {
            String name = in.readUTF();
            if (!validTitle(name)) return null;
            byte[] file = in.readAllBytes();
            return checksum(file) ? new Contents(name, file) : null;
        } catch (IOException invalid) {
            return null;
        }
    }

    private record Header(int version, BlueprintPlan.Drawing drawing, int cells) {}

    /** Inspect and import share the count checks. Reject impossible sizes before allocating a cell table. */
    private static Header header(DataInputStream in) throws IOException {
        int version = in.readInt();
        boolean extended = version == EXTENDED || version == COMPRESSED || version == LARGE;
        if (version != MAGIC && version != GLUED && !extended) throw new IOException("Unknown drawing format");
        var drawing = new BlueprintPlan.Drawing();
        drawing.format = extended ? 3 : version == GLUED ? 2 : 1;
        drawing.width = extended ? in.readUnsignedShort() : in.readUnsignedByte();
        drawing.height = extended ? in.readUnsignedShort() : in.readUnsignedByte();
        drawing.depth = extended ? in.readUnsignedShort() : in.readUnsignedByte();
        int colours = extended ? in.readUnsignedShort() : in.readUnsignedByte();
        if (!BlueprintPlan.fits(drawing.width, drawing.height, drawing.depth)
                || colours == 0 || colours > BlueprintPlan.MATERIALS) throw new IOException("Invalid drawing header");
        drawing.palette = new String[colours];
        for (int i = 0; i < colours; i++) drawing.palette[i] = in.readUTF();
        int cells = version == LARGE ? in.readInt() : in.readUnsignedShort();
        int limit = extended ? BlueprintPlan.MAX_BLOCKS : BlueprintPlan.DOCUMENT_CELLS;
        if (cells < 1 || cells > limit || version == LARGE && cells <= 0xffff
                || cells > (long) drawing.width * drawing.height * drawing.depth) throw new IOException("Invalid cell count");
        return new Header(version, drawing, cells);
    }

    @Nullable
    static BlueprintPlan unpack(byte[] file) {
        if (!checksum(file)) return null;
        try (var in = new DataInputStream(new ByteArrayInputStream(file, 0, file.length - 4))) {
            var header = header(in);
            int magic = header.version;
            var drawing = header.drawing;
            boolean extended = drawing.format == 3;
            int cells = header.cells;
            var words = magic == COMPRESSED || magic == LARGE ? inflate(in, cells) : null;
            if (words == null && cells * (extended ? Long.BYTES : Integer.BYTES) > in.available()) return null;
            drawing.blocks = new Integer[cells];
            if (extended) drawing.positions = new long[cells];
            for (int i = 0; i < cells; i++) {
                if (extended) {
                    long record = words == null ? in.readLong() : words.getLong();
                    drawing.positions[i] = record >>> 16;
                    drawing.blocks[i] = (int) record & 65535;
                } else drawing.blocks[i] = in.readInt();
            }
            int count = in.readUnsignedShort();
            if (count > cells || count > BlueprintPlan.NOTES) return null;
            drawing.settings = new String[count];
            for (int i = 0; i < count; i++) drawing.settings[i] = in.readUTF();
            if (extended || magic == GLUED) {
                int faces = in.readUnsignedShort();
                int stride = magic == LARGE ? 2 * Integer.BYTES : Integer.BYTES;
                if (!extended && faces < 1 || faces > 3 * cells || faces * stride != in.available()) return null;
                var joints = new ArrayList<PlanBonds.Face>(faces);
                for (int i = 0; i < faces; i++) joints.add(magic == LARGE
                    ? new PlanBonds.Face(in.readInt(), in.readInt()) : PlanBonds.Face.unpack(in.readInt()));
                drawing.faces = List.copyOf(joints);
            }
            return in.read() == -1 ? BlueprintPlan.decode(drawing) : null;
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    /** Bound expansion by the checked count. Never inflate settings, a second stream or another archive. */
    private static ByteBuffer inflate(DataInputStream in, int cells) throws IOException {
        int size = in.readInt();
        if (size < 1 || size > in.available() - 4) throw new IOException("Invalid cell table size");
        int expected = cells * Long.BYTES;
        var words = new byte[expected + 1];
        try (var zip = new Inflater()) {
            zip.setInput(in.readNBytes(size));
            if (zip.inflate(words) != expected || !zip.finished() || zip.getRemaining() != 0)
                throw new IOException("Invalid cell table");
            return ByteBuffer.wrap(words, 0, expected);
        } catch (DataFormatException e) {
            throw new IOException("Damaged cell table", e);
        }
    }

    @Nullable private static byte[] compress(BlueprintPlan.Drawing drawing) {
        if (drawing.format != 3 || drawing.blocks.length <= BlueprintPlan.DOCUMENT_CELLS) return null;
        var words = ByteBuffer.allocate(drawing.blocks.length * Long.BYTES);
        for (int i = 0; i < drawing.blocks.length; i++)
            words.putLong(drawing.positions[i] << 16 | drawing.blocks[i]);
        // A short buffer also bounds time and space spent trying to compress incompressible input.
        var output = new byte[Math.min(LIMIT, words.capacity() - Integer.BYTES)];
        try (var zip = new Deflater(Deflater.BEST_SPEED)) {
            zip.setInput(words.array());
            zip.finish();
            int size = zip.deflate(output);
            return zip.finished() ? java.util.Arrays.copyOf(output, size) : null;
        }
    }

    static byte[] pack(BlueprintPlan.Drawing drawing) throws IOException {
        return encode(drawing, true);
    }

    /** Keep job keys stable for old drawings and across library versions with different compression. */
    static byte[] identity(BlueprintPlan.Drawing drawing) throws IOException {
        return encode(drawing, false);
    }

    private static byte[] encode(BlueprintPlan.Drawing drawing, boolean compact) throws IOException {
        boolean large = drawing.blocks.length > 0xffff;
        if (drawing.blocks.length < 1 || drawing.blocks.length > BlueprintPlan.MAX_BLOCKS
                || large && drawing.format != 3 || drawing.settings.length > drawing.blocks.length
                || drawing.settings.length > BlueprintPlan.NOTES || drawing.faces.size() > 0xffff)
            throw new IOException("Invalid drawing size");
        var compressed = compact ? compress(drawing) : null;
        if (large && compact && compressed == null) throw new IOException("Drawing exceeds file limit");
        var bytes = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(bytes)) {
            boolean extended = drawing.format == 3;
            out.writeInt(large ? LARGE : compressed != null ? COMPRESSED : extended ? EXTENDED
                : drawing.format == 2 ? GLUED : MAGIC);
            for (int n : new int[]{drawing.width, drawing.height, drawing.depth, drawing.palette.length}) {
                if (extended) out.writeShort(n);
                else out.writeByte(n);
            }
            for (String id : drawing.palette) out.writeUTF(id);
            if (large) out.writeInt(drawing.blocks.length);
            else out.writeShort(drawing.blocks.length);
            if (compressed != null) {
                out.writeInt(compressed.length);
                out.write(compressed);
            } else {
                // A large uncompressed table is used only for identity, never as an importable file.
                if (large) out.writeInt(0);
                for (int i = 0; i < drawing.blocks.length; i++) {
                    if (extended) out.writeLong(drawing.positions[i] << 16 | drawing.blocks[i]);
                    else out.writeInt(drawing.blocks[i]);
                }
            }
            out.writeShort(drawing.settings.length);
            for (String setting : drawing.settings) out.writeUTF(setting);
            if (extended || drawing.format == 2) {
                out.writeShort(drawing.faces.size());
                for (var face : drawing.faces) {
                    if (large) {
                        out.writeInt(face.a());
                        out.writeInt(face.b());
                    } else out.writeInt(face.packed());
                }
            }
            var crc = new CRC32();
            crc.update(bytes.toByteArray());
            out.writeInt((int) crc.getValue());
        }
        return bytes.toByteArray();
    }

    // Plain Base64 of the same file used on disk, so players can bring a drawing without server filesystem access.
    static final int CODE_LENGTH = 4 * Math.ceilDiv(LIMIT, 3);

    @Nullable static String share(ItemStack source) {
        var plan = BlueprintPlan.read(source);
        if (plan == null) return null;
        try {
            var file = named(title(source, plan), pack(plan.drawing()));
            return file.length > LIMIT ? null : java.util.Base64.getEncoder().encodeToString(file);
        } catch (IOException invalid) {
            return null;
        }
    }

    static String importCode(String code, ItemContainer bag, String badPrefab) {
        if (code.isEmpty()) return "Paste a drawing code first";
        if (code.length() > CODE_LENGTH) return "Drawing too large · 256 KiB maximum";
        if (code.startsWith("\uFEFF")) code = code.substring(1).stripLeading();
        if (code.startsWith("{")) {
            var plan = PrefabDrawing.read(code);
            return plan == null ? badPrefab : writeBlank(bag, plan, "");
        }
        final byte[] file;
        try {
            file = java.util.Base64.getDecoder().decode(code);
        } catch (IllegalArgumentException invalid) {
            return "Invalid drawing code";
        }
        // Reuse file validation, including checksum, item, pose, setting and volume checks.
        return new Result("", file, false).copyTo(bag);
    }

    /** No path components come from text fields or file contents. Only a server UUID and a slot. */
    public static CompletableFuture<Result> request(UUID owner, int slot, boolean shared, boolean write,
                                                     boolean overwrite, @Nullable ItemStack sheet) {
        if (slot < 1 || slot > slots(shared) || owner == null || root == null || shared && write)
            return CompletableFuture.completedFuture(new Result("Unavailable file slot"));
        BlueprintPlan plan = write ? BlueprintPlan.read(sheet) : null;
        if (write && plan == null) return CompletableFuture.completedFuture(new Result("Insert a saved drawing first"));
        if (!PENDING.add(owner)) return CompletableFuture.completedFuture(new Result("Another file is in use"));
        var drawing = plan == null ? null : plan.drawing();
        String label = plan == null ? "" : title(sheet, plan);
        Path base = root;
        return CompletableFuture.supplyAsync(() -> {
            try {
                return transfer(base, shared ? "Shared" : owner.toString(), slot, drawing, label, overwrite);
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

    public record Info(String title, String detail) {}

    /** Read one slot on a worker. Only parse its file header here. The live server validates the plan on import. */
    public static CompletableFuture<Info> inspect(UUID owner, int slot, boolean shared) {
        var base = root;
        var unavailable = new Info("Unavailable", "");
        if (base == null || owner == null || slot < 1 || slot > slots(shared)) return CompletableFuture.completedFuture(unavailable);
        return CompletableFuture.supplyAsync(() -> {
            try {
                var result = transfer(base, shared ? "Shared" : owner.toString(), slot, null, "", false);
                if (result.data == null) return new Info(result.message, "");
                var file = contents(result.data);
                if (file == null) return new Info("Damaged file", "");
                try (var in = new DataInputStream(new ByteArrayInputStream(file.drawing))) {
                    var header = header(in);
                    var drawing = header.drawing;
                    return new Info(file.title.isEmpty() ? "Drawing " + slot : file.title,
                        drawing.width + " × " + drawing.height + " × " + drawing.depth
                            + "    ·    " + header.cells + " blocks    ·    " + Math.ceilDiv(result.data.length, 1024) + " KiB");
                }
            } catch (NoSuchFileException empty) {
                return new Info("Empty slot", "");
            } catch (IOException | RuntimeException failed) {
                return unavailable;
            }
        });
    }

    private static Result transfer(Path root, String shelf, int slot, @Nullable BlueprintPlan.Drawing drawing,
                                   String title, boolean overwrite) throws IOException {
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

        var bytes = named(title, pack(drawing));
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
