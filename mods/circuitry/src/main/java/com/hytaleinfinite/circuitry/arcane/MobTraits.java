package com.hytaleinfinite.circuitry.arcane;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HealthRegenState;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentDisplayName;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import javax.annotation.Nullable;

/**
 * Explicit copy list for a fresh NPC. The engine owns identity, role AI, position, home and relationships.
 * Inventories, equipment, references to other entities and executable interaction state never enter an imprint.
 */
public final class MobTraits {
    static final String KEY = "CircuitryMobTraits";
    static final BuilderCodec<MobTraits> CODEC = BuilderCodec.builder(MobTraits.class, MobTraits::new)
        .append(new KeyedCodec<>("Appearance", Model.ModelReference.CODEC), (m, v) -> m.appearance = v, m -> m.appearance).add()
        .append(new KeyedCodec<>("Name", Codec.STRING), (m, v) -> m.name = plain(v), m -> m.name).add()
        .append(new KeyedCodec<>("Label", Codec.STRING), (m, v) -> m.label = plain(v), m -> m.label).add()
        .append(new KeyedCodec<>("Health", Codec.FLOAT), (m, v) -> m.health = v, m -> m.health).add()
        .append(new KeyedCodec<>("Regenerates", Codec.BOOLEAN), (m, v) -> m.regenerates = v, m -> m.regenerates).add()
        .append(new KeyedCodec<>("Oxygen", Codec.FLOAT), (m, v) -> m.oxygen = v, m -> m.oxygen).add()
        .append(new KeyedCodec<>("Mana", Codec.FLOAT), (m, v) -> m.mana = v, m -> m.mana).add()
        .append(new KeyedCodec<>("Stamina", Codec.FLOAT), (m, v) -> m.stamina = v, m -> m.stamina).add()
        .append(new KeyedCodec<>("Alarms", AlarmStore.CODEC), (m, v) -> m.alarms = v, m -> m.alarms).add()
        .append(new KeyedCodec<>("Conditions", MobCondition.ARRAY), (m, v) -> m.conditions = MobCondition.read(v), m -> m.conditions).add()
        .build();

    private Model.ModelReference appearance;
    private String name;
    private String label;
    private Boolean regenerates;
    private float health = -1, oxygen = -1, mana = -1, stamina = -1;
    private AlarmStore alarms;
    private MobCondition[] conditions;

    @Nullable private static String plain(@Nullable String text) {
        return text == null || text.isBlank() || text.length() > 128 || text.chars().anyMatch(Character::isISOControl)
            ? null : text;
    }

    private static float read(EntityStatMap stats, int type) {
        var stat = type < 0 ? null : stats.get(type);
        return stat != null && Float.isFinite(stat.get()) ? stat.get() : -1;
    }

    static MobTraits capture(Ref<EntityStore> ref, EntityStatMap stats) {
        var store = ref.getStore();
        var traits = new MobTraits();
        var visual = store.getComponent(ref, ModelComponent.getComponentType());
        if (visual != null) traits.appearance = visual.getModel().toReference();
        var display = store.getComponent(ref, PersistentDisplayName.getComponentType());
        if (display != null && display.getDisplayName() != null) traits.name = plain(display.getDisplayName().getRawText());
        var plate = store.getComponent(ref, Nameplate.getComponentType());
        if (plate != null) traits.label = plain(plate.getText());
        traits.health = read(stats, DefaultEntityStatTypes.getHealth());
        var healing = store.getComponent(ref, HealthRegenState.getComponentType());
        if (healing != null) traits.regenerates = healing.isRegenEnabled();
        traits.oxygen = read(stats, DefaultEntityStatTypes.getOxygen());
        traits.mana = read(stats, DefaultEntityStatTypes.getMana());
        traits.stamina = read(stats, DefaultEntityStatTypes.getStamina());
        traits.alarms = store.getComponent(ref, AlarmStore.getComponentType());
        traits.conditions = MobCondition.capture(ref);
        return traits;
    }

    private static void restore(EntityStatMap stats, int type, float value) {
        var stat = type < 0 ? null : stats.get(type);
        if (stat != null && Float.isFinite(value) && value >= 0) {
            stats.setStatValue(type, Math.clamp(value, stat.getMin(), stat.getMax()));
        }
    }

    /** Build the same validated shape for the space check and the new individual. */
    @Nullable Model reproductionModel() {
        if (appearance == null || appearance.getModelAssetId() == null) return null;
        var model = ModelAsset.getAssetMap().getAsset(appearance.getModelAssetId());
        float scale = appearance.getScale();
        if (model == null || !Float.isFinite(scale) || scale < model.getMinScale() || scale > model.getMaxScale()) return null;
        var parts = appearance.getRandomAttachmentIds();
        if (parts != null) {
            var choices = model.getRandomAttachmentSets();
            for (var part : parts.entrySet()) {
                if (choices == null || !choices.containsKey(part.getKey())
                        || !choices.get(part.getKey()).containsKey(part.getValue())) return null;
            }
        }
        return Model.createScaledModel(model, scale, parts);
    }

    private static void restoreModel(Model restored, NPCComponent npc, Ref<EntityStore> ref, Store<EntityStore> store) {
        var current = store.getComponent(ref, ModelComponent.getComponentType());
        if (current == null || !restored.getModelAssetId().equals(current.getModel().getModelAssetId())) return;
        npc.setInitialModelScale(restored.getScale());
        store.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(restored));
        store.putComponent(ref, PersistentModel.getComponentType(), new PersistentModel(restored.toReference()));
    }

    static void spawned(@Nullable MobTraits traits, @Nullable Model model, NPCComponent npc,
                        Ref<EntityStore> ref, Store<EntityStore> store) {
        // The role may start with equipment of its own. Do not make that a source of free gear either.
        for (var type : InventoryComponent.EVERYTHING) {
            var section = store.getComponent(ref, type);
            if (section != null && !section.getInventory().isEmpty()) section.getInventory().clear();
        }
        if (traits == null) return; // Imprint from a previous build.
        if (model != null) restoreModel(model, npc, ref, store);
        if (traits.name != null) {
            var display = Message.raw(traits.name);
            store.putComponent(ref, PersistentDisplayName.getComponentType(), new PersistentDisplayName(display));
            store.putComponent(ref, DisplayNameComponent.getComponentType(), new DisplayNameComponent(display));
        }
        if (traits.label != null) store.putComponent(ref, Nameplate.getComponentType(), new Nameplate(traits.label));
        if (traits.alarms != null && store.getComponent(ref, AlarmStore.getComponentType()) != null) {
            store.putComponent(ref, AlarmStore.getComponentType(), (AlarmStore) traits.alarms.clone());
        }
        if (traits.regenerates != null) {
            var healing = new HealthRegenState();
            healing.setRegenEnabled(traits.regenerates);
            store.putComponent(ref, HealthRegenState.getComponentType(), healing);
        }
        MobCondition.restore(traits.conditions, ref, store);
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        if (stats == null) return;
        if (traits.health > 0) restore(stats, DefaultEntityStatTypes.getHealth(), traits.health);
        restore(stats, DefaultEntityStatTypes.getOxygen(), traits.oxygen);
        restore(stats, DefaultEntityStatTypes.getMana(), traits.mana);
        restore(stats, DefaultEntityStatTypes.getStamina(), traits.stamina);
    }
}
