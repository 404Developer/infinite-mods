package com.hytaleinfinite.lattice;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.RequiredArg;
import com.hypixel.hytale.server.core.command.system.arguments.types.ArgTypes;
import com.hypixel.hytale.server.core.command.system.basecommands.AbstractAsyncCommand;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.ContainerPort;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;

/** Place demonstration networks on a work area. Keep the rest of the
 * world, other players' builds and the operator's inventory intact. */
final class TestLayouts extends AbstractAsyncCommand {
    private final WorkArea areas;
    private enum Plot { ALL, STORAGE, CRAFTING, CHANNELS, POWER }

    TestLayouts(WorkArea areas) {
        super("setuptestworld","Create Creative test networks in an empty 16-block work area southeast of you.");
        this.areas=areas;
        requirePermission(LatticeCommand.ADMIN);
        addUsageVariant(new AbstractAsyncCommand("Choose one plot or a saved demonstration.") {
            private final RequiredArg<String> plot=withRequiredArg("plot","list, all, a layout group, one experiment or a saved name",ArgTypes.STRING);
            { requirePermission(LatticeCommand.ADMIN); }
            @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
                String key=ctx.get(plot);
                if (key.equalsIgnoreCase("list")) {
                    LatticeCommand.tell(ctx,"Choose all, storage, crafting, channels, power or one of these groups.");
                    for (String page:TestGallery.pages()) LatticeCommand.tell(ctx,TestGallery.title(page));
                    return CompletableFuture.completedFuture(null);
                }
                return areas.dispatch(ctx,"setup",key);
            }
        });
    }

    @Override protected CompletableFuture<Void> executeAsync(CommandContext ctx) {
        return areas.dispatch(ctx,"setup","all");
    }

    /** Null selects the ordinary named demonstration loader. */
    static SpatialContents layout(String name,SpatialField area) throws IOException {
        Plot plot;
        try { plot=Plot.valueOf(name.toUpperCase(java.util.Locale.ROOT)); }
        catch (IllegalArgumentException ignored) { return TestGallery.layout(name,area); }
        var contents=new SpatialContents(area.volume());
        if (plot==Plot.ALL || plot==Plot.STORAGE) {
            line(contents,0,1,"Creative_Energy_Cell","Controller","Drive","Crafting_Terminal","Smart_Cable","Interface");
            line(contents,1,1,"Energy_Cell","Drive","Drive");
        }
        if (plot==Plot.ALL || plot==Plot.CRAFTING)
            line(contents,0,5,"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal",
                "Crafting_Storage_4K","Pattern_Provider","Assembler","Crafting_Terminal");
        if (plot==Plot.ALL || plot==Plot.CHANNELS)
            line(contents,0,9,"Creative_Energy_Cell","Smart_Cable","Terminal","Terminal","Terminal",
                "Terminal","Terminal","Terminal","Terminal","Terminal");
        if (plot==Plot.ALL || plot==Plot.POWER) {
            line(contents,0,13,"Creative_Energy_Cell","Smart_Cable","Energy_Cell","Dense_Energy_Cell","Inscriber");
            line(contents,1,13,"Charger");
        }
        return contents;
    }

    private static void line(SpatialContents contents,int y,int z,String... devices) throws IOException {
        var blocks=BlockType.getAssetMap();
        for (int i=0;i<devices.length;i++) {
            String name="Lattice_"+devices[i];
            int block=blocks.getIndexOrDefault(name,-1);
            if (block<=0 || !SpatialTransfer.supported(blocks.getAsset(block))) throw new IOException("Unavailable test block "+name);
            contents.states[16*16*y+16*z+2+i]=SpatialContents.state(block,RotationTuple.NONE_INDEX,0);
        }
    }

    static void equip(World w,SpatialField area,SpatialContents demo) throws IOException {
        for (int i=0;i<demo.states.length;i++) {
            if (SpatialContents.type(demo.states[i])==BlockType.EMPTY_ID) continue;
            var d=Device.at(w,area.x()+i%16,area.y()+i/256,area.z()+i/16%16);
            if (d==null) throw new IOException("Test machine unavailable");
            ItemStack stock=switch (d.kind) {
                case "Drive" -> {
                    var item=new ItemStack("Lattice_Item_Cell_4K");
                    var cell=Cell.read(item);
                    if (cell==null || cell.add(new ItemStack("Rock_Stone"),null,32)!=32
                        || cell.add(new ItemStack("Lattice_Cable_Anchor"),null,32)!=32)
                        throw new IOException("Test storage unavailable");
                    yield cell.save(item);
                }
                case "Pattern_Provider" -> Crafting.encode("Lattice_Cut_Facade_Rock_Stone");
                case "Pattern_Terminal" -> new ItemStack("Lattice_Blank_Pattern",8);
                case "Charger" -> new ItemStack("Lattice_Prism");
                default -> null;
            };
            if (stock==null && d.kind.equals("Pattern_Provider")) throw new IOException("Test pattern unavailable");
            if (stock==null) continue;
            if (!d.bays().setItemStackForSlot((short)0,stock,false).succeeded())
                throw new IOException("Cannot fill test machine");
            d.changed();
        }
    }

    static String finish(PlayerRef player,String name) {
        String answer="Test layout "+TestGallery.title(name)+" ready";
        var ref=player.getReference();
        var bag=InventoryComponent.getCombined(ref.getStore(),ref,InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        for (short i=0;i<bag.getCapacity();i++) {
            var item=bag.getItemStack(i);
            if (!ItemStack.isEmpty(item) && item.getItemId().equals(PoweredTools.COLOUR)) return answer;
        }
        var tool=Paint.palette();
        return answer+(tool!=null && ContainerPort.of(bag).insert(tool,false)==1
            ? "   /   Colour Applicator supplied" : "   /   Use /lattice palette with a free slot");
    }
}
