package com.hytaleinfinite.selftest;

import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.lattice.*;
import static com.hytaleinfinite.api.world.Direction.UP;

/** A native wall texture, recipe selection, grid payment and a two-batch CPU build. */
record LatticeFinishTests(SelfTest test,World world,int x,int y,int z) {
    private static final short SLOT=0;
    private static final ItemStack ANCHOR=new ItemStack("Lattice_Cable_Anchor"),STONE=new ItemStack("Rock_Stone");
    private static final String ID="Lattice_Cut_Facade_Rock_Stone",WALL="Lattice_Facade_Tile_Rock_Stone";
    private boolean check(boolean ok,String what) { return test.expect(ok,"Lattice wall • "+what); }
    private Device at(int i) {return Device.at(world,x+i,y,z);}
    private int count(ItemStack key) {return CellContents.read(at(1).bays().getItemStack(SLOT)).count(key);}
    private void install() {
        String[] devices={"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Crafting_Storage_4K",
            "Pattern_Provider","Assembler","Crafting_Terminal","Glass_Cable"};
        for(int i=0;i<devices.length;i++) test.place(x+i,y,z,"Lattice_"+devices[i],UP);
    }

    private void surfaces() {
        int faces=0, distinct=0, failures=0;
        for (var recipe:Crafting.facadeRecipes()) {
            var key=recipe.getPrimaryOutput().getItemId();
            if (!key.startsWith("Lattice_Facade_Tile_")) continue;
            var base=Item.getAssetMap().getAsset(key);
            var block=BlockType.getAssetMap().getAsset(recipe.getInput()[1].getItemId());
            var tile=java.util.Arrays.stream(block.getTextures())
                .filter(t->t!=null && base.getTexture().equals(t.getNorth())).findFirst().orElseThrow();
            for (var side:Direction.ALL) {
                faces++;
                String texture=switch(side) {
                    case UP -> tile.getUp();
                    case DOWN -> tile.getDown();
                    case NORTH -> tile.getNorth();
                    case SOUTH -> tile.getSouth();
                    case EAST -> tile.getEast();
                    case WEST -> tile.getWest();
                };
                String id=base.getItemIdForState(side.name());
                if (texture==null || texture.isBlank() || texture.equals(base.getTexture())) {
                    if (id!=null) failures++;
                    continue;
                }
                distinct++;
                var display=id==null ? null : Item.getAssetMap().getAsset(id);
                if (display==null || !display.isState() || !display.isVariant() || display.hasBlockType()
                    || !texture.equals(display.getTexture()) || !base.getModel().equals(display.getModel())) failures++;
            }
        }
        check(distinct>0 && failures==0,faces+" surfaces, "+distinct+" directional, "+failures+" mismatches");
    }

    private void covers(boolean resume,Runnable done) {
        var cable=at(10);
        if (!check(cable!=null && cable.visibleParts()==6 && LatticeFacadeTests.panels(world,x+10,y,z)==63,
                "six directional cover displays")) { done.run(); return; }
        for (var side:Direction.ALL) {
            short slot=(short)(6+side.ordinal());
            var stored=cable.bays().getItemStack(slot);
            String texture=cable.displayedCover(side);
            var displayed=Item.getAssetMap().getAsset(texture);
            var expected=stored.getItem().getItemIdForState(side.name());
            check(!stored.getItem().isState() && displayed!=null && (expected==null
                ? texture.equals(stored.getItemId()) : texture.equals(expected) && displayed.isState()
                    && !displayed.getTexture().equals(stored.getItem().getTexture())),
                side+" shows "+texture+" over "+stored.getItemId());
            if (resume) check(stored.equals(cable.bays().removeItemStackFromSlot(slot,1).getOutput()),
                side+" returns the craftable cover");
        }
        if (!resume) { done.run(); return; }
        cable.changed();
        test.later(17,()->{
            check(cable.visibleParts()==0 && LatticeFacadeTests.panels(world,x+10,y,z)==0,"release all six faces");
            done.run();
        });
    }

    void reload(boolean resume,Runnable done) {
        surfaces();
        if (!resume) {
            install();
            test.place(x+10,y,z,"Lattice_Glass_Cable",UP);
        }
        var tile=new ItemStack(WALL);
        var second=Crafting.facadeRecipes().stream().filter(r->r.getId().startsWith("Lattice_Cut_Facade_Rock_")
            && !r.getId().equals(ID)).findFirst().orElseThrow();
        var other=new ItemStack(second.getPrimaryOutput().getItemId());
        var material=new ItemStack(second.getInput()[1].getItemId());
        test.when(()->at(5)!=null && at(5).online() && at(8).online(),120,()->{
            if (!resume) {
                String source=Crafting.facadeRecipes().stream().map(r->r.getPrimaryOutput().getItemId()).sorted()
                    .filter(id->id.startsWith("Lattice_Facade_Tile_") && Item.getAssetMap().getAsset(id).getItemIdForState("UP")!=null)
                    .findFirst().orElseThrow();
                for (short i=6;i<12;i++) at(10).bays().setItemStackForSlot(i,new ItemStack(source),false);
                at(10).changed();
                at(1).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
                at(1).changed();
                at(3).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
                check(Crafting.encode(at(3),ID) && Containers.move(at(3).result(),SLOT,at(5).bays(),SLOT,1)==1,
                    "store a stone instruction");
                at(5).changed();
                test.later(12,()->{
                    var port=at(2).port(UP);
                    check(port.insert(ANCHOR.withQuantity(12),false)==12 && port.insert(STONE.withQuantity(2),false)==2
                        && port.insert(material,false)==1 && Crafting.craft(at(7),ID).isEmpty()
                        && Crafting.craft(at(7),second.getId()).isEmpty(),"cut two different wall materials");
                    at(8).bays().setItemStackForSlot((short)7,port.extract(1,tile::isStackableWith,false),false);
                    at(8).bays().setItemStackForSlot((short)8,port.extract(1,other::isStackableWith,false),false);
                    at(8).changed();
                    test.later(20,()->{
                        check(count(tile)==3 && count(other)==3 && count(STONE)==1 && count(ANCHOR)==4
                            && LatticeFacadeTests.panels(world,x+8,y,z)==6,"three in each stack and two mounted before saving");
                        covers(false,done);
                    });
                });
                return;
            }
            test.later(25,()->{
                check(tile.equals(at(8).bays().getItemStack((short)7)) && other.equals(at(8).bays().getItemStack((short)8))
                    && LatticeFacadeTests.panels(world,x+8,y,z)==6 && at(8).visibleParts()==2,
                    "two materials survived the save in their original positions");
                check(count(tile)==3 && count(other)==3 && Crafting.craftable(at(7)).containsKey(ID)
                    && Crafting.request(at(7),ID,1).startsWith("Queued"),"restore the matching pattern and separate cell keys");
                test.when(()->at(4).pending()==0 && count(tile)==7,140,()->{
                    check(count(tile)==7 && count(other)==3 && count(STONE)==0 && count(ANCHOR)==0,
                        "only the selected finish gains four covers on restart");
                    covers(true,done);
                });
            });
        });
    }

    void visit(PretendPlayer player,Runnable done) {
        var all=Item.getAssetMap().getAssetMap().entrySet().stream().filter(e->e.getKey().startsWith("Lattice_Facade_Tile_")).toList();
        check(all.stream().allMatch(e->{
            var item=e.getValue();
            var block=BlockType.getAssetMap().getAsset(e.getKey().substring("Lattice_Facade_Tile_".length()));
            return item.isVariant() && !item.hasBlockType() && item.getMaxStack()==64 && block!=null
                && block.isCubeDrawType() && block.getTextures()!=null && java.util.Arrays.stream(block.getTextures())
                .anyMatch(t->t!=null && item.getTexture().equals(t.getNorth()));
        }),"every material points to an installed wall texture");
        var kind=Item.getAssetMap().getAsset(WALL);
        if (!check(kind!=null,"stone finish in "+all.size()+" choices")) {done.run();return;}
        check(kind.isVariant() && !kind.hasBlockType() && kind.getMaxStack()==64 && kind.getModel().endsWith("/Facade_Tile.blockymodel")
            && kind.getTexture().equals(BlockType.getAssetMap().getAsset("Rock_Stone").getTextures()[0].getNorth()),
            "installed tile on a thin non-placeable cover "+kind.getTexture()+" "+kind.getMaxStack());
        check(Item.getAssetMap().getAsset("Lattice_Facade_Tile_Lattice_Drive")==null
            && Item.getAssetMap().getAsset("Lattice_Facade_Tile_Lattice_Glass_Cable")==null,"machines and partial blocks excluded");
        install();
        test.later(30,()->{
            at(1).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Item_Cell_4K"),false);
            at(1).changed();
            test.when(()->at(6).online(),80,()->run(player,done));
        });
    }
    private void run(PretendPlayer player,Runnable done) {
        at(3).bays().setItemStackForSlot(SLOT,new ItemStack("Lattice_Blank_Pattern"),false);
        if (!check(Crafting.encode(at(3),ID) && Containers.move(at(3).result(),SLOT,at(5).bays(),SLOT,1)==1,"encode a stone wall")) {done.run();return;}
        at(5).changed();
        check(at(2).port(UP).insert(ANCHOR.withQuantity(8),false)==8 && at(2).port(UP).insert(STONE.withQuantity(2),false)==2,"deposit eight anchors and two stone");
        var result=Crafting.request(at(7),ID,2);
        check(result.startsWith("Queued"),"two orders "+result);
        var wall=new ItemStack(WALL);
        test.when(()->at(4).pending()==0 && count(wall)==8,120,()->{
            check(count(wall)==8 && count(STONE)==0 && count(ANCHOR)==0,"eight covers and exact payment "+at(4).status());
            var one=at(2).port(UP).extract(1,wall::isStackableWith,false);
            if (!check(!ItemStack.isEmpty(one) && count(wall)==7,"take exactly one face")) {done.run();return;}
            at(8).bays().setItemStackForSlot((short)7,one,false);
            at(8).changed();
            test.later(16,()->{
                check(LatticeFacadeTests.panels(world,x+8,y,z)==1<<UP.ordinal(),"top collision panel");
                var pouch=new SimpleItemContainer((short)1);
                check(Containers.move(at(8).bays(),(short)7,pouch,SLOT,1)==1,"lift a cover off the cable");
                at(8).changed();
                test.when(()->at(2).online() && LatticeFacadeTests.panels(world,x+8,y,z)==0,100,()->{
                    check(Containers.move(pouch,SLOT,at(2).port(UP),1)==1 && count(wall)==8,"back to the same stack");
                    manual(player,done);
                });
            });
        });
    }

    private void manual(PretendPlayer player,Runnable done) {
        var grid=at(7).craftingGrid();
        var ref=player.ref().getReference();
        var pack=InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        for (short i=1;i<9;i+=2) grid.setItemStackForSlot(i,ANCHOR,false);
        grid.setItemStackForSlot((short)4,STONE,false);
        Containers.move(grid,(short)1,grid,(short)0,1);
        at(7).changed();
        player.stand(x+7.5,y+1,z+1.5);
        player.keepUp(true);
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+7,y,z)));
        test.later(4,()->player.click("Source"));
        test.later(8,()->player.click("Source"));
        test.later(12,()->player.click("Traffic"));
        test.later(18,()->{
            check(!player.slots("CraftResult").contains("4 "+WALL),"an anchor on the corner is not a cross");
            Containers.move(grid,(short)0,grid,(short)1,1);
            at(7).changed();
        });
        test.later(34,()->{
            check(player.slots("CraftResult").contains("4 "+WALL),"stone cross preview "+player.slots("CraftResult"));
            check(!LatticeProgress.of(player.ref()).has(Milestone.FACADE),"no cover award before collection");
            player.click("CraftResult",0,false);
            test.later(18,()->{
                int got=Containers.stacks(pack).stream().filter(s->s.getItemId().equals(WALL)).mapToInt(ItemStack::getQuantity).sum();
                check(LatticeProgress.of(player.ref()).has(Milestone.FACADE)
                    && java.util.Collections.frequency(player.progressNotices,"lattice.progress.facade")==1,
                    "four stone covers earn one Facade award");
                check(got==4 && grid.isEmpty() && count(new ItemStack(WALL))==8,"exact manual payment "+got+" "+player.text("Reply"));
                player.dismiss();
                test.later(6,()->fill(player,done));
            });
        });
    }

    private void fill(PretendPlayer player,Runnable done) {
        var grid=at(7).craftingGrid();
        check(at(2).port(UP).insert(ANCHOR.withQuantity(4),false)==4 && at(2).port(UP).insert(STONE,false)==1,
            "fund one grid from the drive");
        player.open(Console.open(player.ref(),BlockModule.getBlockEntity(world,x+7,y,z)));
        test.later(4,()->player.click("Source"));
        test.later(8,()->player.click("Source"));
        test.later(12,()->player.type("Search","^lattice_facade_tile_rock_stone$"));
        test.later(19,()->{
            var entries=player.slots("Index");
            int index=entries.indexOf("4 "+WALL);
            if (!check(index>=0,"find the exact wall by id "+index+" "+player.text("SourceText"))) {
                player.dismiss();done.run();return;
            }
            player.click("Index",index,false);
            test.later(5,()->player.click("Traffic"));
            test.later(14,()->{
                boolean filled=true;
                for(short i=0;i<9;i++) {
                    var stack=grid.getItemStack(i);
                    if (i==4) filled&=STONE.isStackableWith(stack);
                    else if (i%2==1) filled&=ANCHOR.isStackableWith(stack) && stack.getQuantity()==1;
                    else filled&=ItemStack.isEmpty(stack);
                }
                check(filled && player.slots("CraftResult").contains("4 "+WALL),"fill lays a cross "+player.slots("CraftGrid")+" "+player.text("Reply"));
                player.dismiss();
                done.run();
            });
        });
    }
}
