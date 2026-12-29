package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.energy.ItemEnergy;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DispensedItems;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.lattice.CannonAmmo;
import com.hytaleinfinite.lattice.CellContents;
import org.bson.BsonString;
import com.hytaleinfinite.lattice.Device;
import java.util.List;
import static com.hytaleinfinite.api.world.Direction.*;

record LatticeAmmoTests(SelfTest test,World world,int x,int y,int z) {
    private static final short ZERO=0;
    private static final String CANNON="Lattice_Matter_Cannon";
    private static final String DAMAGE="infinite.lattice.cannonBlockDamage";
    private boolean check(boolean ok,String msg) { return test.expect(ok,"Lattice ammo • "+msg); }
    private Device chest() { return Device.at(world,x,y,z); }

    void run(boolean resume) {
        if (resume) return;
        test.place(x,y,z,"Lattice_Cell_Chest",UP);
        test.place(x,y-1,z,"Lattice_Creative_Energy_Cell",UP);
        for (int lane=0;lane<4;lane++)
            for (int i=2;i<11;i++) test.place(x+i,y,z+lane,"Rock_Stone",UP);
        test.when(()->chest()!=null && chest().online(),100,this::trial);
    }

    private ItemStack load(String id) {
        var item=ItemEnergy.with(new ItemStack(CANNON),6400,200000);
        chest().bays().setItemStackForSlot(ZERO,item,false);
        var port=chest().port(UP);
        var ammo=new ItemStack(id,2);
        boolean valid=ammo.isValid() && port.insert(ammo,true)==2 && port.insert(ammo,false)==2
            && ammo.equals(port.extract(10,s->true,true));
        var full=chest().bays().getItemStack(ZERO);
        chest().bays().clear();
        return valid ? full : null;
    }

    private void trial() {
        chest().configure(UP,null,0,1);
        String[] keys={"Lattice_Matter_Ball","Circuitry_Nugget_Cobalt","Circuitry_Nugget_Copper",
            "Circuitry_Nugget_Gold","Circuitry_Nugget_Iron","Circuitry_Nugget_Silver"};
        float[] weights={32,58.9332f,63.546f,196.96655f,55.845f,107.8682f};
        int[] damages={10,15,20,50,15,30};
        for (int i=0;i<keys.length;i++) {
            float mass=CannonAmmo.weight(new ItemStack(keys[i]));
            check(mass==weights[i] && CannonAmmo.damage(mass)==damages[i] && load(keys[i])!=null,
                "native "+keys[i]+" weight "+mass+" damage "+CannonAmmo.damage(mass));
        }
        for (String id:List.of("Ingredient_Charcoal","Circuitry_Dust_Iron","Ingredient_Crystal_Red","Lattice_Solvent"))
            check(CannonAmmo.weight(new ItemStack(id))==0 && load(id)==null,"reject "+id);
        missing();
        if (Boolean.getBoolean("infinite.test.ammoFixtures")) fixtures();
        String previous=System.getProperty(DAMAGE);
        try {
            System.setProperty(DAMAGE,"false");
            shot(0,keys[3],false,0);
            System.clearProperty(DAMAGE);
            shot(0,keys[0],true,0);
            shot(1,keys[3],true,0);
            shot(2,keys[3],true,4);
            shot(3,keys[3],true,2);
        } finally {
            if (previous==null) System.clearProperty(DAMAGE);
            else System.setProperty(DAMAGE,previous);
        }
    }

    @SuppressWarnings("deprecation")
    private void missing() {
        var tool=load("Circuitry_Nugget_Copper");
        if (tool==null) return;
        var data=tool.getMetadata().clone();
        var round=data.getDocument("LatticeCell").getArray("Items").get(0).asDocument();
        round.put("Id",new BsonString("Example_Nugget_Copper"));
        var lost=tool.withMetadata(data);
        var contents=CellContents.read(lost);
        var source=new SimpleItemContainer((short)1);
        source.setItemStackForSlot(ZERO,lost,false);
        check(CannonAmmo.weight(new ItemStack("Example_Nugget_Copper"))==0
            && contents!=null && contents.count(new ItemStack("Example_Nugget_Copper"))==2
            && DispensedItems.use(world,BlockPos.pack(x+1,y,z),EAST,source,ZERO)==DispensedItems.Result.BLOCKED
            && lost.equals(source.getItemStack(ZERO)),"absent pack preserves two rounds without firing");
        round.put("Id",new BsonString("Ingredient_Charcoal"));
        check(CellContents.read(tool.withMetadata(data))==null,"invalid loaded material refused");
    }

    private void shot(int lane,String round,boolean enabled,int stop) {
        var full=load(round);
        if (!check(full!=null,"loaded for lane "+lane)) return;
        var slot=new SimpleItemContainer((short)1);
        slot.setItemStackForSlot(ZERO,full,false);
        float force=CannonAmmo.weight(new ItemStack(round));
        float stone=BlockBreaking.hardness(world,x+2,y,z+lane)*9;
        int expected=0;
        while (enabled && expected<9 && force>stone && (stop==0 || 2+expected<stop)) {
            expected++;
            force=(force-stone)*.6f;
        }
        int[] seen={0};
        try (var rule=MachinePermissions.register(c->{
            if (c.world()!=world || c.y()!=y || c.z()!=z+lane || c.kind()!=MachinePermissions.Kind.BREAK
                    || !CANNON.equals(c.action())) return MachinePermissions.Decision.PASS;
            seen[0]++;
            return stop!=0 && c.x()>=x+stop ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS;
        })) {
            var result=DispensedItems.use(world,BlockPos.pack(x+1,y,z+lane),EAST,slot,ZERO);
            var saved=slot.getItemStack(ZERO);
            int actual=0;
            for (int i=2;i<11;i++) if (Blocks.type(world,x+i,y,z+lane)==BlockType.EMPTY) actual++;
            boolean ok=actual==expected && seen[0]==expected+(stop>0 ? 1 : 0);
            if (expected==0) ok &= result==DispensedItems.Result.BLOCKED && full.equals(saved);
            else {
                chest().bays().setItemStackForSlot(ZERO,saved,false);
                ok &= result==DispensedItems.Result.USED && ItemEnergy.get(saved)==4800
                    && new ItemStack(round).equals(chest().port(UP).extract(3,s->true,true));
                chest().bays().clear();
            }
            check(ok,"lane "+lane+" "+round+" damage "+enabled+" removed "+actual+" expected "+expected
                +" permissions "+seen[0]+" result "+result);
        }
    }

    /** An optional integration pack supplies a tagged item for each material.
     * None of these test-only IDs are included in normal play. */
    private void fixtures() {
        var keys=com.hypixel.hytale.server.core.asset.type.item.config.Item.getAssetMap().getAssetMap().keySet().stream()
            .filter(id->id.startsWith("Fixture_Round_")).sorted().toList();
        check(keys.size()==67,"all 67 optional tag fixtures loaded");
        for (String id:keys) {
            float actual=CannonAmmo.weight(new ItemStack(id));
            check(actual>0 && load(id)!=null,"tag "+id+" weight "+actual+" damage "+CannonAmmo.damage(actual));
        }
        check(load("Fixture_NoMaterial")==null && load("Fixture_Ambiguous")==null,"unmatched and ambiguous tags refused");
    }
}
