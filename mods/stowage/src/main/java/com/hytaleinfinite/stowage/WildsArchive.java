package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.UUID;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

/**
 * One server-owned record per animal UUID. Only the current receipt can spend it.
 * Everything runs under the carrier lock. A claimed record is kept for diagnosis if
 * the server stops during an entity store transition and cannot be replayed.
 */
final class WildsArchive {
    private static final BsonDocumentCodec BSON = new BsonDocumentCodec();
    private static final int LIMIT = 512 * 1024;
    private static Path directory;
    private WildsArchive() {}

    static void open(Path folder) { directory = folder; }

    private static Path file(UUID id) { return directory.resolve(id + ".bson"); }

    static BsonDocument document(WildsMark mark, BsonDocument entity) {
        return new BsonDocument("Format", new BsonInt32(1)).append("Receipt", new BsonString(mark.token()))
            .append("Entity", entity);
    }

    static Holder<EntityStore> unpack(WildsMark mark, BsonDocument data) {
        var codec = EntityStore.REGISTRY.getEntityCodec();
        var holder = codec.decode(data, new ExtraInfo());
        if (holder == null || holder.getComponent(EntityStore.REGISTRY.getUnknownComponentType()) != null) return null;
        var npc = holder.getComponent(NPCComponent.getComponentType());
        var id = holder.getComponent(UUIDComponent.getComponentType());
        if (id == null || npc == null || !mark.serial().equals(id.getUuid())
                || !mark.occupant().equals(npc.getRoleName()) || holder.getComponent(TransformComponent.getComponentType()) == null
                || !sameEntity(data, codec.encode(holder, new ExtraInfo()).asDocument())) return null;
        // Keepers belong to another authority, including Circuitry companions. Never dissolve their bond.
        var components = data.getDocument("Components", data);
        for (var key : components.keySet()) {
            if (key.equals("CircuitryGrowth") || key.contains("Owner") || key.contains("Tamed")
                    || key.contains("Keeper") || key.contains("Companion") || key.contains("Chest")) return null;
        }
        return holder;
    }

    /** The server indexes active effects by asset number and serialises the map's values.
     * A different registry order can reverse two immunities on the same animal. */
    static boolean sameEntity(BsonDocument saved, BsonDocument encoded) {
        if (saved.equals(encoded)) return true;
        var left = effects(saved);
        var right = effects(encoded);
        if (left==null || right==null || left.size()!=right.size()) return false;
        var byId = new HashMap<String,BsonDocument>();
        for (var entry : left) {
            if (!(entry instanceof BsonDocument effect) || !(effect.get("EntityEffectId") instanceof BsonString id)
                    || id.getValue().isBlank() || byId.putIfAbsent(id.getValue(),effect)!=null) return false;
        }
        for (var entry : right) {
            if (!(entry instanceof BsonDocument effect) || !(effect.get("EntityEffectId") instanceof BsonString id)
                    || !effect.equals(byId.remove(id.getValue()))) return false;
        }
        // Compare the whole holder again with just that list in the saved order.
        var copy = encoded.clone();
        copy.getDocument("Components").getDocument("EffectController").put("ActiveEntityEffects",left);
        return saved.equals(copy);
    }

    private static BsonArray effects(BsonDocument entity) {
        return entity.get("Components") instanceof BsonDocument components
            && components.get("EffectController") instanceof BsonDocument controller
            && controller.get("ActiveEntityEffects") instanceof BsonArray effects ? effects : null;
    }

    static void write(UUID id, BsonDocument data) throws IOException {
        Files.createDirectories(directory);
        var payload = new RawBsonDocument(data, BSON).getByteBuffer().asNIO();
        if (payload.remaining() > LIMIT) throw new IOException("Animal record too large");
        var temp = Files.createTempFile(directory, "carrier-", ".tmp");
        try {
            try (var out = FileChannel.open(temp, StandardOpenOption.WRITE)) {
                while (payload.hasRemaining()) out.write(payload);
                out.force(true);
            }
            Files.move(temp, file(id), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    static BsonDocument read(UUID id) throws IOException {
        var path = file(id);
        if (Files.notExists(path)) return null;
        if (Files.size(path) > LIMIT) throw new IOException("Animal record too large");
        byte[] bytes = Files.readAllBytes(path);
        if (bytes.length < 5 || ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt() != bytes.length)
            throw new IOException("Damaged animal record");
        var data = new RawBsonDocument(bytes).decode(BSON);
        if (data.getInt32("Format").getValue() != 1) throw new IOException("Unknown carrier format");
        WildsMark mark = WildsMark.parse(data.getString("Receipt").getValue());
        if (mark == null || !id.equals(mark.serial())) throw new IOException("Invalid carrier receipt");
        return data;
    }

    static void claim(WildsMark mark, BsonDocument data) throws IOException {
        write(mark.serial(), data.clone().append("Claimed", new BsonInt32(1)));
    }

    static void spent(WildsMark mark) throws IOException {
        write(mark.serial(), document(mark, new BsonDocument()).append("Released", new BsonInt32(1)));
    }
}
