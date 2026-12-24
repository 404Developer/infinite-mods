package com.hytaleinfinite.circuitry.suit;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import javax.annotation.Nullable;

/** A helmet may fill an unlit player light, never replace a torch or another plugin's light. */
final class Headlamp {
    private static final ColorLight LIGHT = lampColor();
    private ColorLight beam;
    private DynamicLight source;
    private ColorLight prior;
    private boolean added;

    private static ColorLight lampColor() {
        var beam = new ColorLight();
        beam.radius = 10;
        beam.red = 10;
        beam.green = 14;
        beam.blue = 15;
        return beam;
    }

    void tick(Ref<EntityStore> ref, @Nullable ItemStack helmet, boolean nightVision) {
        var store = ref.getStore();
        if (!nightVision && SuitMode.of(helmet) != SuitMode.LAMP) {
            stop(ref, store);
            return;
        }
        var light = store.getComponent(ref, DynamicLight.getComponentType());
        if (!owns(light)) {
            source = null;
            if (light != null && light.getColorLight().radius != 0) {
                return;
            }
        }
        if (source == null) {
            // Equipment changes may also have caused the game to set its own light.
            light = store.getComponent(ref, DynamicLight.getComponentType());
            if (light != null && light.getColorLight().radius != 0) {
                return;
            }
            added = light == null;
            if (added) {
                light = new DynamicLight();
                store.putComponent(ref, DynamicLight.getComponentType(), light);
            }
            source = light;
            prior = light.getColorLight();
            beam = new ColorLight(LIGHT);
            light.setColorLight(beam);
        }
    }

    private boolean owns(DynamicLight light) {
        return source != null && source == light && light.getColorLight() == beam && LIGHT.equals(beam);
    }

    void stop(Ref<EntityStore> ref, ComponentAccessor<EntityStore> entities) {
        if (source != null && owns(entities.getComponent(ref, DynamicLight.getComponentType()))) {
            source.setColorLight(prior);
            if (added && entities == ref.getStore()) {
                ref.getStore().removeComponent(ref, DynamicLight.getComponentType());
            }
        }
        added = false;
        beam = null;
        source = null;
        prior = null;
    }
}
