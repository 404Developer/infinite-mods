package com.hytaleinfinite.circuitry.companion;

import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.MountedByComponent;
import com.hypixel.hytale.builtin.mounts.MountedComponent;
import com.hypixel.hytale.builtin.mounts.NPCMountComponent;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.Dirty;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentModel;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.systems.RoleChangeSystem;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;

/** Growth is opt-in for native young animals. Only a paid flying hatchling gets mount rights. */
public final class Growth implements Component<EntityStore> {
    public static final String BIRD = "Pterodactyl";
    public static final int SECONDS = 1_200;
    private static final Set<String> YOUNG = Set.of("Bison_Calf", "Boar_Piglet", "Camel_Calf", "Chicken_Chick",
        "Chicken_Desert_Chick", "Cow_Calf", "Goat_Kid", "Horse_Foal", "Mouflon_Lamb", "Pig_Piglet", "Pig_Wild_Piglet",
        "Ram_Lamb", "Sheep_Lamb", "Skrill_Chick", "Turkey_Chick", "Warthog_Piglet");
    public static final BuilderCodec<Growth> CODEC = BuilderCodec.builder(Growth.class, Growth::new)
        .append(new KeyedCodec<>("Keeper", Codec.UUID_STRING), (c, v) -> c.keeper = v, c -> c.keeper).add()
        .append(new KeyedCodec<>("Young", Codec.STRING), (c, v) -> c.young = v, c -> c.young).add()
        .append(new KeyedCodec<>("Seconds", Codec.DOUBLE), (c, v) -> c.seconds = Double.isFinite(v) ? Math.clamp(v, 0, SECONDS) : 0,
            c -> c.seconds).add()
        .append(new KeyedCodec<>("Paused", Codec.BOOLEAN), (c, v) -> c.paused = v, c -> c.paused).add()
        .append(new KeyedCodec<>("Mature", Codec.BOOLEAN), (c, v) -> c.mature = v, c -> c.mature).add()
        .afterDecode(c -> c.mature &= c.seconds >= SECONDS && BIRD.equals(c.young)).build();
    private static ComponentType<EntityStore, Growth> type;
    private UUID keeper;
    private String young = "";
    private double seconds;
    private boolean paused, mature, queued, mounted;
    private float check;

    static void setup(JavaPlugin plugin) {
        type = plugin.getEntityStoreRegistry().registerComponent(Growth.class, "CircuitryGrowth", CODEC);
    }

    static void start(JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new Aging());
    }

    public static ComponentType<EntityStore, Growth> type() { return type; }

    @Nullable public static Growth of(Ref<EntityStore> target) {
        return type != null && target.isValid() ? target.getStore().getComponent(target, type) : null;
    }

    public boolean companion() { return BIRD.equals(young) && keeper != null; }
    public boolean paused() { return paused; }
    public boolean mature() { return mature; }
    public double seconds() { return seconds; }
    public boolean owned(UUID id) { return id != null && id.equals(keeper); }
    boolean matches(String role) { return young.equals(role); }
    static boolean livestock(String role) {
        return role != null && YOUNG.contains(role.startsWith("Tamed_") ? role.substring(6) : role);
    }

    private static Growth create(Ref<EntityStore> ref, String role, UUID owner) {
        var state = new Growth();
        state.young = role;
        state.keeper = owner;
        ref.getStore().addComponent(ref, type, state);
        return state;
    }

    static void hatch(Ref<EntityStore> ref, UUID owner) {
        create(ref, BIRD, owner);
        resize(ref, .45f);
        save(ref);
    }

    static Growth tend(Ref<EntityStore> ref, String role, UUID owner, boolean feed) {
        var state = of(ref);
        if (state == null) state = create(ref, role, owner);
        if (feed) state.seconds = Math.min(SECONDS, state.seconds + Math.ceil((SECONDS - state.seconds) / 10));
        else state.paused = !state.paused;
        save(ref);
        return state;
    }

    // The native NPC may already have a saved snapshot, even on its very first tick.
    private static void save(Ref<EntityStore> ref) {
        var dirty = ref.getStore().getComponent(ref, Dirty.getComponentType());
        if (dirty != null) dirty.forceMarkDirty();
    }

    private static void resize(Ref<EntityStore> ref, float scale) {
        var asset = ModelAsset.getAssetMap().getAsset(BIRD);
        var store = ref.getStore();
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        if (asset == null || npc == null) return;
        var model = Model.createScaledModel(asset, scale);
        npc.setInitialModelScale(scale);
        store.putComponent(ref, ModelComponent.getComponentType(), new ModelComponent(model));
        store.putComponent(ref, PersistentModel.getComponentType(), new PersistentModel(model.toReference()));
    }

    static boolean available(Ref<EntityStore> ref, NPCComponent npc) {
        if (!ref.isValid() || npc == null || npc.isReserved() || npc.isDespawning() || npc.getRole() == null
                || npc.getRole().isRoleChangeRequested()) return false;
        var store = ref.getStore();
        return store.getComponent(ref, DeathComponent.getComponentType()) == null && (MountPlugin.getInstance() == null
            || store.getComponent(ref, NPCMountComponent.getComponentType()) == null
                && store.getComponent(ref, MountedByComponent.getComponentType()) == null
                && store.getComponent(ref, MountedComponent.getComponentType()) == null);
    }

    /** Check the entire future body, including cells across another chunk or claim. */
    static boolean clear(World w, Vector3d feet, @Nullable Ref<EntityStore> self, UUID owner, String action,
                         boolean consult, boolean livestock) {
        if (!feet.isFinite() || feet.y < 0 || feet.y >= 512) return false;
        double half = livestock ? 1.25 : .8;
        var low = new Vector3d(feet).sub(half, 0, half);
        var high = new Vector3d(feet).add(half, livestock ? 3 : 2.1, half);
        for (int x = (int) Math.floor(low.x); x < high.x; x++) {
            for (int z = (int) Math.floor(low.z); z < high.z; z++) {
                for (int y = (int) Math.floor(low.y + .001); y < high.y; y++) {
                    var block = Blocks.type(w, x, y, z);
                    if (block != BlockType.EMPTY || Fluids.level(w, x, y, z) != 0
                            || self == null && !BlockMotion.clear(w, BlockPos.pack(x, y, z))) return false;
                    if (consult && MachinePermissions.registered() && MachinePermissions.check(
                            new MachinePermissions.Contact(w, owner, x, y, z, Direction.DOWN, MachinePermissions.Kind.USE,
                                action, block, ItemStack.EMPTY, self == null ? BIRD : "Grow")) == MachinePermissions.Decision.DENY)
                        return false;
                }
            }
        }
        for (var ref : Creatures.touching(w, low, high)) if (!ref.equals(self)) return false;
        return true;
    }

    private void finish(Ref<EntityStore> ref, World w) {
        queued = false;
        if (!ref.isValid() || ref.getStore() != w.getEntityStore().getStore() || of(ref) != this || keeper == null
                || mature || paused || seconds < SECONDS || w.getWorldConfig().isAllNPCFrozen()) return;
        var store = ref.getStore();
        var npc = store.getComponent(ref, NPCComponent.getComponentType());
        var body = store.getComponent(ref, TransformComponent.getComponentType());
        boolean animal = livestock(young);
        if (!available(ref, npc) || !matches(npc.getRoleName()) || body == null || !animal && !BIRD.equals(young)) return;
        var feet = new Vector3d(body.getPosition());
        if (!clear(w, feet, ref, keeper, GildedBlossom.ID, true, animal) || !ref.isValid() || of(ref) != this
                || paused || w.getWorldConfig().isAllNPCFrozen() || store.getComponent(ref, NPCComponent.getComponentType()) != npc
                || !available(ref, npc) || !matches(npc.getRoleName())
                || store.getComponent(ref, TransformComponent.getComponentType()) != body || !feet.equals(body.getPosition())
                || !clear(w, feet, ref, keeper, GildedBlossom.ID, false, animal)) return;
        if (animal) {
            String adult = young.substring(0, young.lastIndexOf('_'));
            var plugin = NPCPlugin.get();
            if (plugin == null || !plugin.hasRoleName(adult)) return;
            RoleChangeSystem.requestRoleChange(ref, npc.getRole(), plugin.getIndex(adult), false, store);
        } else {
            resize(ref, 1f);
            mature = true;
            save(ref);
        }
    }

    private static final class Aging extends EntityTickingSystem<EntityStore> {
        @Override public Query<EntityStore> getQuery() { return Query.and(type, NPCComponent.getComponentType()); }
        @Override public boolean isParallel(int size, int tasks) { return false; }
        @Override public void tick(float dt, int i, @Nonnull ArchetypeChunk<EntityStore> chunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commands) {
            var age = chunk.getComponent(i, type);
            var npc = chunk.getComponent(i, NPCComponent.getComponentType());
            var w = store.getExternalData().getWorld();
            if (age == null || age.keeper == null || age.queued || npc == null || npc.getRole() == null || w.getWorldConfig().isAllNPCFrozen()) return;
            var ref = chunk.getReferenceTo(i);
            if (age.mature) {
                if (!"Empty_Role".equals(npc.getRoleName())) age.mounted = false;
                else if (!age.mounted) age.mounted = GildedBlossom.flight(w, ref, age);
                return;
            }
            if (!age.matches(npc.getRoleName())) {
                if (!npc.getRole().isRoleChangeRequested()) {
                    commands.removeComponent(ref, type);
                    save(ref);
                }
                return;
            }
            if (!age.paused && age.seconds < SECONDS && dt > 0 && Float.isFinite(dt)) {
                age.seconds = Math.min(SECONDS, age.seconds + dt);
                var dirty = chunk.getComponent(i, Dirty.getComponentType());
                if (dirty != null && !dirty.isDirty()) dirty.markDirty();
            }
            if ((age.check -= dt) > 0) return;
            age.check = 1;
            if (!age.paused && age.seconds >= SECONDS) {
                age.queued = true;
                w.execute(() -> age.finish(ref, w));
            }
        }
    }

    @Override public Growth clone() {
        var copy = new Growth();
        copy.keeper = keeper;
        copy.young = young;
        copy.seconds = seconds;
        copy.paused = paused;
        copy.mature = mature;
        return copy;
    }
}
