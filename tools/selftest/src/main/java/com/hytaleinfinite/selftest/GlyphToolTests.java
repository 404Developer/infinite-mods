package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.glyph.RoverTools;
import org.bson.BsonDocument;

/** Exercise tool definitions with one NPC at full health before each strike. */
record GlyphToolTests(SelfTest test,World world,GlyphNode unit,int x,int y,int z) {
    private static final String MARK="GlyphTestTemper";
    private static final String[] NAMES={"pick","hoe","shovel","axe","custom pick"};
    private static final float[] POWER={3,5,5,8,4.5f};

    private void check(boolean ok,String message) { test.expect(ok,"Glyph / "+message); }

    void run(EntityStatMap stats,Ref<EntityStore> target,Runnable next) {
        int count=0;
        for (var type:RoverTools.Type.values()) for (var wear:RoverTools.Wear.values()) {
            for (boolean modified:new boolean[]{false,true}) {
                var rule=new RoverTools.Definition("Tool_Pickaxe_Copper",type,wear,
                    type.attackDamage+.25f,modified,modified?"":"RoverTool=Shovel");
                if (rule.equals(RoverTools.Definition.fromBson(BsonDocument.parse(rule.toBson().toJson())))) count++;
            }
        }
        check(count==30,"30 Rover tool definitions survive BSON, including damage, wear, modifiers and tags");
        var definition=RoverTools.Definition.fromBson(BsonDocument.parse("""
            {"Item":"Tool_Pickaxe_Copper","Type":"PICK","Wear":"ALWAYS","AttackDamage":4.5,
             "AllowModified":false,"MiningTag":"RoverTool=Shovel"}
            """));
        var registration=RoverTools.register(definition,item->Boolean.TRUE.equals(item.getFromMetadataOrNull(MARK,Codec.BOOLEAN)));
        var bag=unit.inventory();
        bag.setItemStackForSlot((short)8,new ItemStack("Tool_Pickaxe_Wood").withDurability(1));
        bag.setItemStackForSlot((short)9,new ItemStack("Tool_Hoe_Iron"));
        bag.setItemStackForSlot((short)10,new ItemStack("Tool_Shovel_Iron"));
        bag.setItemStackForSlot((short)11,new ItemStack("Tool_Hatchet_Iron"));
        bag.setItemStackForSlot((short)12,new ItemStack("Tool_Pickaxe_Copper"));
        bag.setItemStackForSlot((short)13,new ItemStack("Tool_Pickaxe_Copper").withMetadata(MARK,Codec.BOOLEAN,true));
        test.place(x,y+1,z,"Rock_Stone",Direction.UP);
        unit.save(world,"startup.lua","""
            assert(turtle.select(14) and not turtle.equipLeft())
            for i=1,5 do
                assert(turtle.select(i+8) and turtle.equipLeft())
                if i==1 then
                    local missed,why=turtle.attackUp("left")
                    assert(not missed and why=="Nothing to attack here" and turtle.getEquippedLeft())
                end
                print("ready"..i)
                os.pullEvent("strike")
                if i==1 then
                    assert(turtle.attack() and not turtle.getEquippedLeft())
                else
                    assert(turtle.attack("left"))
                end
                print("hit"..i)
            end
            assert(turtle.getEquippedLeft().damage==1)
            assert(not turtle.digUp("left") and turtle.detectUp())
            assert(turtle.getEquippedLeft().damage==1)
            print("stone refused")
            os.pullEvent("soil")
            local ok,block=turtle.inspectUp()
            assert(ok and block.tags["RoverTool=Shovel"])
            assert(turtle.digUp("left") and not turtle.detectUp())
            assert(turtle.getEquippedLeft().damage==2)
            print("soil cut")
            """);
        // The native damage system can round fractional hits. Measure the
        // same physical hit on this target before comparing the registered tool.
        int health=DefaultEntityStatTypes.getHealth();
        stats.maximizeStatValue(health);
        float max=stats.get(health).get();
        var expected=POWER.clone();
        boolean hit=Creatures.hurt(world,target,"Physical",definition.attackDamage());
        expected[4]=max-stats.get(health).get();
        check(hit && expected[4]>0,"native physical hit with base 4.5 cost "+expected[4]+" health");
        unit.boot(world,null);
        strike(stats,expected,0,()->test.when(()->unit.screen().contains("stone refused") || unit.status().equals("Ready"),60,()->{
            check(unit.screen().contains("stone refused"),"registered tool refuses modified item and off-tag stone / "+unit.screen());
            test.place(x,y+1,z,"Soil_Dirt",Direction.UP);
            unit.event("soil");
            test.when(()->unit.screen().contains("soil cut") || unit.status().equals("Ready"),70,()->{
                check(unit.screen().contains("soil cut"),"registered tool follows inspect tag and wears on successful hits and cuts / "+unit.screen());
                registration.close();
                next.run();
            });
        }));
    }

    private void strike(EntityStatMap stats,float[] expected,int i,Runnable next) {
        int health=DefaultEntityStatTypes.getHealth();
        test.when(()->unit.screen().contains("ready"+(i+1)) || unit.status().equals("Ready"),90,()->{
            stats.maximizeStatValue(health);
            float before=stats.get(health).get();
            unit.event("strike");
            String marker="hit"+(i+1);
            test.when(()->unit.screen().contains(marker) || unit.status().equals("Ready"),90,()->{
                float damage=before-stats.get(health).get();
                check(unit.screen().contains(marker) && Math.abs(damage-expected[i])<.01f,
                    "left "+NAMES[i]+" strike at base "+POWER[i]+" / measured "+damage+" / "+unit.screen());
                if (i+1<POWER.length && unit.screen().contains(marker)) strike(stats,expected,i+1,next);
                else next.run();
            });
        });
    }
}
