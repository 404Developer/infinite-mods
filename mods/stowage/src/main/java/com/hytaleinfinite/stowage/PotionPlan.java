package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hytaleinfinite.api.fluid.WorldLiquids;
import com.hytaleinfinite.api.world.Fluids;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A personal list of plain restorative items. Each rule only authorises a specific item.
 * Other people using the same storage never inherit this permission. */
final class PotionPlan {
    enum When {
        NEVER("Never"), HURT("Health below"), SPRINT("Sprinting"), WATER("Under water"),
        BURN("On fire"), FALL("Falling far"), MINE("Mining"), DEBUFF("Negative effect"), ALWAYS("Always");
        final String label;
        When(String label) { this.label=label; }

        boolean matches(Carry player, EffectControllerComponent effects, int percent) {
            var ref=player.player().getReference();
            if (ref==null || !ref.isValid() || ref.getStore().getExternalData().getWorld()!=player.world()) return false;
            var db=ref.getStore();
            var movement=db.getComponent(ref,MovementStatesComponent.getComponentType());
            var state=movement==null ? null : movement.getMovementStates();
            return switch(this) {
                case NEVER -> false;
                case ALWAYS -> true;
                case HURT -> {
                    var stats=db.getComponent(ref,EntityStatMap.getComponentType());
                    var hp=stats==null ? null : stats.get(DefaultEntityStatTypes.getHealth());
                    yield hp!=null && hp.get()>0 && Rations.eligible(hp.get(),hp.getMax(),percent);
                }
                case SPRINT -> state!=null && state.sprinting;
                case WATER -> {
                    if (state==null || !(state.swimming || state.inFluid)) yield false;
                    var eyes=TargetUtil.getLook(ref,db);
                    if (eyes==null) yield false;
                    var p=eyes.getPosition();
                    var fluid=Fluids.fluid(player.world(),(int)Math.floor(p.x),(int)Math.floor(p.y),(int)Math.floor(p.z));
                    yield fluid!=null && "Water".equals(WorldLiquids.liquid(fluid));
                }
                case BURN -> Rations.present(effects,"Burn") || Rations.present(effects,"Lava_Burn")
                    || Rations.present(effects,"Flame_Staff_Burn");
                case FALL -> state!=null && state.fallingFar && !state.onGround && !state.flying && !state.gliding;
                case MINE -> {
                    var service=ServiceState.of(player,false);
                    yield service!=null && service.mining(player.world());
                }
                case DEBUFF -> {
                    for (int index : effects.getActiveEffectIndexes()) {
                        var effect=EntityEffect.getAssetMap().getAsset(index);
                        if (effect!=null && effect.isDebuff() && effects.hasEffect(index)) yield true;
                    }
                    yield Rations.poisoned(effects);
                }
            };
        }
    }

    static final class Entry {
        private static final BuilderCodec<Entry> CODEC=BuilderCodec.builder(Entry.class,Entry::new)
            .append(new KeyedCodec<>("Item",Codec.STRING),(e,v)->e.id=v,e->e.id).add()
            .append(new KeyedCodec<>("Condition",Codec.STRING),(e,v)->e.when=v,e->e.when).add()
            .append(new KeyedCodec<>("Below",Codec.INTEGER),(e,v)->e.percent=v,e->e.percent).add()
            .build();
        private String id, when;
        private int percent;
        private Entry() {}
        Entry(String id, When when, int percent) { this.id=id; this.when=when.name(); this.percent=percent; }
        When trigger() {
            for (var w : When.values()) if (w.name().equals(when)) return w;
            return When.NEVER;
        }
        boolean valid() {
            return id!=null && !id.isBlank() && id.length()<=256 && trigger()!=When.NEVER
                && percent>0 && percent<=100;
        }
        String item() { return id; }
        String label() { return trigger().label+(trigger()==When.HURT ? " "+percent+"%" : ""); }
        boolean matches(Carry player, EffectControllerComponent effects) {
            return valid() && trigger().matches(player,effects,percent);
        }
    }

    static final KeyedCodec<Entry[]> KEY=new KeyedCodec<>("PotionRules",new ArrayCodec<>(Entry.CODEC, n -> {
        if (n<0 || n>8) throw new IllegalArgumentException("Too many potion conditions");
        return new Entry[n];
    }));
    private final Map<String,Entry> rules=new LinkedHashMap<>();

    static boolean valid(Entry[] entries,int limit) {
        if (entries==null || entries.length==0 || entries.length>Math.min(limit,8)) return false;
        var seen=new HashSet<String>();
        for (var entry : entries) if (entry==null || !entry.valid() || !seen.add(entry.id)) return false;
        return true;
    }

    static Entry find(Entry[] entries, String id) {
        if (entries!=null) for (var entry : entries) if (entry!=null && id.equals(entry.id)) return entry;
        return null;
    }

    void restore(Entry[] entries,int limit) {
        rules.clear();
        if (valid(entries,limit)) for (var e : entries) rules.put(e.id,e);
    }
    Entry[] save() { return rules.values().toArray(Entry[]::new); }

    private static String id(ItemStack item) {
        return ItemStack.isEmpty(item) || !Cargo.same(item,new ItemStack(item.getItemId()))
            || !Rations.restorative(item.getItemId()) ? null : item.getItemId();
    }

    String cycle(ItemStack item,int limit) {
        var id=id(item);
        if (id==null) return "Select a plain restorative potion or antidote in cargo.";
        var before=rules.get(id);
        if (before==null && rules.size()>=limit) return "Set a condition to Never to free a slot.";
        var all=When.values();
        var next=before==null ? When.HURT : all[(before.trigger().ordinal()+1)%all.length];
        if (next==When.NEVER) {
            rules.remove(id);
            return "Never use this item.";
        }
        var entry=new Entry(id,next,before==null ? 75 : before.percent);
        rules.put(id,entry);
        return next==When.ALWAYS ? "Always can spend another after every cooldown." : entry.label();
    }
    String adjust(ItemStack item,int delta) {
        var entry=rules.get(id(item));
        if (entry==null || entry.trigger()!=When.HURT) return "Select a health condition.";
        var next=new Entry(entry.id,When.HURT,Math.clamp(entry.percent+delta,5,100));
        rules.put(entry.id,next);
        return next.label();
    }
    String label(ItemStack item) {
        var entry=rules.get(id(item));
        return entry==null ? "Never" : entry.label();
    }
    boolean health(ItemStack item) {
        var entry=rules.get(id(item));
        return entry!=null && entry.trigger()==When.HURT;
    }
    boolean always() { return rules.values().stream().anyMatch(e->e.trigger()==When.ALWAYS); }
    boolean remove(ItemStack item) { return !ItemStack.isEmpty(item) && rules.remove(item.getItemId())!=null; }
    List<ItemStack> samples() { return rules.keySet().stream().map(ItemStack::new).toList(); }
}
