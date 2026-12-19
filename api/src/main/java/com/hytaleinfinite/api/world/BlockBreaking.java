package com.hytaleinfinite.api.world;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockSoundEvent;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.blocksound.config.BlockSoundSet;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockBreakingDropType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemTool;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemToolSpec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.item.ItemModule;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthModule;
import com.hypixel.hytale.server.core.modules.blockhealth.BlockHealthSection;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/**
 * Blocks broken by machines: how hard each is, cracks that grow as a machine works at one, and
 * the break itself, done as the game does it for a player's tool, so the block drops what it
 * drops then (a chest its contents too), with its own sound and dust. Call on the world's thread.
 */
public final class BlockBreaking {
    /** The hardness of stone, which every other block's is measured against. */
    public static final float STONE = 1.5f;
    /** What {@link #hardness} says of a block nothing can break. */
    public static final float UNBREAKABLE = -1;
    /** How loud a machine's blow at a block is, of the block's own hit sound. */
    public static final float HIT_VOLUME = 0.25f;
    /** The tools whose strength at each kind of block says how hard it is: the iron ones. */
    private static final String[] MEASURES = {"Tool_Pickaxe_Iron", "Tool_Shovel_Iron", "Tool_Hatchet_Iron"};
    /** The strength taken for a kind of block none of those tools works at: as at stone. */
    private static final float UNMEASURED = 0.5f;
    /** A blow far past what breaks anything breakable. */
    private static final float SHATTERING = 1000f;
    private static final String NEVER = "Unbreakable";

    /** Each kind of block's strength of the best of the measures at it. */
    @Nullable
    private static Map<String, Float> strengths;
    /** A tool that breaks any breakable block with one {@link #SHATTERING} blow. */
    @Nullable
    private static ItemTool breaker;

    private BlockBreaking() {}

    /**
     * How hard a block is to break, as a machine sees it: {@link #STONE} for stone, more for
     * tougher blocks, in proportion to how many blows of an iron tool each takes; 0 for blocks that
     * give way at a touch, as plants do; {@link #UNBREAKABLE} for air, fluids and blocks nothing
     * can break.
     */
    public static float hardness(@Nullable BlockType type) {
        if (type == null || type == BlockType.EMPTY || type == BlockType.UNKNOWN || Blocks.reservedPart(type)) {
            return UNBREAKABLE;
        }
        BlockGathering gathering = type.getGathering();
        if (gathering == null) {
            return UNBREAKABLE;
        }
        if (gathering.isSoft()) {
            return 0;
        }
        BlockBreakingDropType breaking = gathering.getBreaking();
        String kind = breaking == null ? null : breaking.getGatherType();
        if (kind == null || kind.equals(NEVER)) {
            return UNBREAKABLE;
        }
        return STONE * UNMEASURED / strengths().getOrDefault(kind, UNMEASURED);
    }

    /** {@link #hardness} of the block at a place. */
    public static float hardness(@Nonnull World world, int x, int y, int z) {
        return hardness(Blocks.type(world, x, y, z));
    }

    /**
     * Cracks a block as far as {@code done} of the way to breaking (0 to 1), as the game shows it
     * for a player's blows: more, if it's cracked less than that; as it is, if more. Cracks heal
     * a few seconds after the last blow, as the game heals them.
     */
    public static void crack(@Nonnull World world, int x, int y, int z, float done) {
        BlockHealthSection health = health(world, x, y, z);
        if (health == null) {
            return;
        }
        int lx = x & ChunkUtil.SIZE_MASK;
        int ly = y & ChunkUtil.SIZE_MASK;
        int lz = z & ChunkUtil.SIZE_MASK;
        float more = health.getHealth(lx, ly, lz) - (1 - Math.clamp(done, 0, 1));
        if (more > 1e-4f) {
            health.damage(lx, ly, lz, more, Instant.now());
        }
    }

    /** Roll the ordinary material drops for a world edit that leaves no block entity to dismantle. */
    public static List<ItemStack> drops(@Nonnull BlockType type, @Nonnull String fallback) {
        var gathering = type.getGathering();
        var breaking = gathering == null ? null : gathering.getBreaking();
        if (breaking == null) return List.of();
        var table = breaking.getDropListId();
        if (table != null && !table.isBlank()) {
            return List.copyOf(ItemModule.get().getRandomItemDrops(table));
        } else {
            var item = breaking.getItemId();
            return List.of(new ItemStack(item == null || item.isBlank() ? fallback : item,
                Math.max(1, breaking.getQuantity())));
        }
    }

    /** Plays a block's hit sound, quieter than a player's blow ({@link #HIT_VOLUME}), at a place. */
    public static void hitSound(@Nonnull World world, @Nullable BlockType type, double x, double y, double z) {
        BlockSoundSet sounds = type == null ? null : BlockSoundSet.getAssetMap().getAsset(type.getBlockSoundSetIndex());
        int sound = sounds == null ? -1 : sounds.getSoundEventIndices().getOrDefault(BlockSoundEvent.Hit, -1);
        if (sound >= 0) {
            SoundUtil.playSoundEvent3d(sound, SoundCategory.SFX, x, y, z, HIT_VOLUME, 1f, world.getEntityStore().getStore());
        }
    }

    /**
     * Breaks a block as a player's tool would: it drops what it drops then, with its sound and
     * dust, and anything it holds. Returns whether it broke; it doesn't, if it's unbreakable or
     * something stopped it.
     */
    public static boolean shatter(@Nonnull World world, int x, int y, int z) {
        if (hardness(world, x, y, z) < 0) {
            return false;
        }
        Ref<ChunkStore> section = Blocks.sectionRef(world, x, y, z);
        if (section == null) {
            return false;
        }
        return BlockHarvestUtils.performBlockDamage(new Vector3i(x, y, z), null, breaker(), SHATTERING, 0, false, section,
            world.getEntityStore().getStore(), world.getChunkStore().getStore());
    }

    @Nullable
    private static BlockHealthSection health(World world, int x, int y, int z) {
        Ref<ChunkStore> section = Blocks.sectionRef(world, x, y, z);
        if (section == null) {
            return null;
        }
        Store<ChunkStore> store = world.getChunkStore().getStore();
        return store.getComponent(section, BlockHealthModule.get().getBlockHealthSectionComponentType());
    }

    /** Accept only a tool with a real, correct gathering spec of sufficient quality. */
    public static boolean effective(@Nullable BlockType material, @Nullable ItemStack held) {
        if (hardness(material) < 0 || ItemStack.isEmpty(held) || held.isBroken() || held.getItem() == null) return false;
        var breaking = material.getGathering().getBreaking();
        var tool = held.getItem().getTool();
        if (breaking == null || breaking.getGatherType() == null || tool == null || tool.getSpecs() == null) return false;
        for (var spec : tool.getSpecs()) {
            if (!spec.isIncorrect() && spec.getPower() > 0 && spec.getQuality() >= breaking.getQuality()
                    && breaking.getGatherType().equals(spec.getGatherType())) return true;
        }
        return false;
    }

    /** In the absence of an effective tool, allow only a material the bare hand can gather. */
    public static boolean canPunch(@Nullable BlockType material, @Nullable ItemStack held) {
        if (hardness(material) < 0) return false;
        if (!ItemStack.isEmpty(held)) {
            var item = held.getItem();
            if (item == null || held.isBroken() || item.getBuilderTool() != null) return false;
            // Never bypass an explicit incorrect or under-tier tool spec with a fallback hit.
            var tool = item.getTool();
            var breaking = material.getGathering().getBreaking();
            if (tool != null && tool.getSpecs() != null && breaking != null && breaking.getGatherType() != null) {
                for (var spec : tool.getSpecs()) {
                    if (breaking.getGatherType().equals(spec.getGatherType())) return effective(material, held);
                }
            }
        }
        var gathering = material.getGathering();
        if (gathering.isSoft()) return true;
        var breaking = gathering.getBreaking();
        if (breaking == null || breaking.getGatherType() == null) return false;
        var spec = ItemToolSpec.getAssetMap().getAsset(breaking.getGatherType());
        return spec != null && !spec.isIncorrect() && spec.getQuality() >= breaking.getQuality()
            && spec.getPower() > 0 && Float.isFinite(spec.getPower());
    }

    /** A single hit with the supplied tool. Only charge wear if the block changed or lost health. */
    public static boolean strike(World world, int x, int y, int z, ItemStack held) {
        return strike(world, x, y, z, held, null);
    }

    /** Attach remote tool strikes to the actual player so world rules, protection listeners and drops agree. */
    public static boolean strike(World world, int x, int y, int z, ItemStack held, @Nullable Ref<EntityStore> player) {
        return strike(world, x, y, z, held, player, 1f);
    }

    public static boolean punch(World world, int x, int y, int z, ItemStack held, float swings) {
        return strike(world, x, y, z, held, null, swings);
    }

    private static boolean strike(World world, int x, int y, int z, ItemStack held, @Nullable Ref<EntityStore> player,
                                  float swings) {
        if (!world.isInThread() || !Float.isFinite(swings) || swings <= 0) return false;
        var before = Blocks.type(world, x, y, z);
        if (player == null ? !canPunch(before, held) : !effective(before, held)) return false;
        var section = Blocks.sectionRef(world, x, y, z);
        if (section == null) return false;
        var health = health(world, x, y, z);
        int lx = x & ChunkUtil.SIZE_MASK, ly = y & ChunkUtil.SIZE_MASK, lz = z & ChunkUtil.SIZE_MASK;
        float start = health == null ? 1 : health.getHealth(lx, ly, lz);
        if (player == null) {
            // Keep the actual item in the machine and its permission event. Only apply a valid gathering profile.
            ItemStack item = effective(before, held) ? held : null;
            BlockHarvestUtils.performBlockDamage(new Vector3i(x, y, z), item, item == null ? null : item.getItem().getTool(), swings, 0, false, section,
                world.getEntityStore().getStore(), world.getChunkStore().getStore());
        } else {
            var rules = world.getGameplayConfig().getWorldConfig();
            if (!player.isValid() || player.getStore() != world.getEntityStore().getStore()
                || !rules.isBlockGatheringAllowed() || !rules.isBlockBreakingAllowed(before)) return false;
            BlockHarvestUtils.performBlockDamage(player, player, new Vector3i(x, y, z), held, held.getItem().getTool(),
                null, false, 1f, 0, false, section, player.getStore(), world.getChunkStore().getStore());
        }
        if (Blocks.type(world, x, y, z) != before) return true;
        var after = health(world, x, y, z);
        return after != null && after.getHealth(lx, ly, lz) < start;
    }

    private static synchronized Map<String, Float> strengths() {
        if (strengths == null) {
            Map<String, Float> best = new HashMap<>();
            for (String id : MEASURES) {
                Item item = Item.getAssetMap().getAsset(id);
                ItemTool tool = item == null ? null : item.getTool();
                if (tool == null || tool.getSpecs() == null) {
                    continue;
                }
                for (ItemToolSpec spec : tool.getSpecs()) {
                    if (spec.getGatherType() != null && !spec.isIncorrect() && spec.getPower() > 0) {
                        best.merge(spec.getGatherType(), spec.getPower(), Math::max);
                    }
                }
            }
            strengths = Map.copyOf(best);
        }
        return strengths;
    }

    private static synchronized ItemTool breaker() {
        if (breaker == null) {
            TreeSet<String> kinds = new TreeSet<>();
            for (BlockType type : BlockType.getAssetMap().getAssetMap().values()) {
                BlockGathering gathering = type.getGathering();
                BlockBreakingDropType breaking = gathering == null ? null : gathering.getBreaking();
                if (breaking != null && breaking.getGatherType() != null && !breaking.getGatherType().equals(NEVER)) {
                    kinds.add(breaking.getGatherType());
                }
            }
            List<ItemToolSpec> specs = new ArrayList<>();
            for (String kind : kinds) {
                specs.add(new ItemToolSpec(kind, 1f, Integer.MAX_VALUE));
            }
            breaker = new ItemTool(specs.toArray(new ItemToolSpec[0]), 1f, new ItemTool.DurabilityLossBlockTypes[0]);
        }
        return breaker;
    }
}
