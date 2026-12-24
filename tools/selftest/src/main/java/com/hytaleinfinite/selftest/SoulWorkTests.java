package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.Enchantments;
import com.hytaleinfinite.circuitry.arcane.Glyph;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import java.util.UUID;
import org.bson.BsonString;
import org.joml.Vector3d;

import static com.hytaleinfinite.circuitry.arcane.SoulMachine.*;

/** Real work orders with a second provider, an ordinary book and a protected overload test. */
final class SoulWorkTests {
    private static final short TARGET = 0, MATERIAL = 1;
    private static final String PICK = "Tool_Pickaxe_Iron";
    private static final String SWORD = "Weapon_Sword_Iron";
    private static final String DESIGN = "selftest:glimmer";
    private static final String RANK = "SelfTestGlimmer";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final UUID owner = UUID.randomUUID();
    private final UUID librarian = UUID.randomUUID();
    private MachinePermissions.Registration claim;
    private Enchantments.Registration design, books;
    private ItemStack original;
    private Ref<EntityStore> exposed, sheltered;

    SoulWorkTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    int schedule(int start) {
        int rate = Math.max(20, world.getTps());
        int bind = start + 15 + 6 * rate;
        test.step(start, this::build);
        test.step(start + 4, this::credentials);
        for (int i = 5; i <= 14; i++) test.step(start + i, () -> {
            for (int dx : new int[]{16, 20, 24}) station(dx).insert(100, false);
        });
        for (int i = start + 5; i < bind + 4 * rate; i++) test.step(i, () -> {
            station(10).insert(2_500, false);
            station(11).insert(2_500, false);
        });
        test.step(start + 15, this::start);
        test.step(start + 32, this::warning);
        for (int i = 33; i <= 90; i++) test.step(start + i, () -> {
            if (station(24) != null) station(24).insert(40, false);
        });
        test.step(start + 70, () -> {
            exposed = bird(19);
            sheltered = bird(21);
        });
        test.step(start + 88, this::blast);
        test.step(start + 15 + 2 * rate, this::gear);
        test.step(bind, this::bind);
        test.step(bind + rate + 4, this::overcharge);
        test.step(bind + 2 * rate + 8, this::otherBook);
        test.step(bind + 3 * rate + 12, this::finish);
        return bind + 4 * rate + 1;
    }

    private void put(int dx, int dy, String id) { test.place(x + dx, y + dy, z, id, Direction.UP); }
    private SoulMachine station(int dx) { return SoulMachines.at(world, x + dx, y, z); }

    private void build() {
        for (int dx : new int[]{6, 8}) put(dx, 0, INFUSER);
        for (int dx : new int[]{10, 11, 12, 16, 20, 24}) put(dx, 0, CRUCIBLE);
        for (int dx : new int[]{19, 21}) put(dx, 0, "Rock_Stone");
        put(20, -2, "Rock_Stone");
        claim = MachinePermissions.register(c -> c.world() == world && owner.equals(c.builder())
            && c.action().equals(CRUCIBLE) && (c.kind() == MachinePermissions.Kind.ATTACK || c.y() == y)
            && c.z() == z && (c.x() == x + 16 || c.x() == x + 21)
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        design = Enchantments.register(new Enchantments.Design(DESIGN, "Glimmer", "A test spark.", 1, 1,
            item -> PICK.equals(item.getItemId()), SoulWorkTests::rank,
            (item, level) -> item.withMetadata(RANK, Codec.INTEGER, level)));
        books = Enchantments.registerBook("Deco_Scroll", item -> new Enchantments.Stored(DESIGN, 1));
    }

    private static int rank(ItemStack item) {
        Integer value = ItemStack.isEmpty(item) ? null : item.getFromMetadataOrNull(RANK, Codec.INTEGER);
        return value == null ? 0 : value;
    }

    private void credentials() {
        for (int dx : new int[]{6, 8, 10, 16, 20, 24}) station(dx).claim(owner);
        var extra = new ExtraInfo();
        var old = SoulMachine.CODEC.encode(station(6), extra).asDocument();
        old.put("Glyph", new BsonString("MEND"));
        test.expect(SoulMachine.CODEC.decode(old, extra).enchantment().title().equals("Mend"),
            "a legacy controller retains its selected glyph");
        old.put("Glyph", new BsonString("missing:later"));
        var unknown = SoulMachine.CODEC.decode(old, extra);
        test.expect(unknown.enchantment() == null && unknown.cost() == 0 && unknown.choose(owner, 1, Mode.BIND)
                && unknown.enchantment() != null, "an absent provider pauses work and allows manual reselection");
        for (int i = 0; i < Enchantments.choices().size() && !station(6).enchantment().id().equals(DESIGN); i++) {
            station(6).choose(owner, 1, Mode.BIND);
        }
        var save = SoulMachine.CODEC.encode(station(6), extra);
        test.expect(SoulMachine.CODEC.decode(save, extra).enchantment().id().equals(DESIGN),
            "a controller retains the exact third-party selection on disk");
        station(8).choose(owner, Glyph.MEND.ordinal(), Mode.BIND);
        var damaged = new ItemStack(Enchantments.BOOK).withMetadata("CircuitryBookRank", Codec.STRING, "missing");
        var preview = station(8).clone();
        preview.input().setItemStackForSlot(TARGET, damaged);
        test.expect(Enchantments.stored(damaged) == null && preview.cost() == 0
            && damaged.equals(preview.input().getItemStack(TARGET)), "a malformed book cannot be charged as a blank book");
        original = new ItemStack(SWORD).withMetadata("SelfTestBlast", Codec.STRING, "once");
        for (int dx : new int[]{16, 20}) station(dx).input().setItemStackForSlot(TARGET, original);
    }

    private void fill(int dx, int souls) {
        var where = new Vector3d(x + dx + .5, y + .5, z + .5);
        for (int i = station(dx).souls(); i < souls; i++) SoulMachines.collect(world, where);
        test.expect(station(dx).souls() == souls, "store " + souls + " souls in crucible " + dx);
    }

    private void start() {
        for (int dx : new int[]{12, 11}) {
            var rig = station(dx);
            var book = new ItemStack(Enchantments.BOOK).withMetadata("CircuitryBookDesign", Codec.STRING, "circuitry:edge")
                .withMetadata("CircuitryBookRank", Codec.INTEGER, 5);
            var mode = dx == 12 ? "Max" : "Overcharge";
            rig.claim(librarian);
            fill(dx, 30);
            rig.input().setItemStackForSlot(TARGET, new ItemStack(SWORD));
            rig.input().setItemStackForSlot(MATERIAL, book);
            test.expect(!rig.command(owner, mode) && rig.command(librarian, mode)
                    && rig.command(librarian, "Start") && !rig.command(librarian, mode),
                "only the owner can request " + mode + " before a book order starts");
        }
        for (int dx : new int[]{16, 20, 24}) fill(dx, 51);
        fill(10, 33);
        var book = new ItemStack(Enchantments.BOOK);
        for (int dx : new int[]{6, 8}) {
            var station = station(dx);
            station.setEnergy(50_000);
            test.expect(station.input().setItemStackForSlot(TARGET, book).succeeded() && station.command(owner, "Start"),
                "inscribe a blank Rune Book on " + dx);
        }
        test.expect(station(6).cost() == 6 && station(8).cost() == 21, "both providers price book ranks exactly like gear");
    }

    private void warning() {
        var live = station(6);
        var interrupted = live.clone();
        var costBefore = interrupted.getAmount();
        interrupted.input().setItemStackForSlot(TARGET, new ItemStack(PICK));
        var swapped = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(interrupted, new ExtraInfo()), new ExtraInfo());
        test.expect(live.progress() > 0 && swapped.progress() == 0 && interrupted.clone().progress() == 0
                && swapped.getAmount() == costBefore && PICK.equals(swapped.input().getItemStack(TARGET).getItemId()),
            "swapping a partly inscribed book before unload cannot transfer its progress to a different item");
        var order = station(11);
        var port = ItemLookup.find(world, x + 11, y, z, Direction.SOUTH);
        test.expect(port != null && !port.canExtract() && order.command(librarian, "Pipes")
                && port.extract(1, s -> true, false) == null && order.command(librarian, "Pipes"),
            "a filtered side connection cannot take a reserved book or sword while binding");
        var stored = SoulMachine.CODEC.encode(live, new ExtraInfo());
        var provider = live.enchantment();
        design.close();
        try {
            var restored = SoulMachine.CODEC.decode(stored, new ExtraInfo());
            test.expect(restored.enchantment() == null && restored.running() && live.progress() > 0
                && restored.progress() == live.progress() && restored.getAmount() == live.getAmount()
                && restored.input().getItemStack(TARGET).equals(live.input().getItemStack(TARGET)),
                "loading without the provider retains all paid infusion steps, the book and remaining energy");
        } finally {
            design = Enchantments.register(provider);
        }
        for (int dx : new int[]{16, 20, 24}) {
            var station = station(dx);
            var info = new ExtraInfo();
            var saved = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(station, info), info);
            test.expect(station.overloadTicks() > 0 && saved.overloadTicks() == station.overloadTicks(),
                "the overload countdown survives a save on " + dx);
        }
    }

    private Ref<EntityStore> bird(int dx) {
        var store = world.getEntityStore().getStore();
        var at = new Vector3d(x + dx + .5, y + 1.01, z + .5);
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, at, new Rotation3f());
        if (bird == null) return null;
        var ref = bird.first();
        for (int tick = 1; tick < 17; tick++) test.later(tick, () -> {
            if (ref.isValid()) store.getComponent(ref, TransformComponent.getComponentType()).setPosition(at);
        });
        return ref;
    }

    private float health(Ref<EntityStore> bird) {
        if (bird == null || !bird.isValid()) return -1;
        var hp = bird.getStore().getComponent(bird, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
        return hp.get() / hp.getMax();
    }

    private void blast() {
        claim.close();
        float hit = health(exposed), safe = health(sheltered);
        test.expect(hit > 0 && hit < 1 && safe == 1, "the blast deals real damage only outside the claim · " + hit + " / " + safe);
        if (exposed != null && exposed.isValid()) exposed.getStore().removeEntity(exposed, RemoveReason.REMOVE);
        if (sheltered != null && sheltered.isValid()) sheltered.getStore().removeEntity(sheltered, RemoveReason.REMOVE);
        test.expect(station(16) != null && station(16).souls() == 50 && station(16).overloadTicks() == 0
            && original.equals(station(16).input().getItemStack(TARGET)), "a denied explosion vents safely with its item intact");
        test.expect(station(20) == null && Blocks.isClear(Blocks.type(world, x + 20, y, z))
            && Blocks.isClear(Blocks.type(world, x + 19, y, z))
            && "Rock_Stone".equals(Blocks.type(world, x + 21, y, z).getId()),
            "an unstable crucible explodes after the countdown and respects the protected side of the blast");
        int items = 0;
        for (var ref : DroppedItems.within(world, new Vector3d(x + 16, y - 8, z - 4), new Vector3d(x + 24, y + 4, z + 4))) {
            var item = ref.getStore().getComponent(ref, ItemComponent.getComponentType());
            if (item != null && original.equals(item.getItemStack())) items++;
        }
        test.expect(items == 1, "the blast drops exactly one copy of the stored item, got " + items);
        test.expect(station(24) != null && station(24).overloadTicks() == 0 && station(24).souls() == 51,
            "restoring power during the warning preserves the machine and its excess souls");
        put(24, 0, "air");
    }

    private void gear() {
        var rig = station(11);
        var loaded = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(rig, new ExtraInfo()), new ExtraInfo()).clone();
        int rank = Glyph.EDGE.level(loaded.input().getItemStack(TARGET));
        test.expect(rank >= 1 && rank <= 2 && loaded.running() && loaded.output().isEmpty()
                && loaded.ranks() == Ranks.OVERCHARGE
                && loaded.souls() == 30 - rank * (rank + 1) && loaded.progress() == rig.progress(),
            "a saved multirank order carries exactly one partially enchanted sword and the remaining souls");
        var infuser = station(6);
        var book = infuser.output().getItemStack(TARGET);
        var info = new ExtraInfo();
        var copy = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(infuser, info), info);
        test.expect(new Enchantments.Stored(DESIGN, 1).equals(Enchantments.stored(copy.output().getItemStack(TARGET)))
            && infuser.getAmount() == 50_000 - 6 * 512, "a provider's inscribed book survives machine reload");
        infuser.output().removeItemStackFromSlot(TARGET);
        station(10).input().setItemStackForSlot(MATERIAL, book);
        infuser.input().setItemStackForSlot(TARGET, new ItemStack(PICK));
        infuser.command(owner, "Start");
    }

    private void bind() {
        var ordinary = station(12);
        var beyond = station(11);
        test.expect(Glyph.EDGE.level(ordinary.output().getItemStack(TARGET)) == 5 && !ordinary.running()
                && ordinary.souls() == 0 && ordinary.input().getItemStack(MATERIAL) != null,
            "the maximum order raises an untouched sword to rank five for 30 souls without spending the book");
        var port = ItemLookup.find(world, x + 12, y, z, Direction.SOUTH);
        var full = ordinary.input().getItemStack(MATERIAL);
        test.expect(port != null && full != null && !port.canExtract() && ordinary.command(librarian, "Pipes")
                && !port.outputsOnly().canExtract() && port.outputsOnly().extract(1, s -> true, false) == null
                && full.equals(port.extract(1, full::equals, true)) && full.equals(port.extract(1, full::equals, false))
                && port.extract(1, full::equals, false) == null && ordinary.input().isEmpty()
                && Glyph.EDGE.level(ordinary.output().getItemStack(TARGET)) == 5
                && ordinary.command(librarian, "Pipes") && !port.canExtract(),
            "only an enabled filtered side recovers the reusable book without touching the result");
        test.expect(Glyph.EDGE.level(beyond.input().getItemStack(TARGET)) == 5 && beyond.souls() == 0
                && beyond.running() && beyond.output().isEmpty() && beyond.cost() == 88,
            "overcharge waits at the normal limit for the full sixth-rank price");
        fill(11, 88);
        var crucible = station(10);
        test.expect(new Enchantments.Stored("circuitry:mend", 1).equals(Enchantments.stored(station(8).output().getItemStack(TARGET)))
            && station(8).getAmount() == 50_000 - 21 * 512, "the built-in Mend glyph can be written into a full book");
        test.expect(rank(station(6).output().getItemStack(TARGET)) == 1 && crucible.souls() == 0,
            "the Infuser writes into provider-owned gear metadata at the right soul cost");
        fill(10, 2);
        crucible.input().setItemStackForSlot(TARGET, new ItemStack(SWORD));
        test.expect(crucible.cost() == 2 && crucible.command(owner, "Start"), "a full book can enchant an incompatible target");
    }

    private void overcharge() {
        var beyond = station(11);
        test.expect(Glyph.EDGE.level(beyond.output().getItemStack(TARGET)) == 6 && !beyond.running()
                && beyond.souls() == 0 && beyond.input().isEmpty(),
            "the overcharge order spends one book on the sixth rank and produces just one sword");
        var crucible = station(10);
        var gear = crucible.output().getItemStack(TARGET);
        test.expect(rank(gear) == 1 && crucible.souls() == 0 && !ItemStack.isEmpty(crucible.input().getItemStack(MATERIAL)),
            "ordinary binding keeps the full book");
        crucible.output().removeItemStackFromSlot(TARGET);
        crucible.input().setItemStackForSlot(TARGET, gear);
        test.expect(crucible.cost() == 60 && crucible.command(owner, "Start"), "overcharge uses the next provider rank");
        fill(10, 60);
    }

    private void otherBook() {
        var crucible = station(10);
        test.expect(rank(crucible.output().getItemStack(TARGET)) == 2 && crucible.souls() == 0 && crucible.input().isEmpty(),
            "overcharging consumes the book and writes a rank beyond the provider's ordinary limit");
        crucible.output().removeItemStackFromSlot(TARGET);
        crucible.input().setItemStackForSlot(TARGET, new ItemStack("Rock_Stone"));
        test.expect(crucible.input().setItemStackForSlot(MATERIAL, new ItemStack("Deco_Scroll")).succeeded()
                && crucible.cost() == 2 && crucible.command(owner, "Start"), "register a second provider's enchanted scroll");
        fill(10, 2);
    }

    private void finish() {
        var crucible = station(10);
        var item = crucible.output().getItemStack(TARGET);
        test.expect(rank(item) == 1 && item.getItemId().equals("Rock_Stone") && !crucible.input().isEmpty(),
            "external book binding also handles single non-equipment targets");
        design.close();
        test.expect(crucible.enchantment() == null && crucible.cost() == 0,
            "removing the provider does not silently substitute another enchantment");
        books.close();
    }
}
