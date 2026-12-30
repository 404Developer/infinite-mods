package example.interop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.*;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.event.events.ecs.CraftRecipeEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import java.util.function.BooleanSupplier;

/** Independent progression fixture. Its sole source of points is the add-on's own native post-craft event. */
final class Lessons implements ExperienceProvider {
    static final class Account implements Component<EntityStore> {
        static final BuilderCodec<Account> CODEC = BuilderCodec.builder(Account.class,Account::new)
            .append(new KeyedCodec<>("Points",Codec.INTEGER),(a,n)->a.points=n,a->a.points).add()
            .append(new KeyedCodec<>("Awards",Codec.INTEGER),(a,n)->a.awards=n,a->a.awards).add()
            .build();
        int points, awards;
        boolean exchanging;
        @Override public Account clone() {
            var a = new Account();
            a.points = points;
            a.awards = awards;
            return a;
        }
    }
    private final ComponentType<EntityStore,Account> type;
    Lessons(ComponentType<EntityStore,Account> type) { this.type=type; }

    static final class Veto extends EntityEventSystem<EntityStore,CraftRecipeEvent.Pre> {
        Veto() { super(CraftRecipeEvent.Pre.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, CraftRecipeEvent.Pre event) {
            if (!"Trial_Lens".equals(event.getCraftedRecipe().getPrimaryOutput().getItemId())) return;
            var bar = chunk.getComponent(i, InventoryComponent.Hotbar.getComponentType());
            if (bar == null) return;
            var lock = bar.getInventory().getItemStack((short)8);
            if (!ItemStack.isEmpty(lock) && "Trial_Stopper".equals(lock.getItemId())) event.setCancelled(true);
        }
    }

    final class Award extends EntityEventSystem<EntityStore,CraftRecipeEvent.Post> {
        Award() { super(CraftRecipeEvent.Post.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, ArchetypeChunk<EntityStore> chunk, Store<EntityStore> store,
                                     CommandBuffer<EntityStore> buffer, CraftRecipeEvent.Post event) {
            if (!"Trial_Lens".equals(event.getCraftedRecipe().getPrimaryOutput().getItemId())
                    || event.getQuantity()!=1) return;
            var ref=chunk.getReferenceTo(i);
            var account=buffer.getComponent(ref,type);
            if (account==null) {
                account=new Account();
                buffer.putComponent(ref,type,account);
            }
            if (account.exchanging || account.points>Integer.MAX_VALUE-211) return;
            account.points+=211;
            account.awards++;
        }
    }

    @Override public String name() { return "Trial"; }
    @Override public Liquid liquid() { return new Liquid(name(),7); }
    @Override public int level(int points) { return points<0?-1:points/10; }
    @Override public int threshold(int level) { return level<0 || level>99?-1:level*10; }
    @Override public int points(Ref<EntityStore> actor) {
        if (actor==null || !actor.isValid() || !actor.getStore().getExternalData().getWorld().isInThread()) return -1;
        var player=actor.getStore().getComponent(actor,PlayerRef.getComponentType());
        if (player==null || player.getReference()!=actor) return -1;
        var account=actor.getStore().getComponent(actor,type);
        return account==null?0:account.exchanging?-1:account.points;
    }
    @Override public boolean exchange(Ref<EntityStore> actor,int expected,int after,BooleanSupplier commit) {
        if (expected<0 || after<0 || expected==after || points(actor)!=expected) return false;
        var account=actor.getStore().ensureAndGetComponent(actor,type);
        if (account.exchanging || account.points!=expected) return false;
        boolean paid=false;
        account.exchanging=true;
        account.points=after;
        try {
            paid=commit.getAsBoolean();
            return paid;
        } finally {
            if (!paid) account.points=expected;
            account.exchanging=false;
        }
    }
    @Override public Vessel inspect(ItemStack item) { return null; }
    @Override public ItemStack fill(ItemStack item,int amount) { return null; }
    @Override public Repair mend(ItemStack item,int budget) { return null; }
}
