package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.EnergyStorage;

/** "SelfTestStorage": takes energy as fast as it comes; gives it out again, or only uses it. */
public final class TestStorage implements Component<ChunkStore>, EnergyStorage {
    private static final BuilderCodec<TestStorage> CODEC = BuilderCodec.builder(TestStorage.class, TestStorage::new)
        .append(new KeyedCodec<>("Capacity", Codec.LONG), (s, v) -> s.capacity = v, s -> s.capacity)
        .add()
        .append(new KeyedCodec<>("Gives", Codec.BOOLEAN), (s, v) -> s.gives = v, s -> s.gives)
        .add()
        .append(new KeyedCodec<>("Energy", Codec.LONG), (s, v) -> s.energy = v, s -> s.energy)
        .add()
        .build();

    static ComponentType<ChunkStore, TestStorage> type;

    long energy;
    private long capacity;
    private boolean gives;

    static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(TestStorage.class, "SelfTestStorage", CODEC);
        EnergyLookup.registerComponent(type);
    }

    @Override
    public long insert(long amount, boolean simulate) {
        long taken = Math.max(0, Math.min(amount, capacity - energy));
        energy += simulate ? 0 : taken;
        return taken;
    }

    @Override
    public long extract(long amount, boolean simulate) {
        long given = Math.max(0, Math.min(amount, energy));
        energy -= simulate ? 0 : given;
        return given;
    }

    @Override
    public long getAmount() {
        return energy;
    }

    @Override
    public long getCapacity() {
        return capacity;
    }

    @Override
    public boolean canExtract() {
        return gives;
    }

    @Override
    public Component<ChunkStore> clone() {
        TestStorage copy = new TestStorage();
        copy.capacity = capacity;
        copy.gives = gives;
        copy.energy = energy;
        return copy;
    }
}
