package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.Enchantments;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.arcane.Runes;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.arcane.SoulPage;
import com.hytaleinfinite.circuitry.equipment.Equipment;
import java.util.UUID;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.arcane.SoulMachine.*;

final class SoulTests {
    private static final short FIRST = 0;
    private static final short SECOND = 1;
    private static final String SWORD = "Weapon_Sword_Iron";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final UUID owner = UUID.randomUUID();
    private final BeaconTests population;

    SoulTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z + 24;
        this.population = new BeaconTests(test, world, x + 14, y, this.z, owner);
    }

    int schedule() {
        int rate = Math.max(20, world.getTps());
        test.step(0, this::clear);
        test.step(3, this::build);
        test.step(6, this::designs);
        test.step(9, this::start);
        test.step(12, this::captureVault);
        test.step(14, this::illuminated);
        test.step(15, this::precharge);
        test.step(16, this::cage);
        test.step(rate * 2 + 12, this::infused);
        for (int i = 0; i < 120 + rate * 2; i++) {
            test.step(10 + i, () -> station(4).insert(4_000, false));
        }
        test.step(rate * 2 + 20, this::overcharge);
        test.step(rate * 3 + 28, this::awaken);
        test.step(rate * 4 + 40, this::finished);
        return new SoulWorkTests(test, world, x, y, z).schedule(rate * 4 + 45);
    }

    private void clear() {
        for (int dx = 1; dx <= 26; dx++) {
            for (int dy = 4; dy >= -3; dy--) {
                for (int dz = -2; dz <= 3; dz++) {
                    var old = Blocks.type(world, x + dx, y + dy, z + dz);
                    if (old != null && old != BlockType.EMPTY) Blocks.place(world, x + dx, y + dy, z + dz, "air", Direction.UP);
                }
            }
        }
    }

    private void put(int dx, int dy, int dz, String item) { test.place(x + dx, y + dy, z + dz, item, Direction.UP); }
    private SoulMachine station(int dx) { return SoulMachines.at(world, x + dx, y, z); }
    private ArcaneMachine vault() { return ArcaneMachines.at(world, x + 20, y, z); }

    private void build() {
        put(4, 0, 0, CRUCIBLE);
        put(9, 0, 0, INFUSER);
        put(14, 0, 0, BEACON);
        put(21, 1, 1, "Rock_Stone");
        put(20, 0, 0, ArcaneMachines.GRAND);
        put(25, -1, 0, "Soil_Dirt");
        put(25, 0, 0, BLOOM);
        put(2, 0, 0, CRUCIBLE);
        put(1, 0, 0, INFUSER);
    }

    private void designs() {
        test.expect(station(4) != null && station(9).kind() == Kind.INFUSER && station(14).kind() == Kind.BEACON
                && station(25).kind() == Kind.BLOOM, "arcane machines and the crop have real components");
        var sword = new ItemStack(SWORD);
        population.roles();
        test.expect(Runes.accepts(sword) && Runes.preview(Runes.Action.TEMPER, sword) != null,
            "the Rune Loom tempers durable weapons");
        for (var glyph : Glyph.values()) {
            var tool = switch (glyph) {
                case GUARD, FEATHER, EMBER, MIRROR, BREATH, ENDURANCE -> new ItemStack("Armor_Iron_Chest");
                case MEND, HARVEST -> new ItemStack("Tool_Pickaxe_Iron");
                case INDUCTION, SPECIMEN, YIELD -> Equipment.charged(new ItemStack(Equipment.DRILL.id()), 500);
                default -> sword;
            };
            for (int i = 0; i < glyph.normal && tool != null; i++) tool = glyph.raise(tool, false);
            var hyper = tool == null ? null : glyph.raise(tool, true);
            test.expect(hyper != null && glyph.level(hyper) == glyph.normal + 1 && glyph.raise(tool, false) == null
                    && glyph.price(tool, true) > 50, glyph.title + " has a distinct normal cap and supports overcharging");
        }
    }

    private void start() {
        var crucible = station(4);
        var infuser = station(9);
        test.expect(crucible.claim(owner) && infuser.claim(owner) && !infuser.command(UUID.randomUUID(), "Start"),
            "only the owner can run a binding order");
        var source = new Vector3d(x + 4.5, y + .5, z + .5);
        for (int i = 0; i < 6; i++) SoulMachines.collect(world, source);
        test.expect(crucible.souls() == 6 && station(2).souls() == 0 && !SoulMachines.collect(world, new Vector3d(source).add(0, 24, 0)),
            "a death contributes to the nearest collector exactly once within 23 blocks");
        expectSouls(4, 6, 50, 1);
        infuser.setEnergy(5000);
        infuser.input().setItemStackForSlot(FIRST, new ItemStack(SWORD));
        test.expect(infuser.cost() == 6 && infuser.command(owner, "Start"), "start six soul infusion");
        test.expect(vault() != null && vault().claim(owner) && Blocks.spaces(world, x + 20, y, z).length == 32,
            "one Grand Archive claims 32 cells in a 3 by 3 by 4 space");
        long controller = BlockPos.pack(x + 20, y, z);
        for (int dy = -2; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            boolean occupied = dy < 1 || dx == 0 || dz == 0;
            test.expect((Blocks.base(world, x + 20 + dx, y + dy, z + dz) == controller) == occupied,
                "three full layers and a five-cell crown at " + dx + ", " + dy + ", " + dz);
        }
        test.expect("Rock_Stone".equals(Blocks.type(world, x + 21, y + 1, z + 1).getId()),
            "fitting the crown leaves its occupied corner alone");
        var crown = EnergyLookup.find(world, x + 20, y + 1, z, null);
        test.expect(crown != null && crown.getCapacity() == 50_000_000
            && crown.insert(Long.MAX_VALUE, false) == 50_000_000 && crown.extract(Long.MAX_VALUE, false) == 50_000_000
            && crown.getAmount() == 0 && ArcaneMachines.laser(world, x + 20, y + 1, z, 1000, true) == 0,
            "an empty Grand Archive stores, accepts and supplies 50 million E before sample or beam support");
        put(20, 2, 0, "Rock_Crystal_Void_Block");
    }

    private void captureVault() {
        try (var permission = MachinePermissions.register(contact -> owner.equals(contact.builder())
                && contact.world() == world && contact.x() == x + 20 && contact.z() == z
                ? MachinePermissions.Decision.ALLOW : MachinePermissions.Decision.PASS)) {
            test.expect(ArcaneMachines.offer(world, x + 20, y, z, owner)
                    && ArcaneMachines.capture(world, x + 20, y, z, owner), "take a void crystal from the high lid at zero E");
        }
        test.expect(ArcaneMachines.laser(world, x + 20, y + 1, z, 9_100, true) == 9_100
                && ArcaneMachines.laser(world, x + 20, y + 1, z, 9_100, false) == 9_100, "laser input resolves the archive crown");
    }

    private void illuminated() {
        test.expect(vault().getAmount() == 0 && vault().fittedCapacity() >= 250_000_000L,
            "a void crystal sets the full base rating without adding energy");
        ArcaneMachines.laser(world, x + 20, y, z, 9_100, false);
        test.later(1, () -> {
            test.expect(vault().fittedCapacity() == 1_250_000_000_000L, "archive laser support reaches its 5,000 times limit");
            var crown = EnergyLookup.find(world, x + 20, y + 1, z, null);
            long room = 1_250_000_000_000L;
            test.expect(crown != null && crown.insert(Long.MAX_VALUE, true) == room && vault().getAmount() == 0
                && crown.insert(room, false) == room && crown.insert(1, false) == 0
                && crown.extract(Long.MAX_VALUE, true) == 1_250_000_000_000L,
                "a supported archive accepts its full target through the crown and offers it back without truncation");
        });
    }

    private void expectSouls(int dx, int souls, int capacity, int level) {
        var auto = SignalReadings.read(world, x + dx, y, z, SignalReadings.Kind.AUTO);
        var items = SignalReadings.read(world, x + dx, y, z, SignalReadings.Kind.ITEMS);
        test.expect(auto != null && auto.amount() == souls && auto.capacity() == capacity && auto.level() == level
                && items != null && items.kind() == SignalReadings.Kind.ITEMS,
            "an automatic comparator at " + dx + " reads " + souls + "/" + capacity + " souls as " + level
                + " and the separate item channel remains available · " + auto);
    }

    private void precharge() {
        var beacon = station(14);
        var where = new Vector3d(x + 14.5, y + .5, z + .5);
        test.expect(beacon.claim(owner) && beacon.command(owner, "Start") && SoulMachines.collect(world, where)
                && beacon.souls() == 1 && beacon.sample() == null && beacon.capacity() == 100_000,
            "an authorized beacon can bank a soul before receiving a specimen");
        var info = new ExtraInfo();
        var saved = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(beacon, info), info).clone();
        test.expect(saved.souls() == 1 && saved.running() && saved.owner(owner), "an empty beacon saves its precharge");
        beacon.input().setItemStackForSlot(FIRST, new MobContainer.Imprint("Chicken", 2, 2, 4).item());
        test.expect(SoulMachines.collect(world, where) && beacon.souls() == 2 && beacon.capacity() == 4,
            "a missing cage prevents spawning but permits collecting up to the specimen's price");
        expectSouls(14, 2, 4, 7);
    }

    private void cage() {
        var beacon = station(14);
        var sample = new MobContainer.Imprint("Chicken", 2, 2, 4);
        test.expect(beacon.claim(owner) && sample.equals(MobContainer.sample(sample.item()))
                && !SoulMachines.cage(world, x + 14, y, z, sample), "a creature imprint retains the cage dimensions and price");
        for (int dx = 13; dx <= 14; dx++) for (int dy = -2; dy < 0; dy++) for (int dz = -1; dz <= 0; dz++) put(dx, dy, dz, CAGE);
        test.expect(SoulMachines.cage(world, x + 14, y, z, sample), "all eight cells complete the sample cage");
        beacon.input().setItemStackForSlot(FIRST, sample.item());
        beacon.input().setItemStackForSlot(SECOND, new ItemStack(BLOOM, 3 - beacon.souls()));
        beacon.command(owner, "Start");
    }

    private void infused() {
        var infuser = station(9);
        test.expect(Glyph.EDGE.level(infuser.output().getItemStack(FIRST)) == 1 && station(4).souls() == 0
                && infuser.getAmount() == 5000 - 6 * 512, "infusion settles six individual energy and soul steps");
        test.expect(station(14).souls() == 3 && station(14).cost() == 4 && station(14).input().getItemStack(SECOND) == null,
            "a complete cage accepts plant souls and waits for the exact price");
        expectSouls(14, 3, 4, 11);
        test.expect(vault().getAmount() == 1_250_000_000_000L && vault().getCapacity() == vault().getAmount(),
            "a charged archive retains an optical reserve after the beam ends");
        var store = EnergyLookup.find(world, x + 20, y, z, null);
        test.expect(store != null && store.extract(Long.MAX_VALUE, true) == 250_000_000L
            && store.extract(50_000_000L, false) == 50_000_000L && store.extract(Long.MAX_VALUE, false) == 200_000_000L
            && store.extract(1, false) == 0 && store.insert(50_000_000L, true) == 50_000_000L
            && store.insert(Long.MAX_VALUE, false) == 250_000_000L && store.insert(1, false) == 0
            && store.getAmount() == 1_250_000_000_000L,
            "without the beam, the retained reserve recharges at the void crystal's 250 million E/t in each direction");
        test.expect(Blocks.place(world, x + 20, y, z, "air", Direction.UP), "remove the archive body");
    }

    private void overcharge() {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            var block = Blocks.type(world, x + 20 + dx, y + 1, z + dz);
            test.expect(dx == 1 && dz == 1 ? "Rock_Stone".equals(block.getId()) : block == BlockType.EMPTY,
                "removing the archive retracts just its own crown at " + dx + ", " + dz);
        }
        var crucible = station(4);
        var item = new ItemStack(SWORD);
        for (int level = 0; level < Glyph.EDGE.normal; level++) item = Glyph.EDGE.raise(item, false);
        crucible.input().setItemStackForSlot(FIRST, item);
        crucible.input().setItemStackForSlot(SECOND, new ItemStack(ArcaneMachine.CRYSTAL));
        int cost = crucible.cost();
        for (int i = 0; i < cost; i++) SoulMachines.collect(world, new Vector3d(x + 4.5, y + .5, z + .5));
        var extra = new ExtraInfo();
        var copy = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(crucible, extra), extra);
        test.expect(cost > 50 && copy.souls() == cost && copy.capacity() > 50 && copy.owner(owner)
                && copy.cost() == cost && crucible.command(owner, "Start"), "continuous power expands the saved soul store");
    }

    private void awaken() {
        var crucible = station(4);
        test.expect(Glyph.EDGE.level(crucible.output().getItemStack(FIRST)) == 6
            && crucible.souls() == 0 && crucible.input().isEmpty(), "a paid crucible binding exceeds the sword's normal rank");
        crucible.output().removeItemStackFromSlot(FIRST);
        crucible.input().setItemStackForSlot(FIRST, new ItemStack(MobContainer.ITEM));
        crucible.input().setItemStackForSlot(SECOND, new ItemStack(PHASE));
        for (int i = 0; i < 50; i++) SoulMachines.collect(world, new Vector3d(x + 4.5, y + .5, z + .5));
        test.expect(crucible.choose(owner, 0, Mode.AWAKEN) && crucible.command(owner, "Start"), "start awakening");
    }

    private void finished() {
        var crucible = station(4);
        var rare = crucible.output().getItemStack(FIRST);
        test.expect(!ItemStack.isEmpty(rare) && rare.isValid() && rare.getItemId().equals(MobContainer.INTELLIGENCE)
                && crucible.souls() == 0 && crucible.input().isEmpty(), "awakening consumes the empty shell, phase crystal and 50 souls");
        put(13, -1, -1, "air");
        test.expect(!SoulMachines.cage(world, x + 14, y, z, station(14).sample()), "a missing frame interrupts the unattended cage");
    }

    void use(PretendPlayer player, Runnable done) {
        player.stand(x + 25.5, y, z + 2.5);
        // Other visitors can take long enough for the flower to ripen on its own.
        if (station(25).progress() == 7) {
            test.expect(!SoulMachines.growBloom(world, x + 25, y, z, 1, true)
                    && SoulMachines.harvest(world, x + 25, y, z, player.ref()) && station(25).progress() == 0,
                "a naturally ripe flower refuses fertilizer and can be picked before the next growth cycle");
        }
        int age = station(25).progress();
        test.expect(SoulMachines.growBloom(world, x + 25, y, z, 7, true) && station(25).progress() == age
                && SoulMachines.growBloom(world, x + 25, y, z, 7, false) && station(25).progress() == 7,
            "a fertilizer preview leaves the crop intact and a paid growth cycle ripens the flower");
        put(24, 0, 0, CRUCIBLE);
        test.later(3, () -> flower(player, done));
    }

    private void flower(PretendPlayer player, Runnable done) {
        var pos = new Vector3i(x + 25, y, z);
        var nearest = station(24);
        int others = station(4).souls() + station(14).souls();
        try (var guard = BreakGuard.protect(world, pos)) {
            test.expect(!SoulMachines.harvest(world, pos.x, y, z, player.ref()) && station(25).progress() == 7
                    && guard.denied() == 1 && nearest.souls() == 0,
                "a refused harvest leaves a ripe flower and pays no soul");
        }
        test.expect(SoulMachines.harvest(world, pos.x, y, z, player.ref()) && station(25).progress() == 0
                && !SoulMachines.harvest(world, pos.x, y, z, player.ref()) && nearest.souls() == 1,
            "one harvest resets a ripe flower and supplies exactly one soul to its nearest collector");
        SoulMachines.growBloom(world, pos.x, y, z, 7, false);
        try (var guard = BreakGuard.protect(world, pos)) {
            breakFlower(player, pos);
            test.expect(guard.denied() == 1 && station(25).progress() == 7 && nearest.souls() == 1,
                "a real block break veto keeps the mature flower and its soul");
        }
        test.later(3, () -> {
            test.expect(nearest.souls() == 1, "a vetoed flower break cannot pay on a later tick");
            breakFlower(player, pos);
            test.later(3, () -> {
                test.expect(Blocks.type(world, pos.x, y, z) == BlockType.EMPTY && nearest.souls() == 2
                        && station(4).souls() + station(14).souls() == others,
                    "a successful mature flower break supplies exactly one nearby soul");
                put(25, 0, 0, BLOOM);
                test.later(3, () -> {
                    breakFlower(player, pos);
                    test.later(3, () -> {
                        test.expect(Blocks.type(world, pos.x, y, z) == BlockType.EMPTY && nearest.souls() == 2,
                            "breaking an immature flower pays nothing");
                        put(24, 0, 0, "air");
                        open(player, done);
                    });
                });
            });
        });
    }

    private void breakFlower(PretendPlayer player, Vector3i pos) {
        var ref = player.ref().getReference();
        var tool = new ItemStack("Tool_Pickaxe_Iron");
        BlockHarvestUtils.performBlockDamage(ref, ref, new Vector3i(pos), tool, tool.getItem().getTool(), null,
            false, 100f, 0, false, Blocks.sectionRef(world, pos.x, pos.y, pos.z), ref.getStore(), world.getChunkStore().getStore());
    }

    private void open(PretendPlayer player, Runnable done) {
        player.stand(x + 2.5, y, z + 2.5);
        var page = SoulPage.placed(player.ref(), BlockModule.getBlockEntity(world, x + 2, y, z));
        if (!test.expect(page != null, "open a Soul Crucible as its first user")) {
            done.run();
            return;
        }
        player.open(page);
        test.later(4, () -> player.click("Choice1"));
        test.later(9, () -> {
            test.expect(player.text("Selection").contains("Volley"), "the crucible screen cycles the selection");
            var book = new ItemStack(Enchantments.BOOK).withMetadata("CircuitryBookDesign", Codec.STRING, "circuitry:edge")
                .withMetadata("CircuitryBookRank", Codec.INTEGER, 5);
            var rig = station(2);
            rig.input().setItemStackForSlot(SECOND, book);
            test.expect(rig.input().setItemStackForSlot(FIRST, new ItemStack(PHASE)).succeeded()
                    && rig.cost() == 2, "a full book can bind a single non-equipment material as the target");
        });
        test.later(15, () -> {
            test.expect("To max".equals(player.text("Choice0Text")) && "Overcharge".equals(player.text("Choice1Text")),
                "a full book exposes both binding orders on the real screen");
            player.click("Choice0");
        });
        test.later(20, () -> {
            test.expect(station(2).ranks() == Ranks.MAX, "the owner selects a normal-limit book order");
            player.click("Choice1");
        });
        test.later(25, () -> {
            test.expect(station(2).ranks() == Ranks.OVERCHARGE && player.text("Detail").contains("consumes"),
                "the owner sees the warning before spending a book");
            player.click("Choice2");
        });
        test.later(30, () -> {
            test.expect(station(2).ranks() == Ranks.ONE, "Bind returns to one rank without starting a paid operation");
            station(2).input().clear();
            player.click(BlockScreen.CLOSE);
        });
        test.later(35, () -> new RuneSelectionTests(test, world, player, new Vector3i(x + 1, y, z), station(2),
            () -> capture(player, done)).run());
    }

    private void capture(PretendPlayer player, Runnable done) {
        var ref = player.ref().getReference();
        var store = ref.getStore();
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var rotation = new Rotation3f(head.getRotation());
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        var saved = bar.getInventory().getItemStack(slot);
        if (active < 0) bar.setActiveSlot((byte) slot, ref, store);
        bar.getInventory().setItemStackForSlot(slot, new ItemStack(MobContainer.ITEM), false);
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        player.stand(x + 6.5, y, z + 2.5);
        head.setRotation(new Rotation3f());
        var look = TargetUtil.getLook(ref, store);
        var point = new Vector3d(look.getPosition()).fma(2.2, look.getDirection()).sub(0, .25, 0);
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, point, new Rotation3f());
        int initial = station(4).souls();
        test.later(3, () -> {
            if (bird != null && bird.first().isValid()) {
                store.getComponent(bird.first(), TransformComponent.getComponentType()).setPosition(point);
                population.prepare(bird.first());
            }
            test.expect(bird != null && MobContainer.capture(world, player.ref())
                    && MobContainer.sample(bar.getInventory().getItemStack(slot)) != null,
                "a real server ray captures a live creature and returns an imprint");
            population.save(bar.getInventory().getItemStack(slot));
        });
        test.later(12, () -> {
            test.expect(station(4).souls() == initial + 1, "a real creature death delivers one soul to the nearest crucible");
            new CarrierTests(test, world, player, bar, slot).run(() -> {
                if (ItemStack.isEmpty(saved)) bar.getInventory().removeItemStackFromSlot(slot, false);
                else bar.getInventory().setItemStackForSlot(slot, saved, false);
                if (active < 0) bar.setActiveSlot(active, ref, store);
                head.setRotation(rotation);
                if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
                unattended(done);
            });
        });
    }

    private void unattended(Runnable done) {
        var config = world.getWorldConfig();
        boolean spawning = config.isSpawningNPC(), frozen = config.isAllNPCFrozen();
        var low = new Vector3d(x + 9, y - 6, z - 5);
        var high = new Vector3d(x + 20, y + 6, z + 6);
        var before = Creatures.touching(world, low, high);
        var beacon = station(14);
        put(13, -1, -1, CAGE);
        beacon.input().setItemStackForSlot(SECOND, new ItemStack(BLOOM));
        int wait = Math.max(world.getTps(), 18);
        test.later(wait, () -> {
            config.setSpawningNPC(spawning);
            config.setIsAllNPCFrozen(frozen);
        });
        config.setSpawningNPC(true);
        config.setIsAllNPCFrozen(false);
        test.later(wait + 1, () -> {
            var store = world.getEntityStore().getStore();
            var born = Creatures.touching(world, low, high).stream()
                .filter(r -> r.isValid() && !before.contains(r))
                .filter(r -> {
                    var npc = store.getComponent(r, NPCComponent.getComponentType());
                    return npc != null && npc.getRoleName().equals("Chicken");
                }).toList();
            test.expect(born.size() == 1 && beacon.souls() == 0 && beacon.state() == State.DONE
                    && !beacon.running() && beacon.sample() != null,
                "a valid cage spawns once and keeps the imprint while its owner is offline · " + beacon.state());
            for (var bird : born) store.removeEntity(bird, RemoveReason.REMOVE);
            population.begin(() -> {
                clear();
                done.run();
            });
        });
    }
}
