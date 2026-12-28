package com.hytaleinfinite.glyph;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.bson.*;

/** Tool definitions for an add-on's actual item IDs. The optional wear predicate is a
 * read-only metadata check, for example the add-on's enchantment or attribute lookup. */
public final class RoverTools {
    private RoverTools() {}
    public enum Type {
        PICK(1,3), HOE(2,3), SWORD(3,9), AXE(4,6), SHOVEL(5,3);
        final int form;
        public final float attackDamage;
        Type(int form,float attackDamage) { this.form=form; this.attackDamage=attackDamage; }
    }

    public enum Wear { NEVER, ALWAYS, WHEN_MODIFIED }

    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    /** A trusted add-on can save these settings in a Hytale asset or its config.
     * An empty mining tag uses the tool's normal material rules. A non-empty
     * tag selects a group from turtle.inspect, subject to native world rules.
     * The add-on supplies its metadata test separately at registration time. */
    public record Definition(String item,Type type,Wear wear,float attackDamage,boolean allowModified,String miningTag) {
        public Definition {
            if (item==null || item.isBlank() || item.startsWith("Glyph_") || item.equals("Bench_WorkBench"))
                throw new IllegalArgumentException("Expected a tool ID");
            Objects.requireNonNull(type);
            Objects.requireNonNull(wear);
            if (!Float.isFinite(attackDamage) || attackDamage<=0)
                throw new IllegalArgumentException("Expected positive attack damage");
            miningTag=Objects.requireNonNullElse(miningTag,"").strip();
        }
        public BsonDocument toBson() {
            return new BsonDocument("Item",new BsonString(item))
                .append("Type",new BsonString(type.name())).append("Wear",new BsonString(wear.name()))
                .append("AttackDamage",new BsonDouble(attackDamage)).append("AllowModified",BsonBoolean.valueOf(allowModified))
                .append("MiningTag",new BsonString(miningTag));
        }
        public static Definition fromBson(BsonDocument data) {
            var type=Type.valueOf(data.getString("Type").getValue());
            return new Definition(data.getString("Item").getValue(),type,Wear.valueOf(data.getString("Wear").getValue()),
                (float)data.getNumber("AttackDamage",new BsonDouble(type.attackDamage)).doubleValue(),
                data.getBoolean("AllowModified",BsonBoolean.TRUE).getValue(),data.getString("MiningTag",new BsonString("")).getValue());
        }
    }

    private record Tool(Definition definition,Predicate<ItemStack> modified) {}
    private static final ConcurrentHashMap<String,Tool> addons=new ConcurrentHashMap<>();

    public static Registration register(String item,Type type,Wear wear,Predicate<ItemStack> modified) {
        return register(new Definition(item,type,wear,type.attackDamage,true,""),modified);
    }

    public static Registration register(Definition definition,Predicate<ItemStack> modified) {
        String item=definition.item;
        if (definition.wear==Wear.WHEN_MODIFIED || !definition.allowModified)
            Objects.requireNonNull(modified,"A metadata check is required");
        var entry=new Tool(definition,modified);
        if (addons.putIfAbsent(item,entry)!=null) throw new IllegalArgumentException("Already registered "+item);
        return ()->addons.computeIfPresent(item,(ignored,current)->current==entry?null:current);
    }

    private static Type type(String id) {
        var entry=addons.get(id);
        if (entry!=null) return entry.definition.type;
        if (id.startsWith("Tool_Pickaxe_")) return Type.PICK;
        if (id.startsWith("Tool_Hoe_")) return Type.HOE;
        if (id.startsWith("Weapon_Sword_")) return Type.SWORD;
        if (id.startsWith("Tool_Hatchet_")) return Type.AXE;
        if (id.startsWith("Tool_Shovel_")) return Type.SHOVEL;
        return null;
    }

    static int form(String id) {
        var type=type(id);
        return type==null?0:type.form;
    }

    static float attackDamage(ItemStack item) {
        if (ItemStack.isEmpty(item)) return 0;
        var entry=addons.get(item.getItemId());
        if (entry!=null) return entry.definition.attackDamage;
        var type=type(item.getItemId());
        if (type==null) return 0;
        // Some older assets omit ItemLevel, or use a separate progression for hoes.
        String id=item.getItemId();
        int tier=switch(id.substring(id.lastIndexOf('_')+1)) {
            case "Wood","Crude" -> 0;
            case "Copper","Scrap" -> 1;
            case "Iron","Bronze" -> 2;
            case "Thorium" -> 3;
            case "Cobalt" -> 4;
            case "Adamantite" -> 5;
            case "Mithril","Onyxium" -> 6;
            default -> Math.clamp(item.getItem().getItemLevel()/10,0,6);
        };
        return type.attackDamage+tier;
    }

    static String miningTag(ItemStack item) {
        var entry=ItemStack.isEmpty(item)?null:addons.get(item.getItemId());
        return entry==null?"":entry.definition.miningTag;
    }

    private static Wear policy(String id,Tool entry) {
        if (entry!=null) return entry.definition.wear;
        return id.endsWith("_Wood") || id.endsWith("_Crude")?Wear.ALWAYS:Wear.NEVER;
    }

    static boolean accepts(ItemStack item) {
        var id=item.getItemId();
        if (form(id)==0) return false;
        var entry=addons.get(id);
        if (entry!=null && !entry.definition.allowModified && entry.modified.test(item)) return false;
        return policy(id,entry)!=Wear.NEVER || item.getDurability()>=item.getMaxDurability();
    }

    /** Called once after a successful world action. The tool's other metadata is preserved. */
    static ItemStack used(ItemStack item) {
        if (ItemStack.isEmpty(item) || item.getMaxDurability()<=0) return item;
        var id=item.getItemId();
        var entry=addons.get(id);
        boolean wears=switch (policy(id,entry)) {
            case ALWAYS -> true;
            case NEVER -> false;
            case WHEN_MODIFIED -> entry.modified.test(item);
        };
        if (!wears) return item;
        return item.getDurability()<=1?null:item.withDurability(item.getDurability()-1);
    }
}
