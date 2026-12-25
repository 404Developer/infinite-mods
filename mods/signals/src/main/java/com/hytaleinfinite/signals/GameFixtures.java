package com.hytaleinfinite.signals;

import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.map.BlockTypeAssetMap;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.MachineControls;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nullable;

/** The game's own doors, trapdoors and gates open while powered, and its explosives light. */
final class GameFixtures {
    private static final String LIT = "Exploding";
    private static final SignalInputs.Receiver DOOR = new SignalInputs.Filling(GameFixtures::swing);
    private static final SignalInputs.Receiver FUSE = GameFixtures::light;
    private static volatile boolean ready;

    private GameFixtures() {}

    static void setup(JavaPlugin plugin) {
        ready = false;
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BlockType.class,
            (LoadedAssetsEvent<String, BlockType, BlockTypeAssetMap<String, BlockType>> event) -> {
                if (ready) register();
            });
    }

    /** Once every mod has registered its own machines. A door with a receiver of its own keeps it. */
    static void register() {
        ready = true;
        for (var type : BlockType.getAssetMap().getAssetMap().values()) {
            if (type.isState() || type.getBlockEntity() != null || SignalInputs.receiver(type) != null) continue;
            if (MachineControls.ordinaryDoor(type)) {
                SignalInputs.register(type.getId(), DOOR);
                if (hatch(type)) PistonCargo.hinge(type.getId());
            } else if (explosive(type)) SignalInputs.register(type.getId(), FUSE);
        }
        PlainReceivers.forgetKinds();
    }

    /** A trapdoor or a gate, which fills a single cell while shut. The game's doors are all taller. */
    static boolean hatch(@Nullable BlockType type) {
        var base = Blocks.withoutState(type);
        if (base == null || !MachineControls.ordinaryDoor(base)) return false;
        var boxes = BlockBoundingBoxes.getAssetMap().getAsset(base.getHitboxTypeIndex());
        return boxes != null && !boxes.protrudesUnitBox();
    }

    /** Barrels and charges. A trap goes off underfoot, and an exploding mushroom is a plant. */
    private static boolean explosive(BlockType type) {
        int trap = AssetRegistry.getTagIndex("Type=Trap");
        return type.getExplosionConfig() != null && type.getBlockForState(LIT) != null && type.getMaterial() == BlockMaterial.Solid
            && (trap == AssetRegistry.TAG_NOT_FOUND || !type.hasTag(trap));
    }

    /** Only a change of power moves a door. In between, it stays the way a hand leaves it. */
    private static void swing(World world, int x, int y, int z, int previous, int level) {
        boolean open = level > 0;
        String now = Blocks.state(world, x, y, z);
        if (previous > 0 == open || now.startsWith("OpenDoor") == open) return;
        String next = open ? room(world, x, y, z, "OpenDoorOut") || !room(world, x, y, z, "OpenDoorIn") ? "OpenDoorOut" : "OpenDoorIn"
            : now.replace("Open", "Close");
        // It swings over a plate or a wire, but never shuts on something built in the doorway.
        if (!open && !room(world, x, y, z, next) || !Blocks.fitState(world, x, y, z, next)) return;
        int sound = Blocks.type(world, x, y, z).getInteractionSoundEventIndex();
        if (sound > 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x + .5, y + .5, z + .5, world.getEntityStore().getStore());
        }
    }

    /** Whether the door has this state and nothing else stands where it would reach. */
    static boolean room(World world, int x, int y, int z, String state) {
        var next = Blocks.type(world, x, y, z).getBlockForState(state);
        if (next == null) return false;
        long pos = BlockPos.pack(x, y, z);
        for (long space : Blocks.spaces(world, pos, next)) {
            int sx = BlockPos.x(space), sy = BlockPos.y(space), sz = BlockPos.z(space);
            if (Blocks.type(world, sx, sy, sz) != BlockType.EMPTY && Blocks.origin(world, sx, sy, sz) != pos) return false;
        }
        return true;
    }

    private static void light(World world, int x, int y, int z, int previous, int level) {
        if (previous == 0 && level > 0) ignite(world, x, y, z);
    }

    /** Whether an explosive stood here and its fuse now burns. */
    static boolean ignite(World world, int x, int y, int z) {
        var type = Blocks.type(world, x, y, z);
        if (type == null || type.isState() || !explosive(type)) return false;
        // Placed as a new block, as the fuse is part of the lit one's saved data.
        var section = Blocks.section(world, x, y, z);
        return section != null && Blocks.place(world, x, y, z, type.getBlockForState(LIT).getId(), section.getRotation(x, y, z));
    }
}
