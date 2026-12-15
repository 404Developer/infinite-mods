package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.ItemArmorSlot;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Fluids;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** The air supply travels with the helmet. The instrument readout is private to its wearer. */
public final class Headgear {
    public static final int CAPACITY = 900;
    public static final short HEAD = (short) ItemArmorSlot.Head.getValue();
    private static final String AIR = "KineticAirSeconds";

    private Headgear() {}

    static ItemStack describe(ItemStack stack, Message text) {
        var item = stack.getItem();
        var details = Message.join(text, Message.raw("\n"), item.getDescriptionTranslationMessage());
        return stack.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(item.getTranslationMessage(), details));
    }

    public static int air(@Nullable ItemStack helmet) {
        if (ItemStack.isEmpty(helmet) || !WorkshopKit.HELMET.equals(helmet.getItemId())) {
            return 0;
        }
        Integer value = helmet.getFromMetadataOrNull(AIR, Codec.INTEGER);
        return value == null ? 0 : Math.clamp(value, 0, CAPACITY);
    }

    private static Message meter(int seconds) {
        return Message.translation("kinetic.workshop.air").param("minutes", seconds / 60).param("seconds", seconds % 60);
    }

    public static ItemStack charged(ItemStack helmet, int seconds) {
        int value = Math.clamp(seconds, 0, CAPACITY);
        return describe(helmet.withMetadata(AIR, Codec.INTEGER, value), meter(value));
    }

    static boolean fill(WorkshopUse.Hand hand, Vector3i at) {
        var reading = read(hand.world(), at);
        int before = air(hand.item());
        if (before == CAPACITY) {
            return hand.fail("fullAir");
        }
        if (reading == null || reading.status() != KineticNetworks.Status.RUNNING || reading.rpm() == 0) {
            hand.player().sendMessage(meter(before));
            return hand.fail("turn");
        }
        int next = Math.min(CAPACITY, before + Math.clamp(Math.round(Math.abs(reading.rpm()) * 4), 30, 300));
        if (!hand.replace(charged(hand.item(), next))) {
            return false;
        }
        hand.player().sendMessage(meter(next));
        hand.feedback(at, "Air_Fill", "Air", 1);
        return true;
    }

    public record Reading(long position, float rpm, float used, float capacity, int size, KineticNetworks.Status status) {}

    @Nullable
    public static Reading read(World world, @Nullable Vector3i at) {
        if (at == null || KineticBlock.of(Blocks.type(world, at.x, at.y, at.z)) == null) {
            return null;
        }
        long pos = Blocks.origin(world, at.x, at.y, at.z);
        var node = KineticNetworks.of(world).node(BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        if (node == null) {
            return null;
        }
        var network = node.network();
        return new Reading(pos, node.speed(), network.stress(), network.capacity(), network.size(), network.status());
    }

    static void tick(World world, Ref<EntityStore> ref, PlayerRef player, WorkshopKit.Session session) {
        var store = ref.getStore();
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
        ItemStack hat = armor == null || armor.getInventory().getCapacity() <= HEAD ? null : armor.getInventory().getItemStack(HEAD);
        String id = ItemStack.isEmpty(hat) || hat.getMaxDurability() > 0 && hat.isBroken() ? "" : hat.getItemId();
        if (WorkshopKit.GOGGLES.equals(id)) {
            survey(world, ref, player, session, hat);
        } else {
            session.reading = null;
        }
        if (WorkshopKit.HELMET.equals(id) && session.nextBreath <= world.getTick()) {
            int rate = Math.max(1, world.getTps());
            // Preserve one-second spacing even when the sample interval doesn't divide the tick rate.
            session.nextBreath = (session.nextBreath + rate > world.getTick() ? session.nextBreath : world.getTick()) + rate;
            breathe(world, ref, player, armor.getInventory(), hat);
        }
    }

    private static void survey(World world, Ref<EntityStore> ref, PlayerRef player, WorkshopKit.Session session, ItemStack hat) {
        var reading = read(world, WorkshopAim.find(world, ref, 8));
        if (reading == null) {
            session.reading = null;
            return;
        }
        if (world.getTick() < session.nextReading || reading.equals(session.reading)) {
            return;
        }
        session.nextReading = world.getTick() + Math.max(1, world.getTps());
        session.reading = reading;
        String status = switch (reading.status()) {
            case RUNNING -> "running";
            case IDLE -> "idle";
            case OVERSTRESSED -> "overload";
            case JAMMED -> "jam";
            case TOO_FAST -> "fast";
            case TOO_LARGE -> "large";
        };
        var title = Message.translation("kinetic.workshop.speed").param("rpm", Format.number(reading.rpm()))
            .param("state", Message.translation("kinetic.workshop." + status));
        var body = Message.translation("kinetic.workshop.load").param("used", Format.number(reading.used()))
            .param("available", Format.number(reading.capacity())).param("size", reading.size());
        NotificationUtil.sendNotification(player.getPacketHandler(), title, body, hat.toPacket());
    }

    /** Refill native oxygen only in water, only when short, and after paying for the breath. */
    private static void breathe(World world, Ref<EntityStore> ref, PlayerRef player, ItemContainer armor, ItemStack helmet) {
        int remaining = air(helmet);
        if (remaining <= 0 || ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode() == GameMode.Creative) {
            return;
        }
        var eye = BlockHit.eye(ref.getStore(), ref);
        if (eye == null || !eye.isFinite()) {
            return;
        }
        int x = (int) Math.floor(eye.x), y = (int) Math.floor(eye.y), z = (int) Math.floor(eye.z);
        var fluid = Fluids.fluid(world, x, y, z);
        if (!Fluids.isWater(fluid) || !Fluids.isSource(fluid) && eye.y - y >= Fluids.level(world, x, y, z) / 8.0) {
            return;
        }
        var stats = ref.getStore().getComponent(ref, EntityStatMap.getComponentType());
        int oxygen = DefaultEntityStatTypes.getOxygen();
        var level = stats == null ? null : stats.get(oxygen);
        if (level == null || !(level.get() < level.getMax())) {
            return;
        }
        remaining--;
        if (!WorkshopKit.replace(armor, HEAD, helmet, charged(helmet, remaining))) {
            return;
        }
        stats.maximizeStatValue(oxygen);
        if (remaining == 0 || remaining == 10 || remaining == 60 || remaining % 300 == 0) {
            player.sendMessage(remaining == 0 ? Message.translation("kinetic.workshop.emptyAir") : meter(remaining));
        }
        if (remaining % 3 == 0) {
            WorkshopKit.particles(world, "Air", eye.add(0, .2, 0));
        }
    }
}
