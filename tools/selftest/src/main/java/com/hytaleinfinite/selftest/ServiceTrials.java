package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.fluid.FluidPort;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.stowage.Cabinet;
import com.hytaleinfinite.stowage.Pack;
import com.hytaleinfinite.stowage.StorePage;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import org.joml.Vector3i;
import static com.hytaleinfinite.api.world.BlockPos.pack;

/** An independent account, including an optional add-on that only awards points on CraftRecipeEvent.Post. */
final class ServiceTrials {
    private static final int X = 2052, Y = 142, Z = 2052, ID = 862;
    private static final String PUMP = "Stowage_Experience_Pump", PEARL = "Trial_Pearl", TONIC = "Trial_Tonic";
    private final World world;
    private final boolean root, trial = System.getProperty("infinite.test", "").startsWith("stowageInterop");
    private final BiConsumer<Boolean,String> check;
    private PretendPlayer a;
    private ItemContainer bar;
    private boolean joined;
    private int step;
    private ExperienceProvider provider;
    private MachinePermissions.Registration deny;
    private FluidPort old;
    private FluidPort.Balance before;
    private float health;

    ServiceTrials(World world, boolean root, BiConsumer<Boolean,String> check) {
        this.world = world;
        this.root = root;
        this.check = check;
        PeerWorld.prepare(world, X, Y, Z, () -> true);
    }

    private void test(boolean ok, String message) {
        check.accept(ok, "Service trials " + step + " / " + message + (a == null || a.ref() == null ? ""
            : " / " + a.text("Notice") + " / " + a.text("ServiceDetails") + " / " + a.text("WorkRecipe")));
    }
    private void notice(String text) { test(a.text("Notice").contains(text), "Expected " + text); }
    private void join() { a = new PretendPlayer(ID); a.join(); joined = false; }
    private Ref<EntityStore> ref() { return a.ref().getReference(); }
    private int xp() { return provider.points(ref()); }
    private void station(int at) { a.open(StorePage.open(a.ref(), BlockModule.getBlockEntity(world, at, Y, Z))); }
    private void open() { a.open(StorePage.carried(world,a.ref())); }
    private void use() { a.click("ServiceUse"); }
    private void next() { a.click("ServiceMode"); }
    private void block(int x, int y, int z, String id) {
        test(Blocks.place(world,x,y,z,id,Direction.UP), "Place " + id);
    }
    private void stand() {
        test(joined, "Player joined");
        a.keepUp(true);
        Player.setGameMode(ref(), GameMode.Adventure, ref().getStore());
        var hot = ref().getStore().getComponent(ref(),InventoryComponent.Hotbar.getComponentType());
        hot.setActiveSlot((byte)0,ref(),ref().getStore());
        bar = hot.getInventory();
        a.stand(X+.5,Y,Z+2.5);
    }
    private void set(ItemContainer stock, int slot, ItemStack item) {
        if (!stock.setItemStackForSlot((short)slot,item,false).succeeded()) throw new AssertionError("Trial slot " + slot);
    }
    private ItemStack get(int i) { return bar.getItemStack((short)i); }
    private Pack bag() { return Pack.read(get(0)); }
    private long count(String id) { return bag().total(new ItemStack(id)); }
    private ItemStack marked() { return new ItemStack(PEARL).withMetadata("TrialMaker", Codec.STRING, "Coast"); }
    private void kit(String role, ItemStack... inputs) {
        var shell = new ItemStack(Pack.IRON);
        var bag = Pack.read(shell);
        test(bag.fit(new ItemStack(role)), "Fit " + role);
        for (int i=0; i<inputs.length; i++) set(bag.items(),i,inputs[i]);
        set(bar,0,bag.write(shell));
    }
    private String bank() { return trial ? "Trial_Bench" : "Stowage_Field_Cistern"; }
    private FluidPort port() { return FluidLookup.find(world,X,Y-1,Z,Direction.UP); }
    private int rate() { return trial ? 7 : 10; }
    private int start() { return trial ? 211 : 160; }
    private String liquid() { return "InfiniteXP:" + (trial ? "Trial:7" : "Rootstock:10"); }
    private void balance(int n) {
        var tank = port();
        test(xp() == n && tank != null && tank.amount() == (start()-n)*rate()
                && (tank.amount()==0 || liquid().equals(tank.fluid())), "Conserved XP, expected " + n + ", found " + xp());
    }
    private void setup() {
        stand();
        bar.clear();
        provider = ExperienceProvider.current();
        test(root || trial ? provider != null && provider.liquid().id().equals(liquid()) && xp()==0
            : provider == null, "Explicit installed economy only");
        block(X,Y-2,Z,"Rock_Stone");
        for (int i=1; i<=3; i++) {
            block(X+i,Y-1,Z,"Rock_Stone");
            block(X,Y-1,Z+i,"Rock_Stone");
        }
        block(X,Y-1,Z,bank());
        block(X,Y,Z,"Stowage_Iron_Barrel");
        if (trial) block(X+2,Y,Z,"Stowage_Field_Barrel");
    }

    private void award(int t) {
        switch (t) {
            case 0 -> {
                if (trial) {
                    kit("Stowage_Crafting_Grid",marked(),new ItemStack(PEARL,3));
                    set(bar,8,new ItemStack("Trial_Stopper"));
                } else kit(PUMP,new ItemStack("Rootstock_Full_Experience_Capsule"));
                open();
            }
            case 4 -> a.click("Rig");
            case 8 -> a.click(trial ? "WorkOpen" : "ServiceOpen");
            case 12 -> { if (trial) a.type("WorkFind","trial lens"); else next(); }
            case 16 -> { if (trial) a.click("WorkRun"); else a.type("ServiceField","10"); }
            case 20,24 -> {
                if (!trial) use();
                else if (t==20) {
                    test(a.text("WorkRecipe").contains("Trial Lens"), "Native add-on recipe visible");
                    a.click("WorkRun");
                }
            }
            case 40 -> {
                if (trial) {
                    test(xp()==0 && count(PEARL)==3 && count("Trial_Lens")==0, "Cancelled recipe pays neither ingredient nor award");
                    bar.removeItemStackFromSlot((short)8);
                    a.click("WorkRun");
                }
            }
            case 44 -> { if (trial) a.click("WorkRun"); }
            case 84 -> {
                test(xp()==start(),"Earn by craft or full capsule, got " + xp());
                if (trial) test(count("Trial_Lens")==1 && count(PEARL)==0 && bag().total(marked())==1,
                    "Craft uses only plain pearls, marks preserved");
                else test(provider.inspect(bag().items().getItemStack((short)0)).points()==1040, "Capsule pays exactly 160");
                a.dismiss();
                set(bar,6,get(0));
                bar.removeItemStackFromSlot((short)0);
            }
        }
    }

    private int stock() {
        return Cabinet.at(world,pack(X+2,Y,Z)).contents().stream().filter(s -> PEARL.equals(s.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }
    private void overflow(int t) {
        switch (t) {
            case 0 -> {
                var input = ItemLookup.find(world,X+2,Y,Z,Direction.SOUTH);
                for (int i=0; i<26; i++) {
                    var full = new ItemStack("Rock_Stone");
                    int size = full.getItem().getMaxStack();
                    if (input.insert(full.withQuantity(size),false)!=size) throw new AssertionError("Barrel fixture");
                }
                test(input.insert(new ItemStack(PEARL,15),false)==15, "Two spaces for an add-on stack of seventeen");
                set(bar,1,new ItemStack("Stowage_Advanced_Disposal"));
                set(bar,2,new ItemStack(PEARL,7));
                set(bar,3,marked());
                station(X+2);
            }
            case 4 -> a.click("Rig");
            case 8 -> a.click("Belt",1,false);
            case 12 -> a.click("Belt",2,false);
            case 16 -> a.click("RigMode");
            case 20 -> a.click("RigConfig");
            case 24 -> a.click("RigOption0");
            case 28 -> a.click("RigOption5");
            case 32 -> {
                test(a.text("RigReviewRule").contains("Item type") && a.text("RigReviewRule").contains("manual")
                    && a.text("RigOptionHint").contains("overflow") && a.text("Notice").contains("Permanent")
                    && stock()==15 && get(2).getQuantity()==7, "Source, filter and deletion warning before payment");
                a.click("RigOption4");
            }
            case 36 -> a.click("RigExit");
            case 40 -> a.click("Belt",2,false);
            case 44 -> {
                notice("Discarded 5");
                notice("Stored 2");
                test(stock()==17 && ItemStack.isEmpty(get(2)), "Only matching excess discarded");
                a.click("Belt",3,false);
            }
            case 48 -> {
                test(get(3).equals(marked()) && stock()==17, "Broad rule cannot erase custom data");
                a.dismiss();
            }
        }
    }

    private float health(boolean reset) {
        var map = ref().getStore().getComponent(ref(), EntityStatMap.getComponentType());
        int id = DefaultEntityStatTypes.getHealth();
        if (reset) map.setStatValue(id,map.get(id).getMax()*.18f);
        return map.get(id).get() / map.get(id).getMax();
    }
    private String medicine() { return trial ? TONIC : "Potion_Health_Lesser"; }
    private String empty() { return trial ? "Trial_Cup" : "Potion_Empty_Small"; }
    private void dose(int t) {
        switch (t) {
            case 0 -> {
                kit("Stowage_Consumable",new ItemStack(medicine(),2),new ItemStack(trial ? "Trial_Draught" : "Food_Bread"));
                var bag = bag();
                for (int i=2; i<bag.items().getCapacity(); i++) set(bag.items(),i,new ItemStack("Rock_Stone"));
                set(bar,0,bag.write(get(0)));
                health = health(true);
                open();
            }
            case 4,36 -> a.click("Rig");
            case 8,40 -> a.click("ServiceOpen");
            case 12 -> a.click("Cargo",1,false);
            case 16,24,44,48,56 -> use();
            case 20 -> { notice("No eligible"); a.click("Cargo",0,false); }
            case 28 -> {
                notice("space");
                test(count(medicine())==2 && count(empty())==0, "No room for return, no payment");
                a.dismiss();
                var bag = bag();
                bag.items().removeItemStackFromSlot((short)2);
                set(bar,0,bag.write(get(0)));
            }
            case 32 -> open();
            case 52 -> {
                notice("Applied");
                test(count(medicine())==1 && count(empty())==1 && health(false)>health,
                    "Applied native restorative effect and returned one empty vessel");
                health(true);
            }
            case 60 -> {
                notice("Cooldown");
                test(count(medicine())==1 && count(empty())==1, "No consumption during cooldown");
                a.click("ServiceAuto");
            }
            case 64,72 -> a.click("ServiceAuto");
            case 68 -> notice("Enabled");
            case 76 -> { notice("stopped"); a.dismiss(); }
            case 80 -> {
                set(bar,5,get(0));
                bar.removeItemStackFromSlot((short)0);
            }
        }
    }

    /** Use the actual installed root and player chain. No client is present to play a drinking animation. */
    private boolean nativeStart(String potion) {
        var who = ref();
        var store = who.getStore();
        var hot = store.getComponent(who,InventoryComponent.Hotbar.getComponentType());
        set(bar,8,new ItemStack(potion));
        hot.setActiveSlot((byte)8,who,store);
        var manager = store.getComponent(who,InteractionModule.get().getInteractionManagerComponent());
        var type = InteractionType.Secondary;
        var root = RootInteraction.getAssetMap().getAsset(get(8).getItem().getInteractions().get(type));
        var context = InteractionContext.forInteraction(manager,who,type,store);
        var event = new InteractionChainStartEvent(manager.initChain(type,context,root,-1,null,false));
        store.invoke(who,event);
        hot.setActiveSlot((byte)0,who,store);
        test(get(8).equals(new ItemStack(potion)), "Cooldown listener never pays for a native potion");
        bar.removeItemStackFromSlot((short)8);
        return !event.isCancelled();
    }

    private void restrict() {
        deny = MachinePermissions.register(c -> c.world()==world && c.x()==X && c.y()==Y-1 && c.z()==Z
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
    }
    private void replace() {
        old = port();
        before = old.balance(a.ref().getUuid());
        block(X,Y-1,Z,"air");
        block(X,Y-1,Z,bank());
    }
    private void tank(int t) {
        switch (t) {
            case 0 -> {
                set(bar,1,new ItemStack(PUMP));
                station(X);
            }
            case 4 -> a.click("Rig");
            case 8 -> a.click("Belt",1,false);
            case 12 -> a.click("ServiceOpen");
            case 16,20,24,28 -> next();
            case 32 -> use();
            case 36 -> {
                if (!trial && !root) {
                    notice("compatible XP provider");
                    test(port().amount()==0, "Absent integration refuses transfer");
                    a.dismiss();
                    return;
                }
                notice("Review");
                balance(start());
                restrict();
            }
        }
        if (!trial && !root) return;
        switch (t) {
            case 40,48,56,64,72,80,88,92,100,104,112,116,128,132 -> use();
            case 44 -> {
                deny.close();
                balance(start());
                test(port().insert("Water",40,false)==40,"Ordinary fluid accepted by tank");
            }
            case 52 -> {
                notice("different liquid");
                test(xp()==start() && port().extract("Water",40,false)==40, "Water never becomes XP");
                test(port().insert(trial ? "InfiniteXP:Rootstock:10" : "InfiniteXP:Trial:7",77,false)==77, "Other economy");
            }
            case 60 -> {
                notice("different liquid");
                test(xp()==start() && port().extract(port().fluid(),77,false)==77,"Keep currencies separate");
            }
            case 68 -> { notice("Review"); replace(); }
            case 76 -> {
                notice("quote changed");
                test(old.balance(a.ref().getUuid())==null && !old.exchange(a.ref().getUuid(),before,liquid(),1)
                    && !port().exchange(a.ref().getUuid(),before,liquid(),1), "Both stale handle and stale balance refused");
                balance(start());
                a.type("ServiceField","5");
            }
            case 84 -> { notice("Review"); balance(start()); a.type("ServiceField","0"); }
            case 96 -> {
                notice("Applied");
                balance(trial ? 69 : 60);
                test(!provider.exchange(ref(),xp(),0,() -> false), "Payment can be cancelled");
                balance(trial ? 69 : 60);
            }
            case 108 -> {
                balance(trial ? 33 : 0);
                test(trial ? port().capacity()-port().amount()==4 : port().amount()==1600,"Capacity and pulse limits");
            }
            case 120 -> {
                notice("whole point");
                balance(trial ? 33 : 0);
                next();
            }
            case 124 -> a.type("ServiceField","10");
            case 136 -> {
                notice("Applied");
                balance(100);
                next();
            }
            case 140 -> a.type("ServiceField","5");
            case 144,148 -> a.click("ServiceAuto");
            case 152 -> {
                notice("Enabled");
                restrict();
                a.dismiss();
            }
            case 191 -> {
                deny.close();
                balance(100);
                if (trial) {
                    var seal = ItemLookup.find(world,X,Y-1,Z,Direction.DOWN);
                    test(seal.insert(new ItemStack("Trial_Stopper"),false)==1 && port()==null, "Disable external tank");
                }
            }
            case 214 -> {
                if (trial) {
                    var seal = ItemLookup.find(world,X,Y-1,Z,Direction.DOWN);
                    test(xp()==100 && !ItemStack.isEmpty(seal.extract(1,s -> true,false)), "Sealed tank takes no points");
                    balance(100);
                }
            }
            case 249 -> {
                balance(trial ? 50 : 55);
                station(X);
            }
            case 253 -> a.click("Rig");
            case 257 -> a.click("ServiceOpen");
            case 261 -> {
                test(a.text("ServiceAutoText").contains("Stop auto"), "Automatic binding retains exact target");
                a.click("ServiceAuto");
            }
            case 265 -> { notice("stopped"); a.dismiss(); }
        }
    }

    private int reserve() { return trial ? 50 : 55; }
    private int mobile() { return (reserve()-provider.threshold(3))*rate(); }
    private FluidPort portable() { return FluidLookup.find(world,X+1,Y,Z,Direction.SOUTH); }
    private void carried(int t) {
        switch (t) {
            case 0 -> {
                kit(PUMP);
                var bag = bag();
                test(bag.fit(new ItemStack("Stowage_Reservoir")), "Fit paid reservoir");
                set(bar,0,bag.write(get(0)));
                open();
            }
            case 4 -> a.click("Rig");
            case 8 -> a.click("ServiceOpen");
            case 12,16,20,24 -> next();
            case 28 -> a.type("ServiceField","3");
            case 32,36 -> use();
            case 40 -> {
                notice("Applied");
                test(xp()==provider.threshold(3), "Internal paid level target");
                a.dismiss();
            }
            case 44 -> test(PretendPlayer.placeHeld(ref(),new Vector3i(X+1,Y,Z),RotationTuple.NONE),"Place paid pack");
            case 52 -> {
                test(portable()!=null && portable().amount()==mobile() && portable().fluid().equals(liquid()),
                    "External port sees exactly the paid volume");
                test(xp() + (port().amount()+portable().amount())/rate()==start(), "Reserve and both tanks conserved");
            }
        }
    }

    void play(int tick) {
        step = tick;
        if (step>0 && a!=null && !joined) joined=a.hasJoined();
        if (step==0) join();
        if (step==78) setup();
        if ((root || trial) && step>=86 && step<178) award(step-86);
        if (trial && step>=182 && step<235) overflow(step-182);
        if (step>=240 && step<325) dose(step-240);
        if (step==325) {
            test(!nativeStart("Potion_Health_Lesser"), "Paid utility dose blocks a native health chain");
            test(nativeStart("Potion_Stamina_Lesser"), "Distinct stamina chain reserves its native cooldown");
        }
        if (step>=332 && step<602) tank(step-332);
        switch (step) {
            case 604 -> {
                kit("Stowage_Consumable",new ItemStack("Potion_Stamina_Lesser"));
                open();
            }
            case 608 -> a.click("Rig");
            case 612 -> a.click("ServiceOpen");
            case 616 -> next();
            case 620 -> {
                ref().getStore().getComponent(ref(),EntityStatMap.getComponentType())
                    .setStatValue(DefaultEntityStatTypes.getStamina(),1);
                use();
            }
            case 624 -> {
                notice("Cooldown");
                test(count("Potion_Stamina_Lesser")==1 && count("Potion_Empty_Small")==0,
                    "Native action reserves stamina and prevents a second payment");
                a.dismiss();
                set(bar,7,get(0));
                bar.removeItemStackFromSlot((short)0);
            }
        }
        if ((root || trial) && step>=632 && step<698) carried(step-632);
        if (step==700) a.disconnect();
        if (step==722) join();
        if (step==796) {
            stand();
            test((trial || root) ? xp()==provider.threshold(3) : ExperienceProvider.current()==null, "Rejoined saved economy");
            set(bar,0,get(5));
            bar.removeItemStackFromSlot((short)5);
            health(true);
        }
        if (step==853) {
            test(count(medicine())==1 && count(empty())==1, "Stopped permission stays revoked after rejoin");
            var map=ref().getStore().getComponent(ref(), EntityStatMap.getComponentType());
            int id=DefaultEntityStatTypes.getHealth();
            map.setStatValue(id,map.get(id).getMax());
            set(bar,4,new ItemStack(medicine()));
            open();
        }
        switch (step) {
            case 857 -> a.click("Rig");
            case 861 -> a.click("Belt",4,false);
            case 865 -> a.click("ServiceOpen");
            case 869,873 -> a.click("ServiceAuto");
            case 877 -> { notice("Enabled"); a.dismiss(); }
            case 907 -> a.disconnect();
        }
    }

    void resume(int tick) {
        step=1100+tick;
        if (tick>0 && a!=null && !joined) joined=a.hasJoined();
        switch (tick) {
            case 0 -> join();
            case 89 -> { stand(); open(); }
            case 93 -> a.click("Rig");
            case 97 -> a.click("ServiceOpen");
            case 101 -> {
                test(a.text("ServiceAutoText").contains("Stop auto"),"Saved dose consent belongs to this player and fitting");
                a.click("ServiceAuto");
            }
            case 105 -> { notice("stopped"); a.dismiss(); health(true); }
            case 179 -> {
                test(count(medicine())==1 && count(empty())==1 && health(false)<.5f,"Low health after revocation spends nothing");
                a.disconnect();
            }
            case 238 -> test(!saved().getDocument("StowageServices").containsKey("Drink"),
                "Revocation written back to the player save after restart");
        }
    }

    private org.bson.BsonDocument saved() {
        var holder=Universe.get().getPlayerStorage().load(new UUID(0,ID)).orTimeout(5,TimeUnit.SECONDS).join();
        return EntityStore.REGISTRY.getEntityCodec().encode(holder,new ExtraInfo()).asDocument().getDocument("Components");
    }

    void verify() {
        step=1000;
        provider=ExperienceProvider.current();
        var holder=Universe.get().getPlayerStorage().load(new UUID(0,ID)).orTimeout(5,TimeUnit.SECONDS).join();
        var saved=EntityStore.REGISTRY.getEntityCodec().encode(holder,new ExtraInfo()).asDocument().getDocument("Components");
        var services=saved.getDocument("StowageServices");
        test(services.containsKey("Drink") && !services.containsKey("Experience"), "Only the explicitly renewed consent survives restart");
        var hot=holder.getComponent(InventoryComponent.Hotbar.getComponentType()).getInventory();
        test(Pack.read(hot.getItemStack((short)0)).total(new ItemStack(empty()))==1, "Returned container once");
        if (trial) {
            var ledger=saved.getDocument("TrialLessons");
            test(ledger.getNumber("Awards").intValue()==1 && stock()==17 && marked().equals(hot.getItemStack((short)3)),
                "Exactly one award, correct add-on overflow and surviving metadata");
        }
        if (trial || root) {
            int points=saved.getDocument(trial ? "TrialLessons" : "RootstockExperience").getNumber("Points").intValue();
            test(provider!=null && points==provider.threshold(3) && port().amount()==(start()-reserve())*rate()
                && liquid().equals(port().fluid()) && portable().amount()==mobile() && liquid().equals(portable().fluid())
                && (start()-points)*rate()==port().amount()+mobile(),"Player and both XP tanks conserved across restart");
        } else test(provider==null && port().amount()==0,"No implicit economy");
    }
}
