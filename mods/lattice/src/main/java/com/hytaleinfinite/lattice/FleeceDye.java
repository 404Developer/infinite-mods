package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAttachment;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Direction;
import java.util.Arrays;
import org.joml.Vector3i;

/** Keep the dye on the animal. Its role and the harvesting mods own the
 * Fleece/Wool flag, harvest timer and persisted model reference. */
public final class FleeceDye implements Component<EntityStore> {
    private static final String FOLDER="NPC/Infinite/Lattice/Fleece/";
    private static final String COAT=FOLDER+"Lamb.blockymodel";
    private static final BuilderCodec<FleeceDye> CODEC=BuilderCodec.builder(FleeceDye.class,FleeceDye::new)
        .append(new KeyedCodec<>("Colour",Codec.INTEGER),(d,v)->d.colour=Math.clamp(v,1,16),d->d.colour).add().build();
    private static ComponentType<EntityStore,FleeceDye> type;
    private int colour=1;
    private Model seen;

    private FleeceDye() {}
    private FleeceDye(int colour,Model model) { this.colour=colour; seen=model; }
    @Override public FleeceDye clone() { return new FleeceDye(colour,null); }

    static void setup(JavaPlugin plugin) {
        var registry=plugin.getEntityStoreRegistry();
        type=registry.registerComponent(FleeceDye.class,"LatticeFleeceDye",CODEC);
        registry.registerSystem(new Restore());
    }

    private static boolean sheep(NPCComponent npc,Model model) {
        if (npc==null || model==null || npc.getRoleName()==null) return false;
        return switch(npc.getRoleName()) {
            case "Sheep","Tamed_Sheep" -> "Sheep".equals(model.getModelAssetId());
            case "Sheep_Lamb","Tamed_Sheep_Lamb" -> "Lamb".equals(model.getModelAssetId());
            default -> false;
        };
    }

    static boolean apply(World world,PoweredTools.Use hand,ToolRay hit,String round,boolean cannon) {
        var ref=hit.body();
        if (!ref.isValid() || Paint.dye(round)==null) return false;
        var point=hit.end();
        var at=new Vector3i((int)Math.floor(point.x),(int)Math.floor(point.y),(int)Math.floor(point.z));
        if (!PoweredTools.allowed(world,hand,at,Direction.DOWN,MachinePermissions.Kind.USE,round) || !ref.isValid()) return false;
        var store=ref.getStore();
        if (store.getComponent(ref,DeathComponent.getComponentType())!=null
                || store.getComponent(ref,Invulnerable.getComponentType())!=null) return false;
        var npc=store.getComponent(ref,NPCComponent.getComponentType());
        // Cannon fire can splash other living targets harmlessly. The
        // applicator needs an actual coat. ATTACK and PvP precede this call.
        if (npc==null) return cannon && store.getComponent(ref,Player.getComponentType())!=null
                && !Creatures.isCreative(store,ref);
        var visual=store.getComponent(ref,ModelComponent.getComponentType());
        if (visual==null || npc.isDespawning() || npc.isReserved()
                || npc.getRole()==null || npc.getRole().isRoleChangeRequested()) return false;
        if (!sheep(npc,visual.getModel())) return cannon;
        var before=visual.getModel();
        var previous=store.getComponent(ref,type);
        int tint=Math.max(1,Paint.colour(round)); // White and Solvent restore the native coat.
        if (!cannon && ((previous==null ? 1 : previous.colour)==tint || shorn(before))) return false;
        var after=tinted(before,tint);
        if (after==null) return false;
        if (tint!=1) store.putComponent(ref,type,new FleeceDye(tint,after));
        else if (previous!=null) store.removeComponent(ref,type);
        if (before!=after) store.putComponent(ref,ModelComponent.getComponentType(),new ModelComponent(after));
        return true;
    }

    private static boolean shorn(Model model) {
        var ids=model.getRandomAttachmentIds();
        return "Sheep".equals(model.getModelAssetId()) && (ids==null || !ids.containsKey("Fleece"));
    }

    // Return null if a different mod owns the coat. A bare animal stays bare
    // until the native role puts the attachment back.
    private static Model tinted(Model model,int colour) {
        if (shorn(model)) return model;
        var parts=model.getAttachments();
        if (parts==null) parts=new ModelAttachment[0];
        String texture=FOLDER+Paint.shell(colour)+".png";
        boolean lamb="Lamb".equals(model.getModelAssetId());
        ModelAttachment wool=null;
        if (!lamb) {
            var asset=ModelAsset.getAssetMap().getAsset("Sheep");
            if (asset==null || asset.getRandomAttachmentSets()==null
                    || !"Wool".equals(model.getRandomAttachmentIds().get("Fleece"))) return null;
            var fleece=asset.getRandomAttachmentSets().get("Fleece");
            if (fleece==null || (wool=fleece.get("Wool"))==null) return null;
        }
        String shape=lamb ? COAT : wool.getModel();
        int index=0;
        while (index<parts.length && !shape.equals(parts[index].getModel())) index++;
        ModelAttachment[] next;
        if (index==parts.length) {
            if (!lamb) return null;
            if (colour==1) return model;
            next=Arrays.copyOf(parts,parts.length+1);
        } else {
            String current=parts[index].getTexture();
            if (current==null || !current.startsWith(FOLDER) && (lamb || !current.equals(wool.getTexture()))) return null;
            if (lamb && colour==1) {
                next=Arrays.copyOf(parts,parts.length-1);
                System.arraycopy(parts,index+1,next,index,next.length-index);
                return model.withAttachments(next,model.getConditionalAttachmentIds());
            }
            if ((colour==1 ? wool.getTexture() : texture).equals(current)) return model;
            next=parts.clone();
        }
        next[index]=colour==1 ? wool : new ModelAttachment(shape,texture,null,null,lamb ? 1 : wool.getWeight());
        return model.withAttachments(next,model.getConditionalAttachmentIds());
    }

    /** A role can rebuild the model on loading, growing up, shearing or regrowth. */
    private static final class Restore extends EntityTickingSystem<EntityStore> {
        private final Query<EntityStore> dyed=Query.and(type,ModelComponent.getComponentType(),NPCComponent.getComponentType());
        @Override public Query<EntityStore> getQuery() { return dyed; }

        @Override public void tick(float dt,int i,ArchetypeChunk<EntityStore> chunk,Store<EntityStore> store,
                                   CommandBuffer<EntityStore> commands) {
            var dye=chunk.getComponent(i,type);
            var before=chunk.getComponent(i,ModelComponent.getComponentType()).getModel();
            if (dye.seen==before || !sheep(chunk.getComponent(i,NPCComponent.getComponentType()),before)) return;
            dye.seen=before;
            var after=tinted(before,dye.colour);
            if (after==null || before==after) return;
            var ref=chunk.getReferenceTo(i);
            commands.run(s->{
                if (!ref.isValid() || s.getComponent(ref,type)!=dye) return;
                var visual=s.getComponent(ref,ModelComponent.getComponentType());
                if (visual!=null && visual.getModel()==before)
                    s.putComponent(ref,ModelComponent.getComponentType(),new ModelComponent(after));
            });
        }
    }
}
