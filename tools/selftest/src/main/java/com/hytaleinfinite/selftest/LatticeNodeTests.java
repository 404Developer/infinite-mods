package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.Power;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Load detached components using the same codec Hytale binds to the world save. */
record LatticeNodeTests(SelfTest test,World world,int x,int y,int z) {
    @SuppressWarnings("unchecked")
    private static ComponentType<ChunkStore,Device> type() {
        return (ComponentType<ChunkStore,Device>)ChunkStore.REGISTRY.getData().getComponentType("LatticeDevice");
    }

    static void install(World world,int x,int y,int z,Device data) {
        var ref=BlockModule.getBlockEntity(world,x,y,z);
        ref.getStore().replaceComponent(ref,type(),data);
    }

    static Device roundTrip(Device device) {
        var codec=ChunkStore.REGISTRY.getData().getComponentCodec(type());
        return codec.decode(codec.encode(device,new ExtraInfo()),new ExtraInfo());
    }

    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice nodes • "+what); }
    private Device at(int i) { return Device.at(world,x+i,y,z); }
    private void place(int i) { test.place(x+i,y,z,"Lattice_Power_Fibre",UP); }

    void run(boolean resume) {
        if (resume) return;
        place(0);
        test.when(()->at(0)!=null && at(0).network()!=null,70,()->{
            var bank=at(0).networkEnergy();
            if (!check(bank.insert(10,false)==10 && bank.extract(10,true)==10,"source node holds ten E")) return;
            var codec=ChunkStore.REGISTRY.getData().getComponentCodec(type());
            var data=codec.encode(at(0),new ExtraInfo());
            var left=codec.decode(data,new ExtraInfo());
            var right=codec.decode(data,new ExtraInfo());
            if (!check(left!=right && left.network()==null && right.network()==null,
                "independent decodes before either node joins a network")) return;
            test.place(x,y,z,"air",UP);
            test.later(2,()->{
                place(0);
                place(1);
                test.when(()->at(0)!=null && at(1)!=null && at(0).network()!=null
                    && at(0).network()==at(1).network(),70,()->attach(left,right));
            });
        });
    }

    @SuppressWarnings("unchecked")
    private void battery() {
        test.place(x,y,z,"Lattice_Energy_Cell",UP);
        test.when(()->at(0)!=null && at(0).network()!=null,60,()->{
            var node=at(0);
            var kind=(ComponentType<ChunkStore,Power>)ChunkStore.REGISTRY.getData().getComponentType("LatticeEnergy");
            var ref=BlockModule.getBlockEntity(world,x,y,z);
            var old=ref.getStore().getComponent(ref,kind);
            var copy=old.clone();
            if (!check(old.getAmount()==0 && copy.insert(50,false)==50,"standalone saved battery starts with fifty E")) return;
            ref.getStore().replaceComponent(ref,kind,copy);
            check(node.network()==null && node.networkEnergy().insert(1,true)==0,"replacement suspends the stale power route immediately");
            test.when(()->node.network()!=null && node.online(),55,()->{
                long saved=copy.getAmount();
                check(old.getAmount()==0 && saved>0 && saved<=50 && node.networkEnergy().extract(100,true)==saved
                    && node.networkEnergy().extract(100,false)==saved && copy.getAmount()==0,
                    "live route spends the replacement battery without touching its predecessor");
                test.place(x,y,z,"air",UP);
            });
        });
    }

    private void attach(Device left,Device right) {
        var prior=at(0).network();
        var oldPort=at(0).networkEnergy();
        for (int i=0;i<2;i++) {
            var ref=BlockModule.getBlockEntity(world,x+i,y,z);
            ref.getStore().replaceComponent(ref,type(),i==0 ? left : right);
        }
        check(oldPort.getCapacity()==0 && oldPort.insert(1,false)==0,"previous component no longer owns a socket");
        test.when(()->left.network()!=null && right.network()!=null,70,()->{
            check(prior.removed() && left==at(0) && right==at(1) && left.network()!=null && left.network()==right.network()
                && left.networkEnergy().extract(1000,true)==20 && right.networkEnergy().getAmount()==20
                && left.networkEnergy().extract(1000,false)==20 && right.networkEnergy().getAmount()==0,
                "two independent saved shares merge to twenty E and spend once");
            check(left.networkEnergy().insert(40,false)==40,"recharge the pair to forty");
            var detached=roundTrip(right);
            test.place(x+1,y,z,"air",UP);
            test.when(()->left.networkEnergy().getCapacity()==25,60,()->{
                check(left.networkEnergy().getAmount()==20,"live half retains twenty E");
                place(1);
                var ref=BlockModule.getBlockEntity(world,x+1,y,z);
                ref.getStore().replaceComponent(ref,type(),detached);
                test.when(()->left.network()!=null && detached.network()==left.network(),60,()->{
                    check(left.networkEnergy().getAmount()==40 && detached.networkEnergy().extract(100,true)==40,
                        "rejoin the saved half for forty E without a new deposit");
                    test.place(x,y,z,"air",UP);
                    test.place(x+1,y,z,"air",UP);
                    test.later(2,this::battery);
                });
            });
        });
    }
}
