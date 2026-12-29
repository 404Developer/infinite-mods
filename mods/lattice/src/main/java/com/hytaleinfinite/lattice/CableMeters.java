package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import java.util.Map;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector3d;

/** A hub and each live sleeve use a centred prop at a physical world position.
 * No attachment extends along a model-local axis toward a disconnected face. */
final class CableMeters {
    private record Lamp(String level,Ref<EntityStore> entity) {}
    static final class Display {
        final Map<String,Lamp> lamps=new HashMap<>();

        int displayed(String location) {
            var lamp=lamps.get(location);
            if (lamp==null || !lamp.entity.isValid()) return -1;
            var actual=lamp.entity.getStore().getComponent(lamp.entity,ModelComponent.getComponentType());
            if (actual==null) return -1;
            var model=actual.getModel();
            var ids=model.getRandomAttachmentIds();
            if (ids==null || model.getAttachments().length!=1 || !lamp.level.equals(ids.get(location))) return -1;
            return Integer.parseInt(lamp.level.substring(1));
        }

        void update(World world,Device d,Map<String,String> pattern) {
            var store=world.getEntityStore().getStore();
            var it=lamps.entrySet().iterator();
            while (it.hasNext()) {
                var entry=it.next();
                var ref=entry.getValue().entity;
                if (ref.isValid() && pattern.containsKey(entry.getKey())) continue;
                if (ref.isValid()) store.removeEntity(ref,RemoveReason.REMOVE);
                it.remove();
            }
            for (var next:pattern.entrySet()) {
                String key=next.getKey(), level=next.getValue();
                var old=lamps.get(key);
                if (old!=null && old.level.equals(level)) continue;
                String id="Lattice_Branches_"+d.width();
                var asset=ModelAsset.getAssetMap().getAsset(id);
                if (asset==null || !id.equals(asset.getId())) continue;
                var model=Model.createScaledModel(asset,1,Map.of(key,level));
                Ref<EntityStore> ref;
                if (old!=null) {
                    ref=old.entity;
                    store.putComponent(ref,ModelComponent.getComponentType(),new ModelComponent(model));
                } else {
                    var at=new Vector3d(BlockPos.x(d.pos)+.5,BlockPos.y(d.pos)+.5,BlockPos.z(d.pos)+.5);
                    if (key.startsWith("Arm")) {
                        var side=Direction.ALL[key.charAt(3)-'0'];
                        // Midpoint between the socket rim + 0.5 and the cap - 0.5.
                        double offset=(d.width()==32 ? 10.5 : 9.5)/32.;
                        at.add(side.dx*offset,side.dy*offset,side.dz*offset);
                    }
                    ref=IndicatorProp.spawn(world,model,at,0);
                }
                if (ref!=null) lamps.put(key,new Lamp(level,ref));
            }
        }
    }

    static Map<String,String> pattern(Device d) {
        var next=new HashMap<String,String>();
        next.put("Hub","N"+d.grid.lamps(d));
        for (var side:Direction.ALL) {
            int load=d.channelLoad(side);
            if (load>=0 && (d.drawnArms & (1<<side.ordinal()))!=0) next.put("Arm"+side.ordinal(),"N"+d.grid.lamps(d,load));
        }
        return Map.copyOf(next);
    }
    private final List<Device> smart=new ArrayList<>();
    private final Set<Device> visible=new HashSet<>();

    void index(Iterable<Device> devices) {
        smart.clear();
        for (var d:devices) if (d.kind.startsWith("Smart_") && d.cable()) smart.add(d);
    }

    void show(World world,List<Vector3d> eyes) {
        if (smart.isEmpty() && visible.isEmpty()) return;
        var keep=new HashSet<Device>();
        if (!eyes.isEmpty()) for (var d:smart) {
            if (!d.online()) continue;
            double x=BlockPos.x(d.pos)+.5,y=BlockPos.y(d.pos)+.5,z=BlockPos.z(d.pos)+.5;
            for (var eye:eyes) if (eye.distanceSquared(x,y,z)<=24*24) {
                keep.add(d);
                break;
            }
        }
        for (var d:visible) if (!keep.contains(d) && d.meter!=null) {
            d.meter.update(world,d,Map.of());
            d.meter=null;
        }
        for (var d:keep) {
            if (d.meter==null) d.meter=new Display();
            d.meter.update(world,d,d.lampPattern);
        }
        visible.clear();
        visible.addAll(keep);
    }
}
