package com.hytaleinfinite.kinetic.workshop;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.windows.ContainerBlockWindow;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/** A grip extends the ordinary chest window only while the same reachable inventory is present. */
final class GripChest extends ContainerBlockWindow {
    private final WorkshopUse.Hand hand;
    private final Vector3i at;
    private final ItemContainerBlock chest;

    private GripChest(WorkshopUse.Hand hand, Vector3i at, BlockType block, ItemContainerBlock chest, int reach) {
        super(hand.world().getChunkStore(), at.x, at.y, at.z,
            Blocks.rotation(hand.world(), at.x, at.y, at.z).index(), block, chest.getItemContainer());
        this.hand = hand;
        this.at = new Vector3i(at);
        this.chest = chest;
        setMaxDistance(reach);
    }

    static boolean ordinary(BlockType block) {
        return block != null && block.getInteractions() != null
            && "Open_Container".equals(block.getInteractions().get(InteractionType.Use));
    }

    private static boolean ready(ItemContainerBlock box) {
        return box != null && (box.getDroplist() == null || box.getDroplist().isBlank()) && box.getItemContainer() != null;
    }

    static boolean open(WorkshopUse.Hand hand, Ref<EntityStore> actor, Vector3i at, BlockType block) {
        var world = hand.world();
        var store = actor.getStore();
        var body = store.getComponent(actor, Player.getComponentType());
        var chest = BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, at.x, at.y, at.z);
        var id = hand.player().getUuid();
        var session = WorkshopKit.session(store, actor);
        if (session.chest != null || body.getPageManager().getCustomPage() != null || !ordinary(Blocks.withoutState(block))
                || !ready(chest) || chest.getWindows().containsKey(id)) return false;
        var window = new GripChest(hand, at, block, chest, ExtensionGrip.reach(actor));
        if (!body.getPageManager().setPageWithWindows(actor, store, Page.Bench, true, window)) return false;
        session.chest = window;
        chest.getWindows().put(id, window);
        window.registerCloseEvent(event -> chest.getWindows().remove(id, window));
        return true;
    }

    /** Window validation alone can be delayed until the next player inventory action. */
    boolean current() {
        var actor = hand.player().getReference();
        if (actor != null && actor.isValid() && actor.getStore() == hand.world().getEntityStore().getStore()) {
            var store = actor.getStore();
            var body = store.getComponent(actor, Player.getComponentType());
            if (body != null && body.getWindowManager().getWindow(getId()) == this) {
                if (validate(actor, store)) return true;
                body.getWindowManager().closeWindow(actor, getId(), store);
            }
        }
        chest.getWindows().remove(hand.player().getUuid(), this);
        return false;
    }

    @Override public boolean validate(@Nonnull Ref<EntityStore> actor, @Nonnull ComponentAccessor<EntityStore> store) {
        if (!actor.equals(hand.player().getReference()) || !hand.holding() || !super.validate(actor, store)) return false;
        var world = hand.world();
        return at.equals(WorkshopAim.find(world, actor, ExtensionGrip.reach(actor)))
            && ordinary(Blocks.type(world, at.x, at.y, at.z))
            && chest == BlockModule.getComponent(ItemContainerBlock.getComponentType(), world, at.x, at.y, at.z)
            && ready(chest) && chest.getItemContainer() == getItemContainer();
    }
}
