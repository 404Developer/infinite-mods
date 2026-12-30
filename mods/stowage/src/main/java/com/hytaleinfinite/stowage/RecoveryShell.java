package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

/**
 * Preserve the entire component when an irreversible removal cannot produce a
 * normal portable item. The old key still excludes it from cargo and crafting.
 * The envelope has no usable slots. Only the normal decoder may reopen it.
 */
@SuppressWarnings("deprecation")
final class RecoveryShell {
    static final String RECOVERY = "Recovery";
    private static final int INLINE = 2_900_000; // Base64 plus envelope below the 4,096,000-byte wire limit
    private static final int MAX_RAW = 64 * 1024 * 1024;
    private static Path directory;

    private RecoveryShell() {}
    static void directory(Path path) { directory = path; }

    static boolean fits(ItemStack item) {
        try {
            var data = item.getMetadata();
            if (data == null || data.isEmpty()) return true;
            ItemMetadataValidation.requireValid(data);
            var metadata = item.toPacket().metadata;
            return metadata == null || metadata.getBytes(StandardCharsets.UTF_8).length <= 4_000_000;
        } catch (RuntimeException invalid) {
            return false;
        }
    }

    static ItemStack keep(String key, String kind, BsonDocument component) {
        byte[] bytes = compress(component);
        String token = bytes.length > INLINE && directory != null ? archive(bytes) : null;
        // Removal has already happened. Even on a disk error retain the original
        // bytes in the world save rather than silently dropping the paid balance.
        if (token == null) token = "inline:" + Base64.getEncoder().encodeToString(bytes);
        var data = new BsonDocument("Kind", new BsonString(kind))
            .append("Version", new BsonInt32(-1))
            .append(RECOVERY, new BsonString(token))
            .append("Checksum", new BsonString(checksum(key, kind, bytes)));
        return new ItemStack(kind, 1, new BsonDocument(key, data));
    }

    private static byte[] compress(BsonDocument document) {
        var buf = new RawBsonDocument(document, new BsonDocumentCodec()).getByteBuffer();
        try {
            var out = new ByteArrayOutputStream();
            try (var stream = new GZIPOutputStream(out)) {
                byte[] part = new byte[Math.min(buf.remaining(), 8192)];
                while (buf.hasRemaining()) {
                    int n = Math.min(part.length, buf.remaining());
                    buf.get(part, 0, n);
                    stream.write(part, 0, n);
                }
            }
            return out.toByteArray();
        } catch (IOException unexpected) {
            throw new UncheckedIOException(unexpected);
        } finally {
            buf.release();
        }
    }

    private static String checksum(String key, String kind, byte[] bytes) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            digest.update((key + "/" + kind + "/").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    // Only exceptional, incompressible old saves need a server-local receipt.
    // No existing record is overwritten, including during recovery or rollback.
    private static String archive(byte[] bytes) {
        String id = UUID.randomUUID().toString();
        try {
            Files.createDirectories(directory);
            try (var file = FileChannel.open(directory.resolve(id + ".bson.gz"),
                    StandardOpenOption.WRITE, StandardOpenOption.CREATE_NEW)) {
                var buf = ByteBuffer.wrap(bytes);
                while (buf.hasRemaining()) file.write(buf);
                file.force(true);
            }
            return "file:" + id;
        } catch (IOException failure) {
            System.getLogger(RecoveryShell.class.getName()).log(System.Logger.Level.ERROR,
                "Cannot archive an oversized Stowage shell. Preserving its bytes inline.", failure);
            return null;
        }
    }

    private static Path file(String token) {
        if (directory == null || !token.startsWith("file:")) return null;
        String id = token.substring(5);
        if (!UUID.fromString(id).toString().equals(id)) return null;
        return directory.resolve(id + ".bson.gz");
    }

    /** Caller must validate the complete decoded component against the result. */
    static BsonDocument read(ItemStack shell, String key) {
        var data = shell.getMetadata().getDocument(key);
        if (!data.containsKey(RECOVERY)) return data;
        if (data.size() != 4 || data.getInt32("Version").getValue() != -1
                || !shell.getItemId().equals(data.getString("Kind").getValue())) return null;
        try {
            String token = data.getString(RECOVERY).getValue();
            byte[] bytes;
            if (token.startsWith("inline:")) {
                if (token.length() > MAX_RAW * 2) return null;
                bytes = Base64.getDecoder().decode(token.substring(7));
            } else {
                var path = file(token);
                if (path == null) return null;
                try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                    bytes = in.readNBytes(MAX_RAW + 1);
                }
                if (bytes.length > MAX_RAW) return null;
            }
            if (!checksum(key, shell.getItemId(), bytes).equals(data.getString("Checksum").getValue())) return null;
            try (var stream = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                byte[] raw = stream.readNBytes(MAX_RAW + 1);
                if (raw.length > MAX_RAW || raw.length < 5 || raw[raw.length - 1] != 0
                        || ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN).getInt() != raw.length) return null;
                var decoded = new RawBsonDocument(raw).decode(new BsonDocumentCodec());
                return decoded.containsKey(RECOVERY) ? null : decoded;
            }
        } catch (IOException invalid) {
            return null;
        }
    }

    static boolean external(ItemStack shell) {
        if (!Packed.sealed(shell) && !Cistern.sealed(shell)) return false;
        var data = shell.getMetadata().get(Packed.sealed(shell) ? Packed.KEY : Cistern.KEY);
        return data.isDocument() && data.asDocument().isString(RECOVERY)
            && data.asDocument().getString(RECOVERY).getValue().startsWith("file:");
    }

    /** Retire the unique file only at a paid placement. Previews never consume a receipt. */
    static boolean claim(ItemStack shell) {
        if (!external(shell)) return true;
        String key = Packed.sealed(shell) ? Packed.KEY : Cistern.KEY;
        try {
            var path = file(shell.getMetadata().getDocument(key).getString(RECOVERY).getValue());
            if (path == null || read(shell, key) == null) return false;
            Files.move(path, path.resolveSibling(path.getFileName() + ".used"));
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
}
