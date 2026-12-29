package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.MachineActor;
import com.hytaleinfinite.lattice.Device;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Transfer a single physical item between the world and a cable, including
 * the standalone and mounted Energy Acceptor's two different power ports. */
record LatticeFormTests(SelfTest test,World world,int x,int y,int z) {
    private static final UUID OWNER=new UUID(0x4c415454494345L,0x46L);
    private static final List<String> FORMS=List.of("Interface","Pattern_Provider","Energy_Acceptor");
    private static final short SLOT=(short)UP.ordinal();
    private boolean check(boolean ok,String label) { return test.expect(ok,"Lattice forms • "+label); }
    private Vector3i point(int lane) { return new Vector3i(x+lane*3,y,z); }
    private Device cable(int lane) { return Device.at(world,x+lane*3,y,z+2); }
    private boolean place(Vector3i pos,ItemStack item) {
        return !ItemStack.isEmpty(item) && MachineActor.consult(world,OWNER,"Lattice installer",
            player->PretendPlayer.place(player,item,pos,RotationTuple.NONE));
    }

    void run(boolean resume) {
        if (resume) return;
        for (int i=0;i<FORMS.size();i++) {
            var at=point(i);
            test.place(at.x,y-1,z,"Rock_Stone",UP);
            test.place(at.x,y,z+2,"Lattice_Glass_Cable",UP);
            var stack=new ItemStack("Lattice_"+FORMS.get(i));
            check(place(at,stack),"paid placement "+FORMS.get(i));
        }
        test.later(18,this::mount);
    }

    private void mount() {
        for (int i=0;i<FORMS.size();i++) {
            var at=point(i);
            String kind=FORMS.get(i);
            int charge=i==2 ? 7351 : 0;
            if (charge!=0) {
                var bank=EnergyLookup.find(world,at.x,y,z,UP);
                check(bank!=null && bank.insert(charge,false)==charge,"fill standalone acceptor");
            }
            var item=harvest(at);
            if (!check(!ItemStack.isEmpty(item) && item.getItemId().equals("Lattice_"+kind)
                    && item.getQuantity()==1 && ItemEnergy.get(item)==charge,"recover "+kind+" with "+charge+" E")) continue;
            var host=cable(i);
            host.bays().setItemStackForSlot(SLOT,item,false);
            host.changed();
            if (charge!=0) {
                // The port joins on the next topology pass. The physical
                // fitting in the bay owns the energy from the first tick.
                var installed=host.bays().getItemStack(SLOT);
                check(item.equals(installed) && ItemEnergy.get(installed)==charge,
                    "mounted with exact harvest energy "+ItemEnergy.get(installed));
            }
        }
        test.later(16,this::unmount);
    }

    private void unmount() {
        for (int i=0;i<FORMS.size();i++) {
            var at=point(i);
            String kind=FORMS.get(i);
            var host=cable(i);
            var part=host.part(UP);
            if (!check(part!=null && kind.equals(part.kind()),"block to fitting "+kind)) continue;
            int charge=i==2 ? 7351 : 0;
            var port=EnergyLookup.find(world,at.x,y,z+2,UP);
            // A passive cable and acceptor must retain all energy during the conversion.
            long remaining=ItemEnergy.get(host.bays().getItemStack(SLOT));
            if (charge!=0) check(port!=null && port.getAmount()==remaining && remaining==charge,
                "mounted buffer after idle "+remaining+" E, port "+(port==null?-1:port.getAmount()));
            var item=host.bays().removeItemStackFromSlot(SLOT,1).getOutput();
            host.changed();
            var placed=place(at,item) ? Device.at(world,at.x,y,z) : null;
            check(placed!=null && kind.equals(placed.kind()) && OWNER.equals(placed.builder())
                && host.part(UP)==null && ItemStack.isEmpty(host.bays().getItemStack(SLOT)),
                "fitting to block "+kind);
            if (charge!=0) {
                var restored=EnergyLookup.find(world,at.x,y,z,UP);
                check(restored!=null && restored.getAmount()==remaining && port!=null && !port.canInsert(),
                    "standalone buffer restored without a second live port "+(restored==null?-1:restored.getAmount())+" E, stack "+ItemEnergy.get(item)+" E");
            }
        }
    }

    private ItemStack harvest(Vector3i pos) {
        var type=Blocks.type(world,pos.x,y,z);
        if (type==null || type.getGathering()==null || type.getGathering().getBreaking()==null) return null;
        var drop=type.getGathering().getBreaking();
        var store=world.getEntityStore().getStore();
        BlockHarvestUtils.naturallyRemoveBlock(pos,type,0,drop.getQuantity(),drop.getItemId(),
            drop.getDropListId(),0,Blocks.sectionRef(world,pos.x,y,z),store,world.getChunkStore().getStore());
        var refs=new ArrayList<Ref<EntityStore>>();
        var items=ItemComponent.getComponentType();
        var transforms=TransformComponent.getComponentType();
        store.forEachChunk(Query.and(items,transforms),(chunk,buffer)->{
            for (int i=0;i<chunk.size();i++)
                if (chunk.getComponent(i,transforms).getPosition().equals(pos.x+.5,y,z+.5))
                    refs.add(chunk.getReferenceTo(i));
        });
        var tray=new SimpleItemContainer((short)1);
        return refs.size()==1 && DroppedItems.collect(world,refs.getFirst(),ContainerPort.of(tray))==1
            ? tray.getItemStack((short)0) : null;
    }
}
