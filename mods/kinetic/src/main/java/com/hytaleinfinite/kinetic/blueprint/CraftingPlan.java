package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import java.util.Base64;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hytaleinfinite.api.item.ItemDisplays;
import com.hytaleinfinite.api.tick.BlockTracker;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.KineticPlugin;
import com.hytaleinfinite.kinetic.handling.Handling;
import com.hytaleinfinite.kinetic.handling.HandlingFilter;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Each physical sheet owns one bookmark. Adjoining sheets share a frame, never an inventory. */
public final class CraftingPlan implements Component<ChunkStore>, RecipeBoard.Site {
    public static final String ID = "Kinetic_Crafting_Plan";
    static ComponentType<ChunkStore, CraftingPlan> type;
    public static final BuilderCodec<CraftingPlan> CODEC = codec();
    private static BuilderCodec<CraftingPlan> codec() {
        var builder = BuilderCodec.builder(CraftingPlan.class, CraftingPlan::new)
            .documentation("A recipe mounted on a workshop surface.")
            .append(new KeyedCodec<>("Recipe", Codec.STRING), (p, id) -> p.recipe = id.length() <= 256 ? id : "",
                p -> p.recipe).documentation("Saved recipe from the crafting catalog.").add();
        for (int i = 0; i < 9; i++) {
            int row = i;
            builder.append(new KeyedCodec<>("Ingredient" + i, HandlingFilter.CODEC),
                (p, v) -> p.rules[row] = v, p -> p.rules[row]).documentation("Optional ingredient restriction.").add();
        }
        return builder.build();
    }

    private final HandlingFilter[] rules = new HandlingFilter[9];

    private String recipe = "";
    private long nextCraft;
    private int revision;

    @Nullable public static CraftingPlan at(World world, int x, int y, int z) {
        return type == null || Blocks.sectionRef(world, x, y, z) == null ? null : BlockEntities.get(type, world, x, y, z);
    }

    @Override @Nonnull public CraftingPlan clone() {
        var copy = new CraftingPlan();
        copy.recipe = recipe;
        System.arraycopy(rules, 0, copy.rules, 0, rules.length);
        copy.nextCraft = nextCraft;
        return copy;
    }

    /** A drafting scroll only needs the bookmark and selectors. Craft cooldown and revision stay local. */
    @Nullable String drawing() {
        if (recipe.isEmpty()) return "";
        if (RecipeBoard.find(recipe) == null) return null;
        var doc = CODEC.encode(this, new ExtraInfo()).asDocument();
        var raw = new RawBsonDocument(doc, new BsonDocumentCodec()).getByteBuffer();
        if (raw.remaining() > 12 * 1024) return null;
        byte[] bytes = new byte[raw.remaining()];
        raw.get(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @Nullable
    static CraftingPlan decodeDrawing(String data) {
        if (data.isEmpty() || data.length() > 16384) return null;
        try {
            var raw = new RawBsonDocument(Base64.getDecoder().decode(data));
            var sheet = CODEC.decode(raw, new ExtraInfo());
            var entry = sheet == null ? null : RecipeBoard.find(sheet.recipe);
            if (entry == null) return null;
            for (int i = 0; i < sheet.rules.length; i++) {
                var rule = sheet.rules[i];
                if (rule != null && (i >= entry.size() || !rule.ready())) return null;
            }
            return sheet;
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static boolean restore(World world, Vector3i pos, String data) {
        var sheet = at(world, pos.x, pos.y, pos.z);
        if (sheet == null || !sheet.recipe.isEmpty()) return false;
        var saved = decodeDrawing(data);
        if (saved == null) return false;
        sheet.recipe = saved.recipe;
        System.arraycopy(saved.rules, 0, sheet.rules, 0, sheet.rules.length);
        sheet.revision++;
        BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        return true;
    }

    public String recipe() { return recipe; }
    @Override public int revision() { return revision; }
    @Override public boolean allowsInput(int row, ItemStack item) {
        return row >= 0 && row < rules.length && (rules[row] == null || rules[row].accepts(item));
    }
    static boolean card(ItemStack held) {
        return !ItemStack.isEmpty(held) && (Handling.FILTER.equals(held.getItemId()) || Handling.ATTRIBUTE.equals(held.getItemId()));
    }
    boolean filtered(int row) { return rules[row] != null; }

    String filter(World world, Vector3i pos, int expected, RecipeBoard entry, int row, ItemStack held) {
        if (entry == null || row < 0 || row >= entry.size() || revision != expected || !selected(world, pos, 0, entry.id())) {
            return "Save the recipe before filtering";
        }
        HandlingFilter rule = null;
        if (rules[row] == null) {
            if (!card(held)) return "Hold a prepared Item Filter or Attribute Filter and use this plan";
            rule = HandlingFilter.read(held);
            if (!rule.ready()) return "Choose a sample or property on the filter first";
        }
        rules[row] = rule;
        revision++;
        BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        if (rule == null) return "Ingredient filter removed";
        String text = rule.describe();
        return text.length() <= 86 ? text : text.substring(0, 85) + "…";
    }
    @Override public long nextCraft() { return nextCraft; }
    @Override public void nextCraft(long tick) { nextCraft = tick; }
    @Override public boolean selected(World world, Vector3i pos, int slot, String id) {
        return slot == 0 && id.equals(recipe) && this == at(world, pos.x, pos.y, pos.z);
    }

    boolean pin(World world, Vector3i pos, int expected, String id) {
        if (expected != revision || this != at(world, pos.x, pos.y, pos.z)
                || !id.isEmpty() && RecipeBoard.find(id) == null) return false;
        if (id.equals(recipe)) return true;
        recipe = id;
        java.util.Arrays.fill(rules, null);
        revision++;
        BlockEntities.markChanged(world, pos.x, pos.y, pos.z);
        return true;
    }

    /** Find the largest complete square containing this sheet. The corner order breaks ties on a larger wall. */
    public int side(World world, Vector3i pos) {
        var turn = Blocks.rotation(world, pos.x, pos.y, pos.z);
        var front = Direction.of(Blocks.rotate(turn, 0, 0, 1));
        var right = Blocks.rotate(turn, 1, 0, 0);
        var up = Blocks.rotate(turn, 0, 1, 0);
        int present = 1 << 12;
        int checked = present;
        for (int n = 3; n >= 2; n--) {
            for (int top = n - 1; top >= 0; top--) {
                corner: for (int left = n - 1; left >= 0; left--) {
                    for (int row = 0; row < n; row++) for (int col = 0; col < n; col++) {
                        int a = col - left, b = top - row;
                        int bit = 1 << (12 + a + b * 5);
                        if ((checked & bit) == 0) {
                            checked |= bit;
                            int x = pos.x + a * right.x + b * up.x;
                            int y = pos.y + a * right.y + b * up.y;
                            int z = pos.z + a * right.z + b * up.z;
                            if (at(world, x, y, z) != null && front == Direction.of(
                                    Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1))) present |= bit;
                        }
                        if ((present & bit) == 0) continue corner;
                    }
                    return n;
                }
            }
        }
        return 1;
    }

    public boolean use(World world, PlayerRef reader, Vector3i pos, boolean edit, boolean bulk) {
        if (!world.isInThread() || this != at(world, pos.x, pos.y, pos.z)) return false;
        var ref = WorkshopKit.live(world, reader);
        if (ref == null || !WorkshopAim.visible(world, ref, pos)) return false;
        var pages = ref.getStore().getComponent(ref, Player.getComponentType()).getPageManager();
        if (pages.getCustomPage() != null) return false;
        var entry = RecipeBoard.find(recipe);
        if (edit || entry == null) {
            pages.openCustomPage(ref, ref.getStore(), new PlanPage(world, reader, pos, this));
        } else {
            reader.sendMessage(Message.raw(entry.craft(world, pos, this, reader, 0, bulk)));
        }
        return true;
    }

    public static final class Use extends BlockInteraction {
        static final BuilderCodec<Use> CODEC = BuilderCodec.builder(Use.class, Use::new, SimpleBlockInteraction.CODEC)
            .documentation("Edit a blank plan or craft its saved output.").build();

        @Override protected boolean interact(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> entities,
                @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i block) {
            var ref = context.getEntity();
            var reader = ref == null ? null : entities.getComponent(ref, PlayerRef.getComponentType());
            var plan = at(world, block.x, block.y, block.z);
            if (reader == null || plan == null) return false;
            boolean edit = card(held) || !ItemStack.isEmpty(held) && WorkshopKit.CLIPBOARD.equals(held.getItemId());
            var pose = entities.getComponent(ref, MovementStatesComponent.getComponentType());
            boolean bulk = pose != null && pose.getMovementStates() != null && pose.getMovementStates().crouching;
            var pos = new Vector3i(block);
            int before = plan.revision;
            world.execute(() -> {
                if (before == plan.revision) plan.use(world, reader, pos, edit, bulk);
            });
            return true;
        }
    }

    static void start(KineticPlugin plugin) {
        var tracker = new BlockTracker(type) {};
        plugin.getChunkStoreRegistry().registerSystem(tracker);
        var displays = new ItemDisplays();
        WorldTicks.register(world -> {
            if (world.getTick() % 6 != 0) return;
            var sheets = tracker.positions(world);
            displays.keep(world, sheets);
            for (long pos : sheets) {
                int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
                var sheet = at(world, x, y, z);
                var entry = sheet == null || sheet.recipe.isEmpty() ? null : RecipeBoard.find(sheet.recipe);
                if (entry == null) {
                    displays.show(world, pos);
                    continue;
                }
                var front = Direction.of(Blocks.rotate(Blocks.rotation(world, x, y, z), 0, 0, 1));
                var point = new Vector3d(x + .5, y + .5, z + .5).add(-.16 * front.dx, -.16 * front.dy, -.16 * front.dz);
                float yaw = front.dy == 0 ? (float) Math.atan2(-front.dx, -front.dz) : 0;
                float pitch = (float) (front.dy * Math.PI / 2);
                displays.show(world, pos, new ItemDisplays.Shown(entry.product().withQuantity(1), point, yaw, pitch, .72f));
            }
        });
    }
}
