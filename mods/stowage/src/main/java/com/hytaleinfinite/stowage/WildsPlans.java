package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.item.Containers;
import java.util.Arrays;
import java.util.Objects;

/** Templates contain packing-list samples and protected indices only. Never restore stock, IDs or fittings. */
final class WildsPlans implements Component<EntityStore> {
    static final int COUNT = 4;
    static ComponentType<EntityStore, WildsPlans> type;
    static final BuilderCodec<WildsPlans> CODEC = BuilderCodec.builder(WildsPlans.class, WildsPlans::new)
        .append(new KeyedCodec<>("Plans", new ArrayCodec<>(Plan.CODEC, n -> {
            if (n > COUNT) throw new IllegalArgumentException("Excess pack plans");
            return new Plan[n];
        })), (p, v) -> {
            for (var plan : v) if (plan != null && plan.valid()) p.plans[plan.index] = plan;
        }, p -> Arrays.stream(p.plans).filter(Objects::nonNull).toArray(Plan[]::new)).add()
        .build();

    private static final class Plan {
        static final BuilderCodec<Plan> CODEC = BuilderCodec.builder(Plan.class, Plan::new)
            .append(new KeyedCodec<>("Slot", Codec.INTEGER), (p,v) -> p.index = v, p -> p.index).add()
            .append(new KeyedCodec<>("Name", Codec.STRING), (p,v) -> p.label = v, p -> p.label).add()
            .append(new KeyedCodec<>("Samples", SimpleItemContainer.CODEC), (p,v) -> p.samples = v, p -> p.samples).add()
            .append(new KeyedCodec<>("Protected", Codec.STRING), (p,v) -> p.guards = v, p -> p.guards).add()
            .build();
        private int index = -1;
        private String label, guards;
        private SimpleItemContainer samples;

        boolean valid() {
            return index >= 0 && index < COUNT && name(label) && guards != null && guards.matches("[01]{1,120}")
                && samples != null && samples.getCapacity() == 9 && Containers.stacks(samples).stream().allMatch(Cargo::stackCandidate);
        }
    }

    private final Plan[] plans = new Plan[COUNT];

    @Override public WildsPlans clone() {
        var copy = new WildsPlans();
        System.arraycopy(plans, 0, copy.plans, 0, COUNT);
        return copy;
    }

    static WildsPlans of(PlayerRef player, boolean save) {
        var ref = player.getReference();
        return save ? ref.getStore().ensureAndGetComponent(ref, type) : ref.getStore().getComponent(ref, type);
    }

    private static boolean name(String label) {
        return label != null && !label.isBlank() && label.length() <= 20 && label.equals(label.strip())
            && label.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT);
    }

    String label(int slot) { return plans[slot] == null ? "" : plans[slot].label; }

    boolean save(int slot, String name, Pack bag) {
        if (!name(name)) return false;
        var p = new Plan();
        p.index = slot;
        p.label = name;
        p.samples = new SimpleItemContainer((short) 9);
        Containers.copy(bag.targets(), p.samples);
        var bits = new StringBuilder();
        for (int i = 0; i < bag.items().getCapacity(); i++) bits.append(bag.protectedSlot(i) ? '1' : '0');
        p.guards = bits.toString();
        if (!p.valid()) return false;
        plans[slot] = p;
        return true;
    }

    boolean apply(int slot, Pack bag) {
        var p = plans[slot];
        if (p == null || !p.valid() || p.guards.lastIndexOf('1') >= bag.items().getCapacity()) return false;
        for (short i = 0; i < 9; i++) {
            var sample = p.samples.getItemStack(i);
            bag.targets().setItemStackForSlot(i, ItemStack.isEmpty(sample) ? ItemStack.EMPTY : sample, false);
        }
        for (int i = 0; i < bag.items().getCapacity(); i++) {
            boolean guarded = i < p.guards.length() && p.guards.charAt(i) == '1';
            if (bag.protectedSlot(i) != guarded) bag.protect(i);
        }
        return true;
    }
}
