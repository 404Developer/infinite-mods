package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.EnumCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Per-character display choices. No live sounds or world state belong in this component. */
public final class WorkshopPreferences implements Component<EntityStore> {
    static ComponentType<EntityStore, WorkshopPreferences> type;

    public enum Captions { OFF, ALERTS, ON }

    public static final BuilderCodec<WorkshopPreferences> CODEC = BuilderCodec.builder(WorkshopPreferences.class, WorkshopPreferences::new)
        .append(new KeyedCodec<>("Captions", new EnumCodec<>(Captions.class, EnumCodec.EnumStyle.CAMEL_CASE)),
            (s, v) -> s.captions = v, s -> s.captions)
        .documentation("Show all workshop sounds, just alerts or none.").add()
        .build();

    private Captions captions = Captions.OFF;

    public Captions captions() { return captions; }

    public static Captions captions(Ref<EntityStore> player) {
        var options = player.getStore().getComponent(player, type);
        return options == null ? Captions.OFF : options.captions;
    }

    public static void captions(Ref<EntityStore> player, Captions mode) {
        player.getStore().ensureAndGetComponent(player, type).captions = mode;
    }

    @Override public WorkshopPreferences clone() {
        var copy = new WorkshopPreferences();
        copy.captions = captions;
        return copy;
    }
}
