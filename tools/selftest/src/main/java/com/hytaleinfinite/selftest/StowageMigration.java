package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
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
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Compaction;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.Packed;
import com.hytaleinfinite.stowage.StorePage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.joml.Vector3i;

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
    private Recovery recovery;
    private int stopAt;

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
            if (tick==ready && (phase.equals("Upgrade") || phase.equals("RemoveTrial") || phase.equals("RestoreTrial")))
                recovery = new Recovery(this);
            if (tick==ready+5) exercise();
            if (recovery!=null) {
                if (recovery.advance()) {
                    recovery = null;
                    stopAt = tick + 12;
                }
                return;
            }
            if (tick==(stopAt==0 ? ready+18 : stopAt)) stop(true);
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
            if (id.equals("Trial_Pearl")) {
                if (upgrade) test(chest.insert(Portable.scaled(this, sample), false) == 1, "Save fitted Iron Pack");
                Portable.checkScaled(this, nativeSlots.getItemStack((short)3), sample, missing);
            }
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

    // Loaded only in the new installation. Drive the same paid controls as a player.
    private static final class Recovery {
        private static final int ROW = 6;
        private static final List<String> KINDS = List.of("Stowage_Drawer_2", "Stowage_Drawer_2", Cabinet.CHEST,
            "Stowage_Field_Limited_Barrel_2", "Stowage_Compacting_Drawer_3");
        private static final int EMPTY_LOCK = 1, CHEST = 2, LIMITED = 3, PRESS = 4;
        private final PretendPlayer actor = new PretendPlayer(904);
        private final StowageMigration trial;
        private final Compaction.Registration recipe;
        private int step, index;
        private ItemContainer hand;

        Recovery(StowageMigration trial) {
            this.trial = trial;
            if (trial.phase.equals("Upgrade")) {
                for (int i = 0; i < KINDS.size(); i++) trial.place(i, ROW, KINDS.get(i));
            }
            recipe = trial.phase.equals("RemoveTrial") ? null : Compaction.register(new Compaction.Recipe(
                "Trial:recovery", List.of("Trial_Pearl", "Ore_Copper", "Furniture_Crude_Torch"), List.of(9, 9)));
            actor.join();
        }

        private long pos() { return BlockPos.pack(X + index, Y, Z + ROW); }
        private void test(boolean result, String text) { trial.test(result, KINDS.get(index) + " / " + text); }
        private Cabinet store() { return Cabinet.at(trial.world, pos()); }
        private ItemPort port() { return trial.port(index, ROW); }
        private ItemPort archive() { return trial.port(index, 0); }
        private boolean scaled() { return index == CHEST || index == LIMITED; }
        private ItemStack pearl() {
            return index == PRESS ? new ItemStack("Trial_Pearl") : sample(ITEMS.indexOf("Trial_Pearl"));
        }
        private ItemStack supply() {
            return new ItemStack(index == EMPTY_LOCK ? "Furniture_Crude_Torch" : "Ore_Copper")
                .withMetadata("Lot", Codec.STRING, "Old stock");
        }
        private int pearls() { return index == EMPTY_LOCK ? 0 : index == PRESS ? 1296 : 777; }
        private int supplies() { return index == EMPTY_LOCK ? 50_000 : index == PRESS ? 0 : 10_000; }

        boolean advance() {
            if (!actor.hasJoined()) return false;
            boolean fit = trial.phase.equals("Upgrade");
            if (++step == 1) {
                actor.keepUp(true);
                var ref = actor.ref().getReference();
                var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
                bar.setActiveSlot((byte)0, ref, ref.getStore());
                hand = bar.getInventory();
            }
            if (step < 6) return false;
            int span = fit ? 26 : 6;
            index = (step - 6) / span;
            if (index == KINDS.size()) {
                if (recipe != null) recipe.close();
                actor.disconnect();
                return true;
            }
            switch ((step - 6) % span) {
                case 0 -> {
                    actor.stand(X + index + .5, Y, Z + ROW + 2.5);
                    if (fit) {
                        var module = new ItemStack(scaled() ? "Stowage_Stack_32" : "Stowage_Capacity_32");
                        hand.setItemStackForSlot((short)0, module, false);
                        actor.open(StorePage.open(actor.ref(), BlockModule.getBlockEntity(trial.world, X + index, Y, Z + ROW)));
                    } else if (trial.phase.equals("RemoveTrial")) breakMissing();
                    else restore();
                }
                case 5 -> { if (fit) actor.click(scaled() ? "Rig" : "Controls"); }
                case 10 -> {
                    if (scaled()) actor.click("Belt", 0, false);
                    else actor.click("Arrange");
                }
                case 15 -> { if (!scaled()) actor.click("FitCapacity"); }
                case 20 -> {
                    test(ItemStack.isEmpty(hand.getItemStack((short)0)), "Spend fitting / " + actor.text("Notice"));
                    actor.dismiss();
                    if (!scaled() && index != PRESS)
                        test(Cabinet.toggleLock(trial.world, pos(), actor.ref().getUuid(), pearl()), "Lock a partner sample");
                    pay(pearl(), pearls());
                    pay(supply(), supplies());
                    verifyAmount(store());
                }
            }
            return false;
        }

        private void pay(ItemStack item, int units) {
            var destination = port();
            for (int left = units; left > 0;) {
                int n = Math.min(left, item.getItem().getMaxStack());
                test(destination.insert(item.withQuantity(n), false) == n, "Pay exact native stack " + left);
                left -= n;
            }
        }

        private void verifyAmount(Cabinet saved) {
            test(saved != null && saved.count(0) == pearls() + (index == CHEST ? supplies() : 0)
                && (index == PRESS || index == CHEST || saved.count(1) == supplies()), "Exact paid amount in each front");
            if (!scaled() && index != PRESS) test(saved.locked() && pearl().equals(saved.sample()), "Retain partner sample");
            if (index == PRESS && pearl().getItem().getMaxStack() > 1)
                test(saved.count(2) == pearls() / 81, "High form is a second price for the same units");
        }

        private boolean place() {
            return PretendPlayer.placeHeld(actor.ref().getReference(), new Vector3i(X + index, Y, Z + ROW), RotationTuple.NONE);
        }

        private void breakMissing() {
            test(store() != null && port() == null, "Missing asset closes the entire machine port");
            var drops = new java.util.ArrayList<ItemStack>();
            test(ScatterOnBreak.collect(trial.world, pos(),
                () -> Blocks.place(trial.world, X + index, Y, Z + ROW, "air", UP), drops::add), "Break with absent supplier");
            test(drops.size() == 1 && drops.getFirst().getItemId().equals(KINDS.get(index))
                && Packed.read(drops.getFirst()) == null, "One sealed unavailable store");
            var receipt = drops.getFirst();
            hand.setItemStackForSlot((short)0, receipt, false);
            test(!place() && store() == null && receipt.equals(hand.getItemStack((short)0)), "Decline an unreadable placement");
            test(archive().insert(receipt, false) == 1, "Keep receipt in native storage");
            hand.removeItemStackFromSlot((short)0);
        }

        private void restore() {
            var source = archive();
            var kind = KINDS.get(index);
            var receipt = source.extract(1, item -> kind.equals(item.getItemId()), false);
            var original = Packed.read(receipt);
            verifyAmount(original);
            hand.setItemStackForSlot((short)0, receipt, false);
            test(place() && ItemStack.isEmpty(hand.getItemStack((short)0)) && !store().id().equals(original.id())
                && source.extract(1, item -> kind.equals(item.getItemId()), true) == null, "One fresh paid placement");
            verifyAmount(store());
            var live = port();
            if (!scaled()) {
                // A press has a fixed eight stacks of 64 at its highest 9×9 price.
                // A conventional two-front drawer still uses the item's native stack size.
                int base = index == PRESS ? 8 * 64 * 81 : 16 * pearl().getItem().getMaxStack();
                test(store().capacity(0) == base * 32,
                    "Retain the x32 fitting, expected "+(base*32)+" and found "+store().capacity(0));
                if (index == PRESS) {
                    boolean available = pearl().getItem().getMaxStack() > 1;
                    test(store().capacity(1) == (available ? base*32/9 : 0)
                        && store().capacity(2) == (available ? base*32/81 : 0),
                        "Expose prices only while the original recipe is usable");
                }
            }
            if (pearl().getItem().getMaxStack() == 1 && pearls() > 0)
                test(live.insert(pearl(), false) == 0, "Excess or a retired recipe permits withdrawals only");
            drain(live, pearl(), pearls());
            drain(live, supply(), supplies());
            test(live.extract(1, s -> true, false) == null && store().count(0) == 0
                && (index == CHEST || store().count(1) == 0), "No unpaid sample or duplicate");
        }

        private void drain(ItemPort live, ItemStack expected, int remaining) {
            while (remaining > 0) {
                int n = Math.min(remaining, expected.getItem().getMaxStack());
                var got = live.extract(n, s -> expected.getItemId().equals(s.getItemId()), false);
                test(!ItemStack.isEmpty(got) && got.getQuantity() <= n && expected.withQuantity(got.getQuantity()).equals(got),
                    "Redeem exact metadata and units " + remaining);
                remaining -= got.getQuantity();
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

        static ItemStack scaled(StowageMigration self, ItemStack pearl) {
            var shell = new ItemStack(Pack.IRON);
            var bag = Pack.read(shell);
            var torch = new ItemStack("Furniture_Crude_Torch");
            self.test(bag.fit(new ItemStack("Stowage_Stack_16")) && bag.fit(new ItemStack(Pack.PICKUP))
                && bag.target(pearl, 17) && bag.target(torch, 100), "Install pack scale and two targets");
            for (int n = 0; n < 16; n++)
                self.test(bag.pickup(pearl.withQuantity(17)) == 17 && bag.pickup(torch.withQuantity(100)) == 100,
                    "Pack pickup pays for both variants");
            return bag.write(shell);
        }

        static void checkScaled(StowageMigration self, ItemStack shell, ItemStack pearl, boolean missing) {
            var bag = Pack.read(shell);
            self.test(!ItemStack.isEmpty(shell) && shell.getItemId().equals(Pack.IRON)
                && (missing ? bag == null : bag != null && bag.total(pearl) == 272
                && bag.total(new ItemStack("Furniture_Crude_Torch")) == 1_600 && bag.units(0) == 272
                && bag.items().getItemStack((short)0).getQuantity() == pearl.getItem().getMaxStack()),
                "Fitted Iron Pack honours the saved units and the current stack limit");
            if (!missing) {
                var again = Pack.read(bag.write(shell));
                self.test(again != null && again.id().equals(bag.id()) && again.total(pearl) == 272
                    && again.total(new ItemStack("Furniture_Crude_Torch")) == 1_600, "Same pack and balances after resave");
            }
        }

        static void verify(StowageMigration self, ItemStack shell, ItemStack sample, boolean missing) {
            self.test(!ItemStack.isEmpty(shell) && shell.getItemId().equals(Pack.FIELD),"Saved pack");
            var bag = Pack.read(shell);
            self.test(missing ? bag==null : bag!=null && sample.equals(bag.items().getItemStack((short)5))
                && bag.total(sample)==1, "Loaded pack variant " + sample.getItemId());
        }
    }
}
