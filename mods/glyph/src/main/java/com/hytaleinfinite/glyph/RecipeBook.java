package com.hytaleinfinite.glyph;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.transaction.SlotTransaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.*;

/** Character discoveries are independent of the player's permission to craft. */
public final class RecipeBook implements Component<EntityStore> {
    static final BuilderCodec<RecipeBook> CODEC=BuilderCodec.builder(RecipeBook.class,RecipeBook::new)
        .append(new KeyedCodec<>("Found",Codec.STRING_ARRAY),(b,v)->Collections.addAll(b.found,v),
            b->b.found.toArray(String[]::new)).add()
        .append(new KeyedCodec<>("Alerts",Codec.BOOLEAN),(b,v)->b.alerts=v,b->b.alerts).add().build();
    static ComponentType<EntityStore,RecipeBook> type;
    private final Set<String> found=new LinkedHashSet<>();
    private final Set<String> received=new HashSet<>();
    private boolean dirty=true;
    boolean alerts=true;

    @Override public RecipeBook clone() {
        var copy=new RecipeBook();
        copy.found.addAll(found);
        copy.received.addAll(received);
        copy.alerts=alerts;
        return copy;
    }

    static void setup(JavaPlugin plugin) {
        var registry=plugin.getEntityStoreRegistry();
        type=registry.registerComponent(RecipeBook.class,"GlyphRecipes",CODEC);
        registry.registerSystem(new Changed());
        WorldTicks.register(RecipeBook::tick);
    }

    boolean knows(RecipeCard card) { return found.contains(card.key()); }

    // Check just once after a batch of transactions. Keep direct pickups even
    // when the picked-up stack was spent or placed before the next world tick.
    private static final class Changed extends EntityEventSystem<EntityStore,InventoryChangeEvent> {
        Changed() {super(InventoryChangeEvent.class);}
        @Override public Query<EntityStore> getQuery() {return PlayerRef.getComponentType();}
        @Override public void handle(int index,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer,InventoryChangeEvent event) {
            var book=store.getComponent(chunk.getReferenceTo(index),type);
            if (book==null) return;
            book.dirty=true;
            if (event.getTransaction() instanceof SlotTransaction move && move.succeeded())
                RecipeCard.carried(book.received,move.getSlotAfter());
        }
    }

    private static void tick(World world) {
        var store=world.getEntityStore().getStore();
        for (var player:world.getPlayerRefs()) {
            var ref=player.getReference();
            if (ref==null || !ref.isValid() || ref.getStore()!=store) continue;
            var book=store.ensureAndGetComponent(ref,type);
            if (book.dirty) book.check(player,ref,store);
        }
    }

    void check(PlayerRef player,Ref<EntityStore> ref,Store<EntityStore> store) {
        var inventory=InventoryComponent.getCombined(store,ref,InventoryComponent.EVERYTHING);
        if (inventory==null) return;
        for (short i=0;i<inventory.getCapacity();i++) RecipeCard.carried(received,inventory.getItemStack(i));
        var fresh=new ArrayList<RecipeCard>();
        for (var card:RecipeCard.all()) {
            if (!knows(card) && (card.discover().test(received) || card.bench() && received.contains(card.output()))) {
                found.add(card.key());
                fresh.add(card);
            }
        }
        received.clear();
        dirty=false;
        if (fresh.isEmpty() || !alerts) return;
        var first=fresh.getFirst();
        String caption=fresh.size()==1?first.title():fresh.size()+" new recipes";
        try {
            NotificationUtil.sendNotification(player.getPacketHandler(),Message.raw("Glyph  /  "+caption),
                Message.raw("Open your notebook with /glyph recipes"),new ItemStack(first.output()).toPacket());
        } catch (RuntimeException e) {
            System.getLogger(RecipeBook.class.getName()).log(System.Logger.Level.WARNING,"Could not display recipe notice",e);
        }
    }
}
