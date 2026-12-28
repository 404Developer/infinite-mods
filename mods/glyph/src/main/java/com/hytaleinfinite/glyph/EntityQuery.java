package com.hytaleinfinite.glyph;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.hypixel.hytale.builtin.mounts.MountPlugin;
import com.hypixel.hytale.builtin.mounts.vehicle.BoatComponent;
import com.hypixel.hytale.builtin.mounts.vehicle.MinecartComponent;
import com.hypixel.hytale.builtin.tagset.TagSetPlugin;
import com.hypixel.hytale.builtin.tagset.config.NPCGroup;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.DisplayNameComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

/** A snapshot on the world thread. Only public entity fields enter the Lua result. */
final class EntityQuery {
    private EntityQuery() {}

    private record Hit(double rank,Ref<EntityStore> ref,String kind,String type,String role,String label,Set<String> tags) {
        String details(World world,Store<EntityStore> store) {
            var entry=new JsonObject();
            entry.addProperty("name",type);
            entry.addProperty("displayName",label);
            entry.addProperty("id",kind);
            entry.addProperty("role",role);
            var p=store.getComponent(ref,TransformComponent.getComponentType()).getPosition();
            var coords=new JsonArray();
            coords.add(p.x()); coords.add(p.y()); coords.add(p.z());
            entry.add("Pos",coords);
            var groups=new JsonObject();
            for (String id:tags) groups.addProperty(id,true);
            entry.add("tags",groups);
            if (tags.contains("hytale:living")) {
                var stats=store.getComponent(ref,EntityStatMap.getComponentType());
                var health=stats==null?null:stats.get(DefaultEntityStatTypes.getHealth());
                if (health!=null && Float.isFinite(health.get()) && Float.isFinite(health.getMax())) {
                    entry.addProperty("health",health.get());
                    entry.addProperty("maxHealth",health.getMax());
                }
            }
            entry.addProperty("dimension",world.getName());
            return Details.entity(entry,world,ref);
        }
    }

    private static String id(String name) {
        return "hytale:"+name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_./-]","_");
    }

    private static Set<String> groups(int role) {
        var result=new TreeSet<>(Set.of("hytale:living","hytale:npcs"));
        if (TagSetPlugin.get()==null) return result;
        var lookup=TagSetPlugin.get(NPCGroup.class);
        var map=NPCGroup.getAssetMap();
        if (lookup!=null && map!=null) for (String name:map.getAssetMap().keySet()) {
            var group=lookup.getSet(map.getIndex(name));
            if (group!=null && group.contains(role)) result.add(id(name));
        }
        return result;
    }

    private static String label(Store<EntityStore> store,Ref<EntityStore> ref,NPCComponent mob,String fallback) {
        var plate=store.getComponent(ref,Nameplate.getComponentType());
        if (plate!=null && plate.getText()!=null && !plate.getText().isBlank()) return plate.getText();
        var display=store.getComponent(ref,DisplayNameComponent.getComponentType());
        if (display!=null) {
            String name=ItemLabels.plain(display.getDisplayName(),256);
            if (!name.isBlank()) return name;
        }
        if (mob!=null && mob.getRole()!=null) {
            String key=mob.getRole().getNameTranslationKey();
            String name=key==null?null:I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE,key);
            if (name!=null && !name.isBlank()) return name;
        }
        return fallback.replace('_',' ');
    }

    // Only ordinary numbers and serialized details can leave the world owning the entity.
    private record Row(double rank,String json,int bytes) {}
    private static final String TOO_MANY="Too many results, narrow the entity selector";

    static CompletableFuture<String[]> find(World here,Directives.Reader access,UUID actor,String selector,
                                             long pos,ComputerMetrics metrics) {
        EntitySelector query;
        try { query=new EntitySelector(selector,pos); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("Invalid entity selector: "+e.getMessage()); }
        var local=scan(here,access,actor,query);
        if (query.local() || query.sort.equals("arbitrary") && local.size()==query.limit)
            return CompletableFuture.completedFuture(merge(query,local));
        var peers=new ArrayList<CompletableFuture<List<Row>>>();
        for (World peer:Universe.get().getWorlds().values()) {
            if (peer==here || !peer.isAlive()) continue;
            try {
                peers.add(CompletableFuture.supplyAsync(()->{
                    long start=System.nanoTime();
                    try {
                        if (!peer.isAlive() || Universe.get().getWorld(peer.getName())!=peer)
                            throw new IllegalArgumentException("World unavailable");
                        return scan(peer,access,actor,query);
                    } finally {
                        metrics.add(ComputerMetrics.Metric.SERVER_TASKS,System.nanoTime()-start);
                    }
                },peer));
            } catch (RejectedExecutionException e) {
                throw new IllegalArgumentException("World unavailable");
            }
        }
        if (peers.isEmpty()) return CompletableFuture.completedFuture(merge(query,local));
        return CompletableFuture.allOf(peers.toArray(CompletableFuture[]::new)).thenApply(done->{
            for (var part:peers) local.addAll(part.join());
            return merge(query,local);
        }).exceptionally(error->new String[]{"ERR",error.getCause() instanceof IllegalArgumentException e
            ?e.getMessage():"World unavailable"});
    }

    private static List<Row> scan(World world,Directives.Reader access,UUID actor,EntitySelector query) {
        var store=world.getEntityStore().getStore();
        var refs=new ArrayList<Ref<EntityStore>>();
        boolean vehicles=MountPlugin.getInstance()!=null;
        Query<EntityStore> types=PlayerRef.getComponentType();
        if (!query.players) {
            types=Query.or(types,NPCComponent.getComponentType(),ItemComponent.getComponentType(),
                Projectile.getComponentType(),ProjectileComponent.getComponentType());
            if (vehicles) types=Query.or(types,BoatComponent.getComponentType(),MinecartComponent.getComponentType());
        }
        // Leave ECS iteration before calling any external claim integrations.
        store.forEachChunk(types,(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++) refs.add(chunk.getReferenceTo(i));
        });
        var hits=new ArrayList<Hit>();
        var groupCache=new HashMap<Integer,Set<String>>();
        for (var ref:refs) {
            if (!ref.isValid()) continue;
            var body=store.getComponent(ref,TransformComponent.getComponentType());
            if (body==null) continue;
            var p=body.getPosition();
            var rotation=body.getRotation();
            double distance=p.distanceSquared(query.origin);
            if (!query.matchesPosition(distance,Math.toDegrees(rotation.pitch()),Math.toDegrees(rotation.yaw()))) continue;
            if (query.low!=null && !Creatures.isIn(store,ref,query.low,query.high)) continue;
            var player=store.getComponent(ref,PlayerRef.getComponentType());
            if (query.players && player==null) continue;
            if (query.username!=null && !query.username.equalsIgnoreCase(player.getUsername())) continue;
            if (query.self && !player.getUuid().equals(actor)) continue;
            if (query.uuid!=null) {
                var uid=store.getComponent(ref,UUIDComponent.getComponentType());
                if (!query.uuid.equals(player!=null?player.getUuid():uid==null?null:uid.getUuid())) continue;
            }
            if (!access.visible(world,(int)Math.floor(p.x()),(int)Math.floor(p.y()),(int)Math.floor(p.z())))
                continue;
            var mob=store.getComponent(ref,NPCComponent.getComponentType());
            var item=store.getComponent(ref,ItemComponent.getComponentType());
            String kind,type,role,name,mode="";
            Set<String> tags;
            if (player!=null) {
                kind="player";
                type="hytale:player";
                role=name=player.getUsername();
                tags=Set.of("hytale:living","hytale:players");
                var state=store.getComponent(ref,Player.getComponentType());
                if (state!=null && state.getGameMode()!=null) mode=state.getGameMode().name().toLowerCase(Locale.ROOT);
            } else if (mob!=null) {
                if (mob.isDespawning()) continue;
                kind="npc";
                role=Objects.requireNonNullElse(mob.getRoleName(),"NPC");
                type=id(role);
                name=label(store,ref,mob,role);
                tags=groupCache.computeIfAbsent(mob.getRoleIndex(),EntityQuery::groups);
            } else if (item!=null) {
                var stack=item.getItemStack();
                if (ItemStack.isEmpty(stack)) continue;
                kind="item";
                type="hytale:item";
                role=stack.getItemId();
                name=ItemLabels.plain(stack.getDisplayName(),256);
                if (name.isBlank()) name=role;
                tags=Set.of("hytale:items");
            } else if (vehicles && (store.getComponent(ref,BoatComponent.getComponentType())!=null ||
                    store.getComponent(ref,MinecartComponent.getComponentType())!=null)) {
                kind=store.getComponent(ref,BoatComponent.getComponentType())!=null?"boat":"minecart";
                type=id(kind);
                role=kind.equals("boat")?"Boat":"Minecart";
                name=label(store,ref,null,role);
                tags=Set.of("hytale:vehicles");
            } else {
                var projectile=store.getComponent(ref,ProjectileComponent.getComponentType());
                kind="projectile";
                role=projectile==null?"Projectile":Objects.requireNonNullElse(projectile.getProjectileAssetName(),"Projectile");
                type=id(role);
                name=label(store,ref,null,role);
                tags=Set.of("hytale:projectiles");
            }
            if (!query.matches(kind,type,role,name,mode,tags)) continue;
            // Independent random ranks let a global random limit sample individuals uniformly
            // even when one world has many more entities than another.
            double rank=switch (query.sort) {
                case "random" -> ThreadLocalRandom.current().nextDouble();
                case "furthest" -> -distance;
                default -> distance;
            };
            hits.add(new Hit(rank,ref,kind,type,role,name,tags));
            if (query.sort.equals("arbitrary") && hits.size()==query.limit) break;
        }
        if (!query.sort.equals("arbitrary") && hits.size()>query.limit)
            hits.sort(Comparator.comparingDouble(Hit::rank));
        var rows=new ArrayList<Row>();
        int remaining=Wire.BYTES-4;
        for (int i=0;i<Math.min(query.limit,hits.size());i++) {
            var hit=hits.get(i);
            String json=hit.details(world,store);
            int bytes=json.getBytes(StandardCharsets.UTF_8).length;
            remaining-=bytes+(i==0?0:1);
            if (remaining<0) throw new IllegalArgumentException(TOO_MANY);
            rows.add(new Row(hit.rank,json,bytes));
        }
        return rows;
    }

    private static String[] merge(EntitySelector query,List<Row> rows) {
        if (!query.sort.equals("arbitrary")) rows.sort(Comparator.comparingDouble(Row::rank));
        var out=new StringBuilder("[");
        int remaining=Wire.BYTES-4;
        for (int i=0;i<Math.min(query.limit,rows.size());i++) {
            var row=rows.get(i);
            remaining-=row.bytes+(i==0?0:1);
            if (remaining<0) throw new IllegalArgumentException(TOO_MANY);
            if (i>0) out.append(',');
            out.append(row.json);
        }
        return Machine.result(out.append(']').toString());
    }
}
