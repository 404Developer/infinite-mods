package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.asset.type.item.config.ItemQuality;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.TreeSet;
import org.bson.BsonDocument;
import org.bson.BsonValue;

/** Stable opaque variant identifiers for Lua inventory comparisons.
 * A compound's key order is irrelevant. An array's order is part of its value. */
final class ItemVariant {
    private ItemVariant() {}

    @SuppressWarnings("deprecation")
    static String of(ItemStack stack) {
        var meta=stack.getMetadata();
        boolean quality=stack.getQualityIndex()!=stack.getItem().getQualityIndex();
        if (!quality && (meta==null || meta.isEmpty()) && stack.getDurability()==stack.getMaxDurability() &&
                stack.getMaxDurability()==stack.getItem().getMaxDurability()) return "";
        MessageDigest digest;
        try { digest=MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
        text(digest,Double.toString(stack.getDurability()));
        text(digest,Double.toString(stack.getMaxDurability()));
        if (quality) {
            var mark=ItemQuality.getAssetMap().getAsset(stack.getQualityIndex());
            text(digest,mark==null?Integer.toString(stack.getQualityIndex()):mark.getId());
        } else text(digest,"");
        append(digest,meta==null?new BsonDocument():meta);
        return HexFormat.of().formatHex(digest.digest(),0,16);
    }

    private static void number(MessageDigest digest,int value) {
        digest.update((byte)(value>>>24));
        digest.update((byte)(value>>>16));
        digest.update((byte)(value>>>8));
        digest.update((byte)value);
    }

    private static void text(MessageDigest digest,String value) {
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        number(digest,bytes.length);
        digest.update(bytes);
    }

    private static void append(MessageDigest digest,BsonValue value) {
        digest.update((byte)value.getBsonType().getValue());
        switch (value.getBsonType()) {
            case DOCUMENT -> {
                var doc=value.asDocument();
                number(digest,doc.size());
                for (String key:new TreeSet<>(doc.keySet())) {
                    text(digest,key);
                    append(digest,doc.get(key));
                }
            }
            case ARRAY -> {
                var list=value.asArray();
                number(digest,list.size());
                for (var child:list) append(digest,child);
            }
            case STRING -> text(digest,value.asString().getValue());
            case BINARY -> {
                var binary=value.asBinary();
                digest.update(binary.getType());
                byte[] data=binary.getData();
                number(digest,data.length);
                digest.update(data);
            }
            default -> text(digest,value.toString());
        }
    }
}
