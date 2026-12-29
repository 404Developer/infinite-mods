package com.hytaleinfinite.lattice;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Vector3d;

/** One non-persistent prop per nearby rack, with one model attachment per
 * cartridge. Replacing a cell image only updates the model if its lamp changes. */
final class RackLights {
    private final List<Device> racks=new ArrayList<>();
    private final Set<Device> visible=new HashSet<>();

    void index(Iterable<Device> devices) {
        racks.clear();
        for (var d:devices) if (d.rack()) racks.add(d);
    }

    void show(World world,List<Vector3d> eyes) {
        if (racks.isEmpty() && visible.isEmpty()) return;
        var keep=new HashSet<Device>();
        if (!eyes.isEmpty()) for (var d:racks) {
            double x=BlockPos.x(d.pos)+.5,y=BlockPos.y(d.pos)+.5,z=BlockPos.z(d.pos)+.5;
            for (var eye:eyes) if (eye.distanceSquared(x,y,z)<=24*24) {
                keep.add(d);
                break;
            }
        }
        for (var it=visible.iterator();it.hasNext();) {
            var d=it.next();
            if (keep.contains(d)) continue;
            d.panel.remove();
            d.panel=null;
            it.remove();
        }
        for (var d:keep) {
            if (visible.add(d)) d.panel=new Panel(d.cells().getCapacity());
            d.panel.update(world,d);
        }
    }

    static final class Panel {
        private final ItemStack[] last;
        private final String[] lights;
        private Ref<EntityStore> entity;
        private Direction facing;
        private boolean powered;

        Panel(int n) { last=new ItemStack[n]; lights=new String[n]; }

        private void remove() {
            if (entity!=null && entity.isValid()) entity.getStore().removeEntity(entity,RemoveReason.REMOVE);
            entity=null;
        }

        String displayed(int slot) {
            if (entity==null || !entity.isValid()) return "";
            var actual=entity.getStore().getComponent(entity,ModelComponent.getComponentType());
            if (actual==null) return "";
            var model=actual.getModel();
            var ids=model.getRandomAttachmentIds();
            return ids!=null && model.getAttachments().length==ids.size() ? ids.getOrDefault("Bay"+slot,"") : "";
        }

        void update(World world,Device d) {
            int x=BlockPos.x(d.pos),y=BlockPos.y(d.pos),z=BlockPos.z(d.pos);
            var face=Direction.SOUTH.toWorld(Blocks.rotation(world,x,y,z));
            if (face!=facing) {
                remove();
                facing=face;
            }
            boolean on=d.online();
            boolean dirty=entity==null || !entity.isValid();
            var cells=d.cells();
            for (short i=0;i<last.length;i++) {
                var image=cells.read(i);
                if (image==last[i] && powered==on) continue;
                last[i]=image;
                String state=null;
                if (!ItemStack.isEmpty(image)) {
                    var data=on ? Cell.read(image) : null;
                    state=data==null ? "Off" : data.lamp();
                }
                if (!java.util.Objects.equals(lights[i],state)) {
                    lights[i]=state;
                    dirty=true;
                }
            }
            powered=on;
            if (!dirty) return;
            var parts=new HashMap<String,String>();
            for (int i=0;i<lights.length;i++) if (lights[i]!=null) parts.put("Bay"+i,lights[i]);
            if (parts.isEmpty()) { remove(); return; }
            String id="Lattice_Bays_"+d.kind;
            var asset=ModelAsset.getAssetMap().getAsset(id);
            if (asset==null || !id.equals(asset.getId())) return;
            var model=Model.createScaledModel(asset,1,Map.copyOf(parts));
            if (entity==null || !entity.isValid()) {
                float yaw=(float)Math.atan2(face.dx,face.dz);
                entity=IndicatorProp.spawn(world,model,new Vector3d(x+.5,y,z+.5),yaw);
            } else entity.getStore().putComponent(entity,ModelComponent.getComponentType(),new ModelComponent(model));
        }
    }
}
