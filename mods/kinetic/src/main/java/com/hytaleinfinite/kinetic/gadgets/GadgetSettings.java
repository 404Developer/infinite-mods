package com.hytaleinfinite.kinetic.gadgets;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.KineticText;
import org.joml.Vector3i;

/** The dial, brush width and sample travel with the tool. An empty guide sample follows the clicked block. */
record GadgetSettings(String id, int mode, int size, String sample, RotationTuple rotation) {
    private static final String MODE = "GadgetMode", SIZE = "GadgetSize", SAMPLE = "GadgetSample", TURN = "GadgetTurn";
    private static final String[] EARTH = {"tools.raise", "timetable.lower", "tools.level", "tools.resurface"};
    private static final String[] BUILD = {"tools.row", "tools.wall", "tools.floor", "tools.frame", "tools.column", "tools.steps"};

    static boolean known(String id) {
        return Gadgets.TERRAIN.equals(id) || Gadgets.GUIDE.equals(id) || Gadgets.PICKUP.equals(id);
    }

    private static int modes(String id) {
        return Gadgets.GUIDE.equals(id) ? BUILD.length : Gadgets.TERRAIN.equals(id) ? EARTH.length : 1;
    }

    private static int number(ItemStack tool, String key, int fallback, int max) {
        Integer n = tool.getFromMetadataOrNull(key, Codec.INTEGER);
        return n == null || n < 0 || n >= max ? fallback : n;
    }

    static GadgetSettings read(ItemStack tool) {
        String id = tool.getItemId();
        boolean pickup = Gadgets.PICKUP.equals(id);
        String initial = Gadgets.TERRAIN.equals(id) ? "Soil_Dirt" : "";
        try {
            String sample = tool.getFromMetadataOrNull(SAMPLE, Codec.STRING);
            if (sample == null || sample.isEmpty() || sample.length() > 96 || !sample.matches("[A-Za-z0-9_]+")) {
                sample = initial;
            }
            return new GadgetSettings(id, number(tool, MODE, 0, modes(id)), number(tool, SIZE, pickup ? 0 : 1,
                pickup ? 3 : 4), sample, RotationTuple.get(number(tool, TURN, 0, RotationTuple.VALUES.length)));
        } catch (RuntimeException ignored) {
            return new GadgetSettings(id, 0, pickup ? 0 : 1, initial, RotationTuple.NONE);
        }
    }

    int width() { return size * 2 + 1; }
    int radius() { return (size + 1) * 2; }

    private String action() { return Gadgets.GUIDE.equals(id) ? BUILD[mode] : EARTH[mode]; }

    private String dimension() {
        if (Gadgets.GUIDE.equals(id) && mode == 4) return "tools.high";
        if (Gadgets.GUIDE.equals(id) && mode == 5) return "tools.count";
        return "tools.wide";
    }

    String label(KineticText labels) {
        if (Gadgets.PICKUP.equals(id)) return labels.ui("tools.pickup", radius());
        return labels.ui(action()) + " · " + labels.ui(dimension(), width());
    }

    static String name(String id) {
        return id.replace('_', ' ');
    }

    static String name(String id, String language) {
        Item item = Item.getAssetMap().getAsset(id);
        return item == null ? name(id) : Format.name(item, language);
    }

    private static Message key(String id) { return Message.translation("kinetic.customUI." + id); }

    private Message summary() {
        boolean pickup = Gadgets.PICKUP.equals(id);
        var modeLabel = pickup ? key("tools.pickup").param("value", radius())
            : Message.join(key(action()), Message.raw(" · "), key(dimension()).param("value", width()));
        var item = sample.isEmpty() ? null : Item.getAssetMap().getAsset(sample);
        var material = sample.isEmpty() ? key(pickup ? "tools.all" : "tools.match")
            : item == null ? Message.raw(name(sample)) : item.getTranslationMessage();
        return Message.join(modeLabel, Message.raw(" · "), material);
    }

    void adjust(GadgetHand hand, Vector3i at, boolean primary) {
        boolean pickup = Gadgets.PICKUP.equals(id);
        var next = this;
        if (pickup && hand.crouch() && primary) {
            next = new GadgetSettings(id, mode, size, "", RotationTuple.NONE);
        } else if (hand.crouch() && (primary || pickup)) {
            BlockType block = Blocks.withoutState(Blocks.type(hand.world(), at.x, at.y, at.z));
            String material = block == null ? "" : block.getId();
            if (pickup) {
                Item item = Item.getAssetMap().getAsset(material);
                if (item == null || item.isState()) {
                    hand.player().sendMessage(key("tools.filter"));
                    return;
                }
                next = new GadgetSettings(id, mode, size, material.equals(sample) ? "" : material, RotationTuple.NONE);
            } else if (!ToolPlan.material(material, Gadgets.TERRAIN.equals(id))) {
                hand.player().sendMessage(key(Gadgets.TERRAIN.equals(id) ? "tools.soil" : "tools.block"));
                return;
            } else if (Gadgets.GUIDE.equals(id) && material.equals(sample)
                    && rotation.equals(Blocks.rotation(hand.world(), at.x, at.y, at.z))) {
                next = new GadgetSettings(id, mode, size, "", RotationTuple.NONE);
            } else {
                next = new GadgetSettings(id, mode, size, material, Blocks.rotation(hand.world(), at.x, at.y, at.z));
            }
        } else if (!primary || pickup) {
            next = new GadgetSettings(id, mode, (size + 1) % (pickup ? 3 : 4), sample, rotation);
        } else {
            next = new GadgetSettings(id, (mode + 1) % modes(id), size, sample, rotation);
        }
        ItemStack newTool = next.write(hand.tool());
        if (hand.valid() && hand.bar().replaceItemStackInSlot(hand.slot(), hand.tool(), newTool).succeeded()) {
            hand.player().sendMessage(next.summary());
            Gadgets.sound(hand.world(), BlockPos.pack(at.x, at.y, at.z), "Shift");
        }
    }

    private ItemStack write(ItemStack tool) {
        var display = new ItemDisplayMetadata(tool.getItem().getTranslationMessage(),
            Message.join(summary(), Message.raw("\n"), tool.getItem().getDescriptionTranslationMessage()));
        return tool.withMetadata(MODE, Codec.INTEGER, mode).withMetadata(SIZE, Codec.INTEGER, size)
            .withMetadata(SAMPLE, Codec.STRING, sample).withMetadata(TURN, Codec.INTEGER, rotation.index())
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
    }
}
