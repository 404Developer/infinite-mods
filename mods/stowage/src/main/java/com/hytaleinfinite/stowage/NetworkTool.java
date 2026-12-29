package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemMetadataValidation;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.debug.DebugUtils;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.SimpleBlockInteraction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.BlockInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.server.OpenCustomUIInteraction;
import com.hytaleinfinite.api.world.BlockEntities;
import java.util.UUID;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** A mark is a reference to a specific installation in a specific world. It conveys no permission. */
public final class NetworkTool extends BlockInteraction {
    public static final String LINK = "Stowage_Linking_Tool", KEY = "Stowage_Link_Key";
    private static final KeyedCodec<String> MARK = new KeyedCodec<>("StowageSelection", Codec.STRING);
    private static final BuilderCodec<NetworkTool> CODEC = BuilderCodec.builder(NetworkTool.class, NetworkTool::new,
        SimpleBlockInteraction.CODEC).build();

    static boolean reveals(ItemStack held) {
        return !ItemStack.isEmpty(held) && (LINK.equals(held.getItemId()) || KEY.equals(held.getItemId()));
    }
    public static boolean isTool(String id) { return LINK.equals(id) || KEY.equals(id) || NetworkNode.RANGE.equals(id); }
    static void register(JavaPlugin plugin) {
        ItemMetadataValidation.registerCodec(MARK);
        FluidLookup.registerComponent(Cabinet.type);
        OpenCustomUIInteraction.registerBlockEntityCustomPage(plugin, NetworkPage.class, "StowageNetwork", (player, ref) -> {
            if (ref == null || !ref.isValid()) return null;
            var pos = BlockEntities.position(ref, ref.getStore());
            return pos == null ? null : NetworkPage.open(ref.getStore().getExternalData().getWorld(), player, pos);
        });
        plugin.getCodecRegistry(Interaction.CODEC).register("StowageLink", NetworkTool.class, CODEC);
    }

    record Selection(UUID world, long pos, UUID hub, Long corner) {
        Selection corner(Long p) { return new Selection(world, pos, hub, p); }
        ItemStack write(ItemStack item) {
            return item.withMetadata(MARK, "1/" + world + "/" + pos + "/" + hub + (corner == null ? "" : "/" + corner));
        }
        Cabinet resolve(World level) {
            if (!level.isInThread() || !world.equals(level.getWorldConfig().getUuid())) return null;
            var store = Cabinet.at(level, pos);
            return store != null && store.available() && store.hub() && hub.equals(store.id()) ? store : null;
        }
    }

    static ItemStack clear(ItemStack held) { return held.withMetadata(MARK, null); }
    static Selection read(ItemStack held) {
        if (ItemStack.isEmpty(held) || !held.getItemId().equals(LINK) || held.getQuantity() != 1) return null;
        try {
            String text = held.getFromMetadataOrNull(MARK);
            if (text == null || text.length() > 160) return null;
            String[] parts = text.split("/", -1);
            if (!"1".equals(parts[0]) || parts.length < 4 || parts.length > 5) return null;
            return new Selection(UUID.fromString(parts[1]), Long.parseLong(parts[2]), UUID.fromString(parts[3]),
                parts.length == 5 ? Long.valueOf(parts[4]) : null);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    static void highlight(PlayerRef player, long p, boolean hub) {
        var matrix = new Matrix4f().translation(x(p)+.5f, y(p)+.5f, z(p)+.5f).scale(1.035f).get(new float[16]);
        player.getPacketHandler().writeNoCache(new DisplayDebug(DebugShape.Cube, matrix,
            hub ? new Vector3f(1f, .68f, .2f) : new Vector3f(.1f, .95f, .86f), 8f,
            (byte) DebugUtils.FLAG_NO_SOLID, null, 1f, null));
    }

    @Override protected boolean interact(World world, CommandBuffer<EntityStore> buffer, InteractionContext context,
                                         ItemStack held, Vector3i block) {
        var actor = context.getEntity();
        var ref = buffer.getComponent(actor, PlayerRef.getComponentType());
        var player = buffer.getComponent(actor, Player.getComponentType());
        if (player == null || ref == null || ItemStack.isEmpty(held)
                || !LINK.equals(held.getItemId()) && !KEY.equals(held.getItemId())) return false;
        var carry = Carry.of(world, ref);
        if (carry == null || context.getHeldItemContainer() != carry.bar() || context.getHeldItemSlot() != carry.active()
                || !held.equals(carry.hand().get()) || BlockHit.of(world, buffer, actor, block) == null) return false;
        var page = KEY.equals(held.getItemId()) ? SharedPage.open(world, ref, block) : NetworkPage.open(world, ref, block);
        if (page == null) return false;
        player.getPageManager().openCustomPage(actor, buffer.getStore(), page);
        return true;
    }
}
