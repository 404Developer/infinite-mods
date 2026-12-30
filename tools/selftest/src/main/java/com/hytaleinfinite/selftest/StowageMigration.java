package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.block.components.ItemContainerBlock;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.WorldChunk;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.tick.WorldTicks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.stowage.Pack;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static com.hytaleinfinite.api.world.Direction.*;

/** A disposable copy of a real 0.0.10 workshop. Only calls the API available in 0.9.0 on old boots. */
public final class StowageMigration extends JavaPlugin {
    private static final int X = 2055, Y = 202, Z = 2053;
    private static final String NATIVE = "Furniture_Crude_Chest_Small";
    private static final List<String> ITEMS = System.getProperty("infinite.migration.lattice","false").equals("true")
        ? List.of("Kinetic_Cogwheel","Circuitry_Core_Silicon","Signals_Lever","Rootstock_Imperium_Ingot",
            "Glyph_Paper","Trial_Pearl","Lattice_Basic_Card")
        : List.of("Kinetic_Cogwheel","Circuitry_Core_Silicon","Signals_Lever","Rootstock_Imperium_Ingot",
            "Glyph_Paper","Trial_Pearl");
    private final String phase = System.getProperty("infinite.test","").replaceFirst("^stowageMigration","");
    private volatile World world;
    private boolean finished;
    private int tick, ready, checks;

    public StowageMigration(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        if (!phase.matches("Seed|Upgrade|Rollback|Full|Remove[A-Za-z]+|Restore[A-Za-z]+")
                || !Files.isRegularFile(Path.of("disposable-migration-world"))) {
            throw new IllegalStateException("Only run this test in a new migration fixture");
        }
        getEventRegistry().registerGlobal(EventPriority.LAST,StartWorldEvent.class,e -> {
            if ("default".equals(e.getWorld().getName())) world = e.getWorld();
        });
    }

    @Override protected void start() { WorldTicks.register(this::advance); }

    private void advance(World w) {
        if (finished || w!=world || !HytaleServer.get().isBooted()) return;
        try {
            if (++tick==1) w.getChunkStore().getChunkSectionReferenceAtBlockAsync(X,Y,Z);
            if (tick>1200) throw new AssertionError("Migration chunk timed out");
            var ref = Blocks.sectionRef(w,X,Y,Z);
            if (ref==null) return;
            var section = ref.getStore().getComponent(ref,ChunkSection.getComponentType());
            section.resetActiveTimer();
            var sleeping = ChunkStore.REGISTRY.getNonTickingComponentType();
            if (ref.getStore().getComponent(ref,sleeping)!=null) ref.getStore().tryRemoveComponent(ref,sleeping);
            if (ready==0) {
                w.getChunkStore().getChunkComponent(ChunkUtil.indexChunkFromBlock(X,Z),
                    WorldChunk.getComponentType()).addKeepLoaded();
                section.addKeepLoaded();
                ready = tick + 12;
            }
            if (tick==ready) {
                if (phase.equals("Seed")) {
                    for (int n=0; n<5; n++) place(n,0,NATIVE);
                } else if (phase.equals("Upgrade")) {
                    for (int n=5; n<ITEMS.size(); n++) place(n,0,NATIVE);
                    for (int n=0; n<ITEMS.size(); n++) {
                        place(n,2,"Stowage_Field_Barrel");
                        place(n,4,"Stowage_Drawer");
                    }
                }
            }
            if (tick==ready+5) exercise();
            if (tick==ready+18) stop(true);
        } catch (Throwable failure) {
            getLogger().atSevere().withCause(failure).log("[SelfTest] Migration failure %s",phase);
            stop(false);
        }
    }

    private void stop(boolean success) {
        finished = true;
        getLogger().atInfo().log("[SelfTest] DONE: %s %s %d checks",phase,success ? "passed" : "checks failed",checks);
        HytaleServer.get().shutdownServer();
    }

    private void test(boolean ok, String message) {
        if (!ok) throw new AssertionError(phase + " / " + message);
        checks++;
    }

    private void place(int n,int row,String type) {
        test(Blocks.place(world,X+n,Y-1,Z+row,"Rock_Stone",UP),"Support " + type);
        test(Blocks.place(world,X+n,Y,Z+row,type,UP),"Place " + type);
    }

    private ItemPort port(int n,int row) { return ItemLookup.find(world,X+n,Y,Z+row,NORTH); }

    private static ItemStack sample(int n) {
        return new ItemStack(ITEMS.get(n)).withMetadata("WorkshopMaker",Codec.STRING,"Bench " + n)
            .withMetadata("WorkshopVariant",Codec.INTEGER,471+n);
    }

    private void exercise() {
        boolean old = phase.equals("Seed") || phase.equals("Rollback");
        boolean upgrade = phase.equals("Upgrade");
        if (Item.getAssetMap().getAsset("Rootstock_Imperium_Ingot")!=null) OptionalRecipes.verify(this);
        test((Item.getAssetMap().getAsset("Stowage_Field_Barrel")!=null)!=old,"Stowage installation");
        for (int n=0; n<(old ? 5 : ITEMS.size()); n++) {
            String id = ITEMS.get(n);
            boolean missing = phase.equals("Remove" + id.split("_")[0]);
            test((Item.getAssetMap().getAsset(id)==null)==missing,"Installed item " + id);
            var sample = sample(n);
            var chest = port(n,0);
            var nativeBlock = BlockModule.getComponent(ItemContainerBlock.getComponentType(),world,X+n,Y,Z);
            test(chest!=null,"Native chest " + n + " / " + Blocks.type(world,X+n,Y,Z).getId() + " / "
                + (nativeBlock==null ? "missing component" : nativeBlock.getDroplist()));
            if (phase.equals("Seed") || upgrade && n>=5) {
                test(chest.insert(sample,false)==1,"Seed native item " + id);
                var pick = new ItemStack("Tool_Pickaxe_Iron").withDurability(29+n);
                test(chest.insert(pick,false)==1,"Seed damaged tool");
            }
            var nativeSlots = nativeBlock.getItemContainer();
            test(sample.equals(nativeSlots.getItemStack((short)0)), "Original native item data " + id);
            test(new ItemStack("Tool_Pickaxe_Iron").withDurability(29+n).equals(nativeSlots.getItemStack((short)1)),
                "Original native tool durability");
            if (old) {
                test(ItemStack.isEmpty(nativeSlots.getItemStack((short)2)),"Backup still predates Stowage");
                continue;
            }
            if (upgrade) test(chest.insert(Portable.make(sample),false)==1,"Place loaded pack " + id);
            Portable.verify(this,nativeSlots.getItemStack((short)2),sample,missing);
            for (int row : new int[]{2,4}) {
                var storage = port(n,row);
                var stack = sample.withQuantity(1);
                if (upgrade) test(storage!=null && storage.insert(stack,false)==1,"Seed store " + id);
                if (missing) {
                    test(storage==null || storage.extract(1,i->true,false)==null,"Unresolved withdrawal " + id);
                    continue;
                }
                test(storage!=null && stack.equals(storage.extract(17,i->true,true)),"Store stock " + id + " at " + row);
                var taken = storage.extract(1,i->true,false);
                test(stack.equals(taken) && storage.extract(1,i->true,true)==null
                    && storage.insert(taken,false)==1,"Only one item " + id);
            }
        }
    }

    // Only touch Rootstock's class loader when this world actually loaded it.
    private static final class OptionalRecipes {
        static void verify(StowageMigration self) {
            var seeds = com.hytaleinfinite.rootstock.Catalog.page("Seeds");
            var press = com.hytaleinfinite.rootstock.Catalog.page("Seed_Reprocessor");
            var produce = com.hytaleinfinite.rootstock.Catalog.page("Produce");
            int partners = 0;
            for (var crop : com.hytaleinfinite.rootstock.Catalog.CROPS.values()) {
                String id = crop.material();
                if (!id.startsWith("Kinetic_") && !id.startsWith("Circuitry_") && !id.startsWith("Lattice_")) continue;
                String packet = "Plant_Seeds_Rootstock_" + crop.name();
                boolean enabled = Item.getAssetMap().getAsset(id)!=null;
                self.test(seeds.stream().anyMatch(b -> packet.equals(b.output()))==enabled, "Seed supply " + id);
                self.test(press.stream().anyMatch(b -> b.inputs().containsKey(packet))==enabled, "Reprocessor " + id);
                partners++;
            }
            self.test(partners>0 && !produce.isEmpty(), "Live partner recipe catalogue");
            for (String id : List.of("Glyph_Paper", "Glyph_Ink")) {
                boolean enabled = Item.getAssetMap().getAsset(id)!=null;
                self.test(produce.stream().anyMatch(b -> id.equals(b.output()))==enabled, "Fibre products " + id);
            }
        }
    }

    // Keep the legacy class loader independent of Stowage.
    private static final class Portable {
        static ItemStack make(ItemStack sample) {
            var shell = new ItemStack(Pack.FIELD);
            var bag = Pack.read(shell);
            bag.items().setItemStackForSlot((short)5,sample,false);
            return bag.write(shell);
        }

        static void verify(StowageMigration self, ItemStack shell, ItemStack sample, boolean missing) {
            self.test(!ItemStack.isEmpty(shell) && shell.getItemId().equals(Pack.FIELD),"Saved pack");
            var bag = Pack.read(shell);
            self.test(missing ? bag==null : bag!=null && sample.equals(bag.items().getItemStack((short)5))
                && bag.total(sample)==1, "Loaded pack variant " + sample.getItemId());
        }
    }
}
