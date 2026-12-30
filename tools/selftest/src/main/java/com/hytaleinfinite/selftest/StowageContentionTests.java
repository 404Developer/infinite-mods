package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ItemPort;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.transport.PipeInteraction;
import com.hytaleinfinite.glyph.GlyphNode;
import com.hytaleinfinite.lattice.Crafting;
import com.hytaleinfinite.lattice.Device;
import com.hytaleinfinite.lattice.ResourceStack;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.NetworkPage;
import com.hytaleinfinite.stowage.NetworkTool;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.pack;

/** Exercise live controllers, buses and competing users at three sizes. All work stays in the test section. */
final class StowageContentionTests {
    private enum Lead { COMPETE, ROVER, TAG, CPU, CLAIM, PIPE }
    private static final Lead[] ORDER = Lead.values();
    private static final int X = 2060, Z = 2060, SAMPLES = 300;
    private static final int FIRST_RACE = 69 + 2*SAMPLES, ROUND = 144;
    static final int PERIOD = FIRST_RACE + ROUND*ORDER.length, RELOAD = 52 + 2*SAMPLES;
    private static final int[] SIZES = {1,64,256};
    private final BiConsumer<Boolean,String> check;
    private final Consumer<String> report;
    private final PretendPlayer user;
    private final World world;
    private final ItemStack bar = new ItemStack("Ingredient_Bar_Copper");
    private final ItemStack fibre = new ItemStack("Ingredient_Fibre");
    private final ItemStack probe = new ItemStack("Ingredient_Bar_Iron");
    private final long[] idle = new long[SAMPLES], busy = new long[SAMPLES], queries = new long[SAMPLES];
    private final java.lang.management.ThreadMXBean timer = ManagementFactory.getThreadMXBean();
    private final StowageControlClock control;
    private long last, cpu, idleCpu, from, middle;
    private int y, size, contacts, idleContacts;
    private ItemContainer belt;
    private String recipe;
    private MachinePermissions.Registration policy;

    StowageContentionTests(World world, PretendPlayer user, BiConsumer<Boolean,String> check, Consumer<String> report, StowageControlClock control) {
        this.control = control;
        this.world = world;
        this.user = user;
        this.check = check;
        this.report = report;
    }

    private static int dx(int index) { return 1 + index%8; }
    private static int dy(int index) { return index/64; }
    private static int dz(int index) { return -(index/8%8); }
    private void test(boolean ok,String message) { check.accept(ok, "A08 x" + size + " " + message); }
    private Device node(int slot) { return Device.at(world,X+slot-8,y,Z-1); }
    private GlyphNode rover() { return GlyphNode.at(world,X,y+1,Z); }
    private ItemPort port(int x, int z) { return ItemLookup.find(world,X+x,y,Z+z,Direction.NORTH); }
    private void place(int x, int height, int z, String id) {
        test(Blocks.place(world,X+x,y+height,Z+z,id,Direction.UP),"Place " + id + " at " + x + "," + height + "," + z);
    }

    private void build() {
        place(0,0,0,Cabinet.CONTROLLER);
        place(0,1,0,"Glyph_Rover");
        place(0,0,1,"Circuitry_Item_Pipe");
        place(0,0,2,"Stowage_Field_Barrel");
        place(-2,-1,1,"Rock_Stone");
        String[] line = {"Creative_Energy_Cell","Drive","Interface","Pattern_Terminal","Pattern_Provider",
            "Assembler","Crafting_Storage_1K","Crafting_Terminal","Storage_Bus"};
        for (int i=0; i<line.length; i++) place(i-8,0,-1,"Lattice_" + line[i]);
        place(-4,1,-1,"Lattice_Controller");
        for (int i=0; i<size; i++) place(dx(i),dy(i),dz(i),"Stowage_Field_Barrel");
    }

    private void link() {
        var ref = user.ref().getReference();
        var hot = ref.getStore().getComponent(ref,InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref,ref.getStore());
        belt = hot.getInventory();
        belt.clear();
        ref.getStore().getComponent(ref,InventoryComponent.Storage.getComponentType()).getInventory().clear();
        belt.setItemStackForSlot((short)0,new ItemStack(NetworkTool.LINK),false);
        user.stand(X-1.5,y,Z+1.5);
        user.open(NetworkPage.open(world,user.ref(),new Vector3i(X,y,Z)));
        var drive = node(1);
        drive.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Item_Cell_1K"),false);
        drive.changed();
        node(8).configure(Direction.SOUTH,null,0,0);
        node(8).access(2,false);
    }

    private void pattern() {
        var encoder = node(3);
        var provider = node(4);
        recipe = MachineRecipes.automatic(BenchType.Crafting).stream().filter(r -> r.getPrimaryOutput()!=null
            && "Stowage_Blank_Fitting".equals(r.getPrimaryOutput().getItemId())).findFirst().orElseThrow().getId();
        encoder.bays().setItemStackForSlot((short)0,new ItemStack("Lattice_Blank_Pattern"),false);
        test(Crafting.encode(encoder,recipe) && Containers.move(encoder.result(),(short)0,provider.bays(),(short)0,1)==1,
            "Encode one fitting on the competition network");
        provider.changed();
        try (var tx = node(1).beginCellTransaction()) {
            test(tx.insert(fibre,2)==2 && tx.count(fibre)==2 && tx.count(bar)==0,"Store two Fibre and no copper");
            tx.commit();
        }
    }

    private long now() {
        return timer.isCurrentThreadCpuTimeSupported() && timer.isThreadCpuTimeEnabled() ? timer.getCurrentThreadCpuTime() : 0;
    }

    private static String p(long[] values, double q) {
        var sorted = values.clone();
        Arrays.sort(sorted);
        return String.format(Locale.ROOT,"%.3f",sorted[(int)Math.ceil(sorted.length*q)-1]/1e6);
    }

    @SuppressWarnings({"unchecked","deprecation"})
    private int bytes() {
        var data = ChunkStore.REGISTRY.getData();
        var type = (com.hypixel.hytale.component.ComponentType<ChunkStore,Cabinet>) data.getComponentType("StowageCabinet");
        var codec = data.getComponentCodec(type);
        int bytes = 0;
        for (int i=-1; i<size; i++) {
            var pos = i<0 ? pack(X,y,Z) : pack(X+dx(i),y+dy(i),Z+dz(i));
            var store = Cabinet.at(world,pos);
            var document = codec.encode(store,new ExtraInfo()).asDocument();
            bytes += new RawBsonDocument(document,new BsonDocumentCodec()).getByteBuffer().remaining();
        }
        return bytes;
    }

    private ItemPort lastMember() {
        int i = size-1;
        return ItemLookup.find(world,X+dx(i),y+dy(i),Z+dz(i),Direction.NORTH);
    }

    private void measure(int step,boolean resume) {
        if (step==0) {
            var mounted = port(0,0).stockSources().size();
            test(mounted==size && node(8).online() && node(7).online() && node(7).network().stored(probe)==0,
                "Mount all " + size + " stores once, found " + mounted);
            // A consumer with no policies can sleep until the next real edit. A preview must be invisible.
            var hub = port(0,0);
            var stamp = hub.stockStamp();
            var member = port(1,0);
            test(stamp != null && !stamp.dynamic() && member.insert(probe,true)==1 && stamp.equals(port(0,0).stockStamp()),
                "Preview leaves the connected store observation unchanged");
            test(member.insert(probe,false)==1 && !stamp.equals(port(0,0).stockStamp()),
                "A paid edit invalidates the controller's observed stamp");
            stamp = port(0,0).stockStamp();
            test(probe.equals(member.extract(1,probe::isStackableWith,false)) && !stamp.equals(port(0,0).stockStamp()),
                "A withdrawal invalidates the next observation");
            policy = MachinePermissions.register(contact -> {
                if (contact.world()==world && contact.y()>=y && contact.y()<y+4 && contact.x()>X && contact.x()<=X+8
                    && contact.z()<=Z && contact.z()>Z-8) contacts++;
                return MachinePermissions.Decision.PASS;
            });
            test(hub.stockStamp().dynamic(),"A live permissions provider keeps active observations dynamic");
            contacts = 0;
            cpu = now();
            from = last = System.nanoTime();
            return;
        }
        long time = System.nanoTime();
        if (step<=SAMPLES) idle[step-1] = time-last;
        else busy[step-SAMPLES-1] = time-last;
        last = time;
        if (step<SAMPLES) return;
        if (step==SAMPLES) {
            middle = time;
            idleContacts = contacts;
            contacts = 0;
            long curr = now();
            idleCpu = curr-cpu;
            cpu = curr;
        }
        // Include every edit, even the final one, in its corresponding busy interval.
        if (step<2*SAMPLES) {
            int index = step-SAMPLES;
            var source = (index&2)==0 ? port(1,0) : lastMember();
            boolean add = (index&1)==0;
            if (add) test(source.insert(probe,false)==1,"One measurement insert");
            else test(probe.equals(source.extract(1,probe::isStackableWith,false)),"One measurement withdrawal");
            long start = System.nanoTime();
            long value = node(7).network().stored(probe);
            queries[index] = System.nanoTime()-start;
            test(value==(add ? 1 : 0),"Catalogue follows this tick's single change " + value);
        } else {
            long busyCpu = now()-cpu;
            policy.close();
            var quiet = control.window(from,middle);
            var active = control.window(middle,time);
            report.accept(String.format(Locale.ROOT,
                "A08 control %s stores=%d frames=%d/%d idle p50/p95=%s/%sms busy=%s/%sms cpuMean=%.3f/%.3fms",
                resume ? "reload" : "new",size,quiet.frames().length,active.frames().length,
                p(quiet.frames(),.5),p(quiet.frames(),.95),p(active.frames(),.5),p(active.frames(),.95),
                quiet.cpuMillis(),active.cpuMillis()));
            report.accept(String.format(Locale.ROOT,
                "A08 %s stores=%d frames=%d idle p50/p95=%s/%sms busy=%s/%sms cpuMean=%.3f/%.3fms catalogue=%s/%sms updates=%d memberPolicies=%d/%d cabinetBson=%d",
                resume ? "reload" : "new",size,SAMPLES,p(idle,.5),p(idle,.95),p(busy,.5),p(busy,.95),
                idleCpu/1e6/SAMPLES,busyCpu/1e6/SAMPLES,p(queries,.5),p(queries,.95),SAMPLES,idleContacts,contacts,bytes()));
            test(contacts>=size,"Policy instrumentation exercised by an active network");
            test(idleContacts<=SAMPLES,"An idle bus and unconfigured pipe must not traverse the full network " + idleContacts);
        }
    }

    private void preview() {
        test(lastMember().insert(bar,false)==1 && node(7).network().stored(bar)==1, "Make one bar available at the far end");
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack(Pack.RESTOCK)) && bag.target(bar,1), "Set the contested bar as the target");
        belt.setItemStackForSlot((short)0,new ItemStack(Pack.TAG),false);
        belt.setItemStackForSlot((short)1,bag.write(shell),false);
        user.open(StorePage.open(user.ref(),BlockModule.getBlockEntity(world,X,y,Z)));
    }

    private void startRover() {
        var rover = rover();
        rover.save(world,"startup.lua","local ok=turtle.suckDown(1) if ok then print('took one') else print('none left') end");
        rover.boot(world,user.ref().getUuid());
    }

    private void startPipe() {
        var result = PipeInteraction.adjust(world,X,y,Z+1,new BlockHit(Direction.NORTH,0,0,-.45));
        var pipe = com.hytaleinfinite.circuitry.transport.ItemPipe.at(world,X,y,Z+1);
        test("circuitry.routing.pull".equals(result) && pipe.pulls(Direction.NORTH) && !pipe.pulls(Direction.SOUTH),
            "Set the controller end to pull and the receiving barrel to accept " + result);
    }

    private void order() {
        var result = Crafting.request(node(7),recipe,1);
        test(result.startsWith("Queued") && Crafting.suspendJob(node(6),true), "Request and hold one order " + result);
    }

    private void startMachines() { startRover(); startPipe(); }

    private void settle(Lead lead) {
        var rover = rover();
        var screen = rover.screen();
        test(screen.contains("took one") || screen.contains("none left"), "Lua must execute a real pull " + screen);
        long fromTag = Pack.read(belt.getItemStack((short)1)).total(bar);
        long fromRover = Containers.stacks(rover.inventory()).stream().filter(bar::isStackableWith).mapToInt(ItemStack::getQuantity).sum();
        long fromPipe = Cabinet.at(world,pack(X,y,Z+2)).contents().stream().filter(bar::isStackableWith)
            .mapToInt(ItemStack::getQuantity).sum();
        var cpu = node(6);
        long fromCpu = cpu.reserved(bar);
        String result = "A08 x" + size + " " + lead + " tag=" + fromTag + " pipe=" + fromPipe + " rover=" + fromRover + " cpu=" + fromCpu;
        report.accept(result);
        test(fromTag+fromPipe+fromRover+fromCpu==1 && node(7).network().stored(bar)==0
            && port(0,0).extract(1,bar::isStackableWith,true)==null, "Exactly one winner " + result);
        test(cpu.reserved(fibre)==2*fromCpu && node(7).network().stored(fibre)==2-2*fromCpu,
            "Unpaid job cannot keep the cell ingredient");
        test(Crafting.cancelJob(cpu) && node(7).network().stored(bar)==fromCpu
            && node(7).network().stored(fibre)==2, "Refund only paid stock once");
        user.dismiss();
        rover.powerOff(world);
        place(0,0,1,"air");
        if (lead==Lead.ROVER) test(fromRover==1,"The earlier Rover kept the bar");
        if (lead==Lead.TAG) test(fromTag==1,"The earlier tag kept the bar");
        if (lead==Lead.CPU) test(fromCpu==1,"The earlier CPU kept the bar");
        if (lead==Lead.PIPE) {
            test(fromPipe==1, "Only the earlier pipe may receive this bar");
            return;
        }
        // Reset only the test inventories once the winner and paid refund have been checked.
        if (fromCpu==1) {
            test(node(7).network().transfer(node(7),ResourceStack.item(bar,1),false,false)==1,
                "Recover the refunded bar once");
        } else if (fromRover==1) rover.inventory().clear();
        else if (fromPipe==1) {
            test(bar.equals(port(0,2).extract(1,bar::isStackableWith,false)), "Collect the pipe delivery once");
        }
        belt.setItemStackForSlot((short)1,null,false);
        test(node(7).network().stored(bar)==0, "Clear the previous round");
    }

    void run(int step,boolean resume) {
        int duration = resume ? RELOAD : PERIOD;
        int index = step/duration;
        int t = step%duration;
        if (t==0) {
            size = SIZES[index];
            y = 207 + 6*index;
            if (!resume) build();
        }
        if (!resume) switch (t) {
            case 8 -> link();
            case 14 -> user.click("Select");
            case 20 -> test(port(0,0).stockSources().size() == size,
                "New controllers discover the entire connected wall before the first bus quote");
            case 27 -> user.dismiss();
            case 53 -> pattern();
        }
        int measure = t-(resume ? 40 : 61);
        if (measure>=0 && measure<=2*SAMPLES) measure(measure,resume);
        if (resume) return;
        int race = t - FIRST_RACE;
        if (race<0 || race>=ROUND*ORDER.length) return;
        var lead = ORDER[race/ROUND];
        switch (race%ROUND) {
            case 0 -> {
                if (race!=0) place(0,0,1,"Circuitry_Item_Pipe");
                preview();
            }
            case 6 -> user.click("Bind");
            case 12 -> user.click("Restock");
            case 18 -> test(user.text("Preview").contains("1 out"),"Last bar in the preview " + user.text("Notice"));
            case 20 -> {
                switch (lead) {
                    case COMPETE -> {
                        if (index==0) order();
                        if (index==1) user.click("Confirm");
                        if (index==2) startMachines();
                    }
                    case ROVER -> startRover();
                    case TAG -> user.click("Confirm");
                    case CPU -> order();
                    case PIPE -> startPipe();
                    case CLAIM -> {
                        int last = size-1;
                        policy = MachinePermissions.register(contact -> contact.world()==world && contact.x()==X+dx(last)
                            && contact.y()==y+dy(last) && contact.z()==Z+dz(last) ? MachinePermissions.Decision.DENY
                            : MachinePermissions.Decision.PASS);
                        test(node(7).network().stored(bar)==0,"Member disappears under a new claim");
                        user.click("Confirm");
                    }
                }
            }
            case 21 -> {
                if (lead==Lead.COMPETE) {
                    if (index!=2) startMachines();
                    if (index==0) user.click("Confirm");
                }
            }
            case 25 -> {
                if (lead==Lead.COMPETE) {
                    if (index==2) user.click("Confirm");
                    if (index!=0) order();
                }
            }
            case 42 -> {
                if (lead==Lead.CLAIM) {
                    try {
                        test(Pack.read(belt.getItemStack((short)1)).total(bar)==0 && node(7).network().stored(bar)==0,
                            "Revocation after preview denied the tag and the storage bus");
                    } finally { policy.close(); }
                    test(node(7).network().stored(bar)==1,"The unpaid bar becomes visible again");
                }
            }
            case 62 -> {
                if (lead==Lead.COMPETE) break;
                if (lead==Lead.PIPE) test(bar.equals(port(0,2).extract(1,bar::isStackableWith,true)),
                    "The pipe delivers before the rivals act");
                if (lead==Lead.ROVER) test(rover().screen().contains("took one"),"Rover can reach the last drawer");
                if (lead==Lead.TAG) test(Pack.read(belt.getItemStack((short)1)).total(bar)==1,
                    "Paid restock before other requests");
                if (lead==Lead.CPU) test(node(6).reserved(bar)==1,"CPU debit before other requests");
                if (lead!=Lead.PIPE) startPipe();
                if (lead!=Lead.ROVER) startRover();
                if (lead!=Lead.CPU) order();
                user.click("Confirm");
            }
            case 76,91 -> user.click("Confirm");
            case 131 -> settle(lead);
        }
    }
}
