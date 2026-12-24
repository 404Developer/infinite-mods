package com.hytaleinfinite.kinetic.building;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.glue.IdleStock;
import com.hytaleinfinite.kinetic.motion.GantryDisplays;
import java.util.List;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A reusable frame holding exactly one plain building block. Its shape and collision stay fixed. */
public final class Cladding implements Component<ChunkStore> {
    static final List<String> FRAMES = List.of("Kinetic_Cladding_Block", "Kinetic_Cladding_Step",
        "Kinetic_Cladding_Panel", "Kinetic_Cladding_Bars");
    static final String ID = "KineticCladding";
    public static final BuilderCodec<Cladding> CODEC = BuilderCodec.builder(Cladding.class, Cladding::new)
        .documentation("The material held inside a cladding frame.")
        .append(new KeyedCodec<>("Material", Codec.STRING), (c, value) -> c.material = value, c -> c.material)
        .documentation("One plain building block, or empty for a bare frame.").add().build();
    private static ComponentType<ChunkStore, Cladding> type;
    private String material = "";
    private boolean busy;

    public static boolean frame(String id) { return FRAMES.contains(id); }
    public String material() { return material; }
    public boolean busy() { return busy; }

    public static boolean accepts(String frame, String material) {
        if (!frame(frame) || material == null || material.isEmpty()) return false;
        var base = com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap().getAsset(frame);
        return base != null && base.getBlockForState(CladdingFinishes.state(material)) != null;
    }

    public static void setup(JavaPlugin plugin) {
        type = plugin.getChunkStoreRegistry().registerComponent(Cladding.class, ID, CODEC);
        plugin.getCodecRegistry(Interaction.CODEC).register(ID, CladdingUse.class, CladdingUse.CODEC);
        var stock = new IdleStock<>(type) {
            @Override protected boolean idle(World world, long pos, Cladding frame) {
                return !frame.busy && frame.material.isEmpty();
            }
        };
        FRAMES.forEach(stock::register);
        for (String frame : FRAMES) BlockMotion.registerFitting(frame, Cladding::capture);
    }

    public static void start(JavaPlugin plugin) {
        CladdingFinishes.start();
        plugin.getChunkStoreRegistry().registerSystem(new ScatterOnBreak<>(type, Cladding::contents, true) {});
    }

    public List<ItemStack> contents() {
        return material.isEmpty() ? List.of() : List.of(new ItemStack(material));
    }

    @Nullable
    public static Cladding at(World world, long pos) {
        return BlockEntities.get(type, world, x(pos), y(pos), z(pos));
    }

    @Nullable private static BlockMotion.Settings capture(World world, long pos) {
        var frame = at(world, pos);
        if (frame == null || frame.busy) return null;
        var saved = frame.material;
        return (where, target) -> {
            var moved = at(where, target);
            if (moved == null) return false;
            moved.material = saved;
            BlockEntities.markChanged(where, x(target), y(target), z(target));
            return true;
        };
    }

    private static void give(World world, long pos, ItemContainer hand, short slot, ItemStack block) {
        var add = hand.addItemStackToSlot(slot, block);
        if (!add.succeeded() || !ItemStack.isEmpty(add.getRemainder()))
            DroppedItems.drop(world, x(pos) + .5, y(pos) + .5, z(pos) + .5, block);
    }

    /** Take payment only after confirming the state exists. Recheck the exact component after inventory callbacks. */
    @Nullable
    public static String use(World world, long pos, boolean crouch, ItemContainer hand, short slot) {
        if (!world.isInThread() || slot < 0 || slot >= hand.getCapacity()
                || GantryDisplays.hidden(world, pos) || Bearings.swinging(world, pos)
                || !world.getGameplayConfig().getWorldConfig().isBlockPlacementAllowed()) return null;
        var frame = at(world, pos);
        var base = Blocks.withoutState(Blocks.type(world, x(pos), y(pos), z(pos)));
        if (frame == null || frame.busy || base == null || !frame(base.getId())) return null;
        var held = hand.getItemStack(slot);
        frame.busy = true;
        try {
            if (!frame.material.isEmpty()) {
                if (!crouch || !ItemStack.isEmpty(held)) return "Crouch with an empty hand to recover the finish";
                var paid = new ItemStack(frame.material);
                if (!Blocks.setState(world, x(pos), y(pos), z(pos), Blocks.DEFAULT_STATE)
                        || at(world, pos) != frame) return null;
                frame.material = "";
                BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
                give(world, pos, hand, slot, paid);
                return "Finish removed";
            }
            if (crouch || ItemStack.isEmpty(held)) return "Hold a full building block";
            var one = held.withQuantity(1);
            var state = CladdingFinishes.state(one.getItemId());
            if (!one.equals(new ItemStack(one.getItemId())) || base.getBlockForState(state) == null)
                return "Use a plain building block with a wall texture";
            if (!hand.removeItemStackFromSlot(slot, held, 1, true, true).succeeded()) return null;
            if (at(world, pos) != frame || !Blocks.setState(world, x(pos), y(pos), z(pos), state) || at(world, pos) != frame) {
                give(world, pos, hand, slot, one);
                return null;
            }
            frame.material = one.getItemId();
            BlockEntities.markChanged(world, x(pos), y(pos), z(pos));
            return "Finish fitted";
        } finally {
            frame.busy = false;
        }
    }

    @Override public Cladding clone() {
        var copy = new Cladding();
        copy.material = material;
        return copy;
    }
}
