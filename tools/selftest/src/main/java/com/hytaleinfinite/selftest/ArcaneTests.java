package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.interaction.MachinePermissions.Decision;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine.Kind;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachine.State;
import com.hytaleinfinite.circuitry.arcane.ArcaneMachines;
import com.hytaleinfinite.circuitry.arcane.ArcanePage;
import com.hytaleinfinite.circuitry.arcane.Habitat;
import com.hytaleinfinite.circuitry.arcane.Runes;
import com.hytaleinfinite.circuitry.arcane.Runes.Action;
import com.hytaleinfinite.circuitry.machine.Cores;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.arcane.ArcaneMachine.CRYSTAL;
import static com.hytaleinfinite.circuitry.arcane.ArcaneMachines.*;

/** Live paid transfers, safe capture, rebuild and a second set of machines for the screen visitor. */
final class ArcaneTests {
    private static final String STONE = "Rock_Stone";
    private static final String PICK = "Tool_Pickaxe_Iron";
    private static final String TEMPERED = PICK + "_Circuitry_Tempered";
    private static final String IRON = "Ingredient_Bar_Iron";
    private static final String CORE = "Circuitry_Core_Copper";
    private static final int L = 4, H = 11, A = 18, BENCH = 5, UI = 17;
    private final UUID owner = UUID.randomUUID();
    private final SoulTests souls;
    private final UUID other = UUID.randomUUID();
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private long core;

    ArcaneTests(SelfTest test, World world, int x, int y, int z) {
        this.souls = new SoulTests(test, world, x, y + 1, z);
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y + 1;
        this.z = z;
    }

    int schedule() {
        int ready = 5 * world.getTps() + 44;
        test.step(0, this::clear);
        test.step(2, this::build);
        test.step(5, this::runes);
        test.step(9, this::parts);
        test.step(13, this::supply);
        test.step(35, this::pause);
        test.step(56, this::resume);
        test.step(119, this::recover);
        test.step(185, this::finished);
        test.step(ready, this::secure);
        test.step(ready + 2, this::captureBlock);
        for (int i = 5; i < 17; i++) test.step(ready + i, this::charge);
        test.step(ready + 18, this::boosted);
        test.step(ready + 54, this::unplug);
        test.step(ready + 64, this::rebuild);
        test.step(ready * 2 + 65, this::release);
        return Math.max(ready * 2 + 66, souls.schedule());
    }

    private ArcaneMachine at(int dx) { return ArcaneMachines.at(world, x + dx, y, z + BENCH); }

    private void clear() {
        for (int row : new int[]{BENCH, UI}) {
            for (int dy = 3; dy >= -2; dy--) {
                for (int i = 2; i <= 20; i++) {
                    for (int k = -1; k <= 2; k++) {
                        if (Blocks.type(world, x + i, y + dy, z + row + k) != BlockType.EMPTY) {
                            Blocks.place(world, x + i, y + dy, z + row + k, "air", UP);
                        }
                    }
                }
            }
        }
    }

    private void build() {
        for (int i = -1; i <= 1; i++) {
            for (int k = -1; k <= 1; k++) test.place(x + H + i, y - 1, z + UI + k, STONE, UP);
        }
        for (int row : new int[]{BENCH, UI}) {
            test.place(x + L, y, z + row, LOOM, UP);
            test.place(x + H, y, z + row, HATCHERY, UP);
            test.place(x + A, y, z + row, ARCHIVE, UP);
            for (int dx : new int[]{L, H, A}) test.place(x + dx, y - 1, z + row + 2, STONE, UP);
        }
    }

    private void parts() {
        for (int row : new int[]{BENCH, UI}) {
            var parts = Assemblies.of(world).missing(x + A, y, z + row);
            test.expect(parts.size() == 5 && parts.stream().allMatch(s -> s.clear() && s.accepts(CORE)
                && s.accepts(Cores.FRAME)), "the Archive accepts five graded cores or ordinary frames");
            for (var site : parts) {
                long p = site.pos();
                if (row == BENCH) core = p;
                test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), row == BENCH ? CORE : Cores.FRAME, UP);
            }
        }
    }

    private static ArcaneMachine reload(ArcaneMachine m) {
        return ArcaneMachine.CODEC.decode(ArcaneMachine.CODEC.encode(m.clone(), new ExtraInfo()), new ExtraInfo());
    }

    private void runes() {
        var label = new ItemDisplayMetadata(Message.raw("Quarry pick"), Message.raw("Made for Ada"));
        var tool = new ItemStack(PICK).withDurability(240).withMetadata("TestMaker", Codec.STRING, "Ada")
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, label);
        tool.setOverrideDroppedItemAnimation(true);
        test.expect(Runes.preview(Action.TEMPER, new ItemStack(IRON)) == null
                && Runes.preview(Action.RECOVER, tool) == null && Runes.preview(Action.RECOVER, new ItemStack(TEMPERED)) == null,
            "reject ordinary materials, blank recovery and uninscribed display variants");
        var item = tool;
        for (int rank = 1; rank <= 3; rank++) {
            var plan = Runes.preview(Action.TEMPER, item);
            if (!test.expect(plan != null && plan.crystals() == 1 && plan.cost() == rank * 6000L,
                    "plan paid Temper rank " + rank)) return;
            item = plan.item();
            var display = item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC);
            test.expect(Runes.mark(item) != null && Runes.mark(item).rank() == rank && TEMPERED.equals(item.getItemId())
                    && item.getMaxDurability() == tool.getMaxDurability() * (1 + .25 * rank)
                    && item.getDurability() == 240 + 125 * rank && item.getQualityIndex() == tool.getQualityIndex()
                    && item.getOverrideDroppedItemAnimation() && display != null
                    && occurrences(display.getName(), "circuitry.rune.temper") == 1
                    && occurrences(display.getDescription(), "circuitry.rune.temperBonus") == 1,
                "Temper " + rank + " keeps 260 uses lost, one model and one live label");
        }
        test.expect(Runes.mark(tool) == null && PICK.equals(tool.getItemId()) && tool.getDurability() == 240
                && Runes.preview(Action.TEMPER, item) == null && Runes.preview(Action.RENEW, item) == null,
            "previews preserve the source, no fourth rank or second inscription without recovery");
        var clean = Runes.preview(Action.RECOVER, item);
        test.expect(clean != null && clean.recovered() == 3 && clean.crystals() == 0 && clean.cost() == 6_000
                && PICK.equals(clean.item().getItemId()) && clean.item().getMaxDurability() == tool.getMaxDurability()
                && Math.abs(clean.item().getDurability() - tool.getDurability()) < .001
                && "Quarry pick".equals(clean.item().getDisplayName().getRawText())
                && "Made for Ada".equals(clean.item().getDisplayDescription().getRawText())
                && "Ada".equals(clean.item().getFromMetadataOrNull("TestMaker", Codec.STRING)),
            "recovery preserves the base model, custom label, metadata, wear and original maximum");
        temperWear(item);
        var armour = new ItemStack("Armor_Iron_Chest").withDurability(25);
        var temper = Runes.preview(Action.TEMPER, armour);
        test.expect(temper != null && armour.getItemId().equals(temper.item().getItemId())
                && temper.item().getMaxDurability() - temper.item().getDurability() == armour.getMaxDurability() - 25,
            "armour keeps its own fitted model and absolute wear");
        var renew = Runes.preview(Action.RENEW, armour);
        if (!test.expect(renew != null, "armour accepts Renewal")) return;
        var worn = new SimpleItemContainer((short) 1);
        worn.setItemStackForSlot((short) 0, renew.item(), false);
        test.expect(Runes.renew(worn, (short) 0) && worn.getItemStack((short) 0).getDurability() == 26,
            "Renewal adds a real durability point");
        var repaired = Runes.preview(Action.REPAIR, worn.getItemStack((short) 0));
        test.expect(repaired != null && repaired.item().getDurability() == armour.getMaxDurability()
                && Runes.mark(repaired.item()).action() == Action.RENEW, "repair retains the enchantment");
    }

    private static int occurrences(Message message, String key) {
        if (message == null) return 0;
        int total = key.equals(message.getMessageId()) ? 1 : 0;
        if (message.getChildren() != null) {
            for (var child : message.getChildren()) total += occurrences(child, key);
        }
        return total;
    }

    private void temperWear(ItemStack ranked) {
        var saved = ItemStack.CODEC.decode(ItemStack.CODEC.encode(ranked, new ExtraInfo()), new ExtraInfo());
        if (!test.expect(saved.isValid() && TEMPERED.equals(saved.getItemId()) && Runes.mark(saved) != null
                && saved.getDurability() == 615 && saved.getMaxDurability() == 875,
            "saved Temper III keeps the real capacity and wear")) return;
        var used = saved.withDurability(saved.getDurability() - 30);
        var recovered = Runes.preview(Action.RECOVER, used);
        test.expect(recovered != null && recovered.item().getDurability() == 210
                && Runes.preview(Action.RECOVER, recovered.item()) == null,
            "uses spent while tempered stay spent after recovery and a second refund is impossible");
        var repaired = Runes.preview(Action.REPAIR, used);
        test.expect(repaired != null && repaired.cost() == 3_000 && repaired.crystals() == 1
                && TEMPERED.equals(repaired.item().getItemId()) && repaired.item().getDurability() == 875
                && Runes.mark(repaired.item()).rank() == 3 && Runes.preview(Action.REPAIR, repaired.item()) == null,
            "one paid repair restores every use up to the increased maximum");
        var exhausted = Runes.preview(Action.RECOVER, saved.withDurability(10));
        test.expect(exhausted != null && exhausted.item().getDurability() == 0
                && Runes.preview(Action.TEMPER, exhausted.item()) == null
                && Runes.preview(Action.REPAIR, exhausted.item()) != null,
            "a depleted base tool cannot be refreshed by cycling Temper and Recover");
        var tag = new BsonDocument("Type", new BsonString("TEMPER"))
            .append("Rank", new BsonInt32(1)).append("Base", new BsonDouble(500));
        var old = new ItemStack(PICK, 1, 600, 625, null).withMetadata("CircuitryRune", tag);
        var legacy = Runes.preview(Action.RECOVER, old);
        var upgrade = Runes.preview(Action.TEMPER, old);
        test.expect(legacy != null && legacy.item().getDurability() == 475
                && upgrade != null && TEMPERED.equals(upgrade.item().getItemId()) && upgrade.item().getDurability() == 725,
            "existing inscriptions still recover and gain their new model on upgrade");
        var reduced = new ItemStack(PICK, 1, 575, 600, null).withMetadata("CircuitryRune", tag);
        var penalty = Runes.preview(Action.RECOVER, reduced);
        test.expect(penalty != null && penalty.item().getMaxDurability() == 480 && penalty.item().getDurability() == 455,
            "recovering a lowered maximum keeps both the permanent penalty and 25 lost uses");
        var bad = saved.withMetadata("CircuitryRune", tag.clone().append("Original", new BsonString(IRON)));
        test.expect(Runes.preview(Action.RECOVER, bad) == null, "a forged base ID cannot redirect recovery");
    }

    private void supply() {
        var loom = at(L);
        var hatch = at(H);
        if (!test.expect(loom != null && hatch != null && loom.kind() == Kind.RUNE && hatch.kind() == Kind.HATCH,
                "native station components agree with the item assets")) return;
        var feed = ItemLookup.find(world, x + L, y, z + BENCH, UP);
        var power = EnergyLookup.find(world, x + L, y, z + BENCH, UP);
        test.expect(power != null && power.insert(40_000, true) == 1000 && loom.getAmount() == 0,
            "loom input has a simulated per-tick budget");
        var tool = new ItemStack(PICK);
        if (!test.expect(feed != null && !feed.canInsert() && loom.claim(owner) && !loom.claim(other)
                && !loom.start(other, 1) && loom.togglePipes(owner) && feed.insert(tool, true) == 1 && loom.input().isEmpty()
                && feed.insert(tool, false) == 1 && feed.insert(new ItemStack(CRYSTAL), false) == 1
                && feed.insert(new ItemStack(IRON), false) == 0, "owner opens real typed intake without duplicating items")) return;
        loom.setEnergy(20_000);
        test.expect(loom.start(owner, 1) && !loom.start(owner, 1) && !loom.select(owner, 1),
            "only one job may use a particular tray at once");
        hatch.claim(owner);
        hatch.setEnergy(30_000);
        hatch.input().setItemStackForSlot((short) 0, new ItemStack(CRYSTAL, 3), false);
        test.place(x + H, y + 1, z + BENCH, STONE, UP);
        test.expect(!Habitat.clear(world, x + H, y, z + BENCH) && hatch.select(owner, 2)
                && !hatch.select(owner, 3) && !hatch.start(owner, 4) && hatch.start(owner, 3),
            "projector checks headroom, species and batch size");
    }

    private float progress;

    private void pause() {
        var loom = at(L);
        var saved = reload(loom);
        test.expect(saved.owner(owner) && !saved.owner(other) && saved.remaining() == 1 && saved.progress() > 0
                && saved.progress() == loom.progress() && saved.getAmount() == 20_000 && saved.pipes(),
            "save and reload preserve owner, queue, payment and work");
        progress = loom.progress();
        test.place(x + L, y, z + BENCH + 1, "Signals_Constant", UP);
    }

    private void resume() {
        var loom = at(L);
        test.expect(loom.state() == State.PAUSED && loom.progress() < progress + .12f && loom.getAmount() == 20_000,
            "signal pause retains work and energy");
        test.place(x + L, y, z + BENCH + 1, "air", UP);
    }

    private void recover() {
        var loom = at(L);
        var port = ItemLookup.find(world, x + L, y, z + BENCH, DOWN);
        var result = port == null ? null : port.extract(1, item -> true, false);
        if (!test.expect(Runes.mark(result) != null && loom.getAmount() == 14_000 && loom.input().isEmpty()
                && port.extract(1, item -> true, false) == null, "one powered enchantment, one delivery below")) return;
        var original = new ItemStack(PICK).getItem();
        test.expect(TEMPERED.equals(result.getItemId()) && result.getQuantity() == 1
                && result.getDurability() == 625 && result.getMaxDurability() == 625
                && result.getItem().getTool() != null && Objects.equals(original.getPlayerAnimationsId(), result.getItem().getPlayerAnimationsId())
                && result.getItem().getModel() != null && !result.getItem().getModel().equals(original.getModel())
                && result.getItem().getIcon() != null && !result.getItem().getIcon().equals(original.getIcon()),
            "a fresh pick comes out fully tempered with its own model and icon, retaining tool behavior and animations");
        loom.input().setItemStackForSlot((short) 0, result, false);
        test.expect(loom.select(owner, Action.RECOVER.ordinal()) && loom.start(owner, 1), "start crystal recovery");
    }

    private void finished() {
        var loom = at(L);
        var hatch = at(H);
        var crystal = loom.output().getItemStack((short) 1);
        var tool = loom.output().getItemStack((short) 0);
        test.expect(loom.getAmount() == 12_000 && !ItemStack.isEmpty(tool) && PICK.equals(tool.getItemId())
                && tool.getQuantity() == 1 && tool.getMaxDurability() == 500 && tool.getDurability() == 500
                && Runes.mark(tool) == null && tool.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC) == null
                && !ItemStack.isEmpty(crystal) && CRYSTAL.equals(crystal.getItemId()) && crystal.getQuantity() == 1,
            "recovery returns the original tool and one crystal, charging only its own cost");
        test.expect(hatch.remaining() == 3 && hatch.getAmount() == 30_000
                && hatch.input().getItemStack((short) 0).getQuantity() == 3 && !hatch.stop(other) && hatch.stop(owner),
            "blocked or unattended projector conserves its entire batch and owner can cancel");
    }

    private void secure() {
        var vault = at(A);
        if (!test.expect(vault != null && vault.kind() == Kind.VAULT && vault.quality() == 2
                && vault.fittedCapacity() == 100_000_000 && vault.insert(Long.MAX_VALUE, true) == 100_000_000,
                "five copper cores double the starter capacity and transfer with an empty lid")) return;
        vault.claim(owner);
        vault.setEnergy(20_000);
        vault.input().setItemStackForSlot((short) 0, new ItemStack(IRON, 2), false);
        test.expect(!vault.accessible(other) && vault.toggleShare(owner) && vault.accessible(other)
                && !vault.togglePipes(other) && vault.filter(owner) && vault.togglePipes(owner),
            "guests may share the shelves but cannot change settings");
        var port = ItemLookup.find(world, x + A, y, z + BENCH, UP);
        test.expect(port != null && port.insert(new ItemStack(STONE), false) == 0
                && port.insert(new ItemStack(IRON, 5), true) == 5 && vault.getAmount() == 20_000
                && port.insert(new ItemStack(IRON, 5), false) == 5 && vault.getAmount() == 19_960
                && vault.togglePipes(owner) && port.insert(new ItemStack(IRON), false) == 0,
            "learned pattern, paid imports, dry run and immediate port revocation");
        test.place(x + A, y + 1, z + BENCH, STONE, UP);
    }

    private void captureBlock() {
        test.expect(!capture(world, x + A, y, z + BENCH, owner) && !offer(world, x + A, y, z + BENCH, other)
                && offer(world, x + A, y, z + BENCH, owner) && !capture(world, x + A, y, z + BENCH, other)
                && !capture(world, x + A, y, z + BENCH, owner) && at(A).captured().isEmpty() && at(A).getAmount() == 19_960,
            "a guest and an absent owner without a grant cannot take the lid stone");
        try (var permission = MachinePermissions.register(contact -> owner.equals(contact.builder())
                && contact.world() == world && contact.x() == x + A && contact.z() == z + BENCH
                ? Decision.ALLOW : Decision.PASS)) {
            test.expect(capture(world, x + A, y, z + BENCH, owner) && !capture(world, x + A, y, z + BENCH, owner)
                    && Blocks.isClear(Blocks.type(world, x + A, y + 1, z + BENCH)) && at(A).getAmount() == 19_960,
                "a granted capture takes the freshly offered stone once and keeps all stored energy");
        }
        var saved = reload(at(A));
        test.expect(STONE.equals(saved.captured()) && saved.owner(owner) && saved.shared() && IRON.equals(saved.pattern())
                && saved.input().getItemStack((short) 0).getQuantity() == 7, "captured block, inventory and filter survive reload");
        test.expect(at(A).fittedCapacity() == 120_000_000, "a captured stone adds ten million E before the core bonus");
        var data = ArcaneMachine.CODEC.encode(saved, new ExtraInfo()).asDocument();
        var samples = List.of("", STONE, "Rock_Basalt", "Rock_Marble", "Rock_Quartzite", "Rock_Crystal_Purple_Block",
            "Rock_Crystal_Cyan_Block", "Rock_Crystal_Void_Block", "Rock_Crystal_Red_Block", "Circuitry_Prism_Dust_Block");
        long[] ratings = {50, 60, 65, 75, 100, 150, 200, 250, 60, 75};
        for (int i = 0; i < ratings.length; i++) {
            data.put("Capture", new BsonString(samples.get(i)));
            var copy = ArcaneMachine.CODEC.decode(data, new ExtraInfo());
            long rating = ratings[i] * 1_000_000L;
            test.expect(copy.getAmount() == 19_960 && copy.fittedCapacity() == rating
                && copy.insert(Long.MAX_VALUE, false) == rating - 19_960 && copy.extract(Long.MAX_VALUE, false) == rating,
                "archive storage and both transfer limits immediately reflect the restored sample " + samples.get(i));
        }
    }

    private void charge() {
        var vault = at(A);
        test.expect(vault.insert(5000, false) == 5000, "Archive accepts 5,000 E of actual power");
    }

    private void boosted() {
        var vault = at(A);
        test.expect(vault.fittedCapacity() > 120_000_000 && vault.getAmount() == 79_960 && !vault.release(other),
            "measured incoming power raises the graded capacity without free energy");
        vault.setEnergy(vault.fittedCapacity());
    }

    private void unplug() {
        var vault = at(A);
        long full = vault.getAmount();
        test.expect(full > 120_000_000 && vault.fittedCapacity() == full && vault.extract(500, true) == 500
                && vault.extract(500, false) == 500 && vault.getAmount() == full - 500,
            "a full boosted Archive keeps its charged capacity as incoming power falls to zero");
        test.place(BlockPos.x(core), BlockPos.y(core), BlockPos.z(core), "air", UP);
    }

    private void rebuild() {
        test.expect(!Assemblies.isReady(world, x + A, y, z + BENCH) && STONE.equals(at(A).captured())
                && ItemLookup.find(world, x + A, y, z + BENCH, UP) == null, "missing core isolates the stored block");
        test.place(BlockPos.x(core), BlockPos.y(core), BlockPos.z(core), CORE, UP);
    }

    private void release() {
        var vault = at(A);
        test.expect(vault.insert(1000, true) == 500 && vault.insert(1000, false) == 500,
            "a small withdrawal can be replenished above the base rating after rebuilding");
        test.expect(Assemblies.isReady(world, x + A, y, z + BENCH) && vault.release(owner) && !vault.release(owner)
                && vault.captured().isEmpty() && vault.fittedCapacity() == 100_000_000
                && STONE.equals(vault.output().getItemStack((short) 0).getItemId()),
            "a rebuilt safe returns exactly one stone to the protected tray");
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var start = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        player.keepUp(true);
        visit(player, 0, () -> souls.use(player, () -> new SkyTests(test, world, x + 8, 296, z + 7, player, () -> {
            player.stand(start.x, start.y, start.z);
            clear();
            then.run();
        }).run()));
    }

    private void visit(PretendPlayer player, int index, Runnable done) {
        int dx = List.of(L, H, A).get(index);
        Kind kind = Kind.values()[index];
        player.stand(x + dx + .5, y, z + UI + 2.5);
        var pos = new Vector3i(x + dx, y, z + UI);
        var page = kind == Kind.VAULT ? ArcanePage.open(player.ref(), world, pos, kind)
            : ArcanePage.placed(player.ref(), BlockModule.getBlockEntity(world, pos.x, pos.y, pos.z), kind);
        if (!test.expect(page != null, "F opens the correct arcane screen " + kind)) {
            done.run();
            return;
        }
        player.open(page);
        test.later(3, () -> {
            test.expect(player.hasPage() && !player.text("Selection").isEmpty() && !player.text("Status").isEmpty(),
                "live selection and help load on " + kind);
            player.click("Pipes");
        });
        test.later(7, () -> {
            var station = ArcaneMachines.at(world, pos.x, pos.y, pos.z);
            test.expect(station.owner(player.ref().getUuid()) && station.pipes(), "owner can enable pipes on " + kind);
            Runnable next = () -> {
                if (player.hasPage()) player.dismiss();
                test.later(3, () -> {
                    if (index < 2) visit(player, index + 1, done);
                    else done.run();
                });
            };
            if (kind == Kind.HATCH) {
                hatch(player, station, pos, next);
            } else if (kind == Kind.VAULT) {
                capturePanel(player, station, pos, () -> history(player, station, pos, next));
            } else {
                next.run();
            }
        });
    }

    private void capturePanel(PretendPlayer player, ArcaneMachine station, Vector3i pos, Runnable next) {
        var actor = player.ref().getUuid();
        var lid = new Vector3i(pos).add(0, 1, 0);
        var red = "Rock_Crystal_Red_Block";
        var prism = "Circuitry_Prism_Dust_Block";
        test.place(lid.x, lid.y, lid.z, red, UP);
        test.expect(station.getAmount() == 0 && station.cost() == 0 && offer(world, pos.x, pos.y, pos.z, actor),
            "an unpowered Archive recognizes a loose red crystal block");
        try (var guard = BreakGuard.protect(world, lid)) {
            test.expect(!capture(world, pos.x, pos.y, pos.z, actor) && guard.denied() == 1 && actor.equals(guard.actor())
                    && station.captured().isEmpty() && red.equals(Blocks.type(world, lid.x, lid.y, lid.z).getId()),
                "a live native break cancellation keeps the lid and owner's offer intact");
        }
        try (var policy = MachinePermissions.register(contact -> actor.equals(contact.builder())
                && contact.world() == world && lid.equals(contact.x(), contact.y(), contact.z())
                && contact.kind() == MachinePermissions.Kind.BREAK ? Decision.DENY : Decision.PASS)) {
            test.expect(!capture(world, pos.x, pos.y, pos.z, actor) && station.captured().isEmpty()
                    && red.equals(Blocks.type(world, lid.x, lid.y, lid.z).getId()), "a protected lid cannot be captured");
        }
        try (var change = BreakGuard.observe(world, lid, () -> test.place(lid.x, lid.y, lid.z, prism, UP))) {
            test.expect(!capture(world, pos.x, pos.y, pos.z, actor) && actor.equals(change.actor())
                    && station.captured().isEmpty() && prism.equals(Blocks.type(world, lid.x, lid.y, lid.z).getId()),
                "replacement during a live break event voids the original capture");
        }
        test.expect(!capture(world, pos.x, pos.y, pos.z, actor) && offer(world, pos.x, pos.y, pos.z, actor),
            "a different lid block needs a fresh owner offer");
        player.click("Capture");
        test.later(3, () -> {
            test.expect(station.getAmount() == 0 && station.fittedCapacity() == 75_000_000 && prism.equals(station.captured())
                    && Blocks.isClear(Blocks.type(world, lid.x, lid.y, lid.z)) && station.output().isEmpty(),
                "the Archive button accepts a single prism block without any external energy");
            player.click("Return");
        });
        test.later(6, () -> {
            var returned = station.output().getItemStack((short) 0);
            test.expect(new ItemStack(prism).equals(returned) && station.captured().isEmpty() && !station.release(actor)
                    && station.getAmount() == 0 && station.fittedCapacity() == 50_000_000,
                "the Archive returns just the original prism, with no duplicate or stored charge");
            next.run();
        });
    }

    private void history(PretendPlayer player, ArcaneMachine station, Vector3i pos, Runnable next) {
        var before = station.history().sample(0, station.history().size());
        test.expect(station.insert(30_000, true) == 30_000 && station.insert(10_000, false) == 10_000
                && station.insert(20_000, false) == 20_000 && station.extract(12_000, false) == 12_000,
            "archive history fixture transfers independently in both directions");
        player.click("OpenHistory");
        test.later(1, () -> {
            var reading = station.history().reading();
            test.expect(reading.inserts() == 2 && reading.input() == 30_000 && reading.output() == 12_000,
                "the Archive counts completed deposits and debits but excludes the preview");
        });
        test.later(4, () -> {
            test.expect(player.hasPage() && "Archive history".equals(player.text("Heading"))
                    && "30,000".equals(player.text("PeakIn")) && "12,000".equals(player.text("PeakOut")),
                "archive history opens for its owner with independent one-second peaks");
            player.click("Span2");
        });
        test.later(world.getTps() + 6, () -> {
            var total = station.history().sample(0, station.history().size());
            test.expect(total.received() - before.received() == 30_000 && total.sent() - before.sent() == 12_000
                && total.stored() == station.getAmount() && player.seen().contains("#Span2 #Active"),
                "archive records both movements and selects the five-minute graph");
            player.stand(pos.x + 24.5, pos.y, pos.z + .5);
        });
        test.later(world.getTps() + 12, () -> {
            test.expect(!player.hasPage(), "walking away closes the protected archive history");
            next.run();
        });
    }

    /** Keep the owner present. Only the final two ticks need the isolated test world's NPC setting. */
    private void hatch(PretendPlayer player, ArcaneMachine station, Vector3i pos, Runnable next) {
        var low = new Vector3d(pos.x - 1, pos.y, pos.z - 1);
        var high = new Vector3d(pos.x + 2, pos.y + 3, pos.z + 2);
        var before = Creatures.touching(world, low, high);
        station.setEnergy(Habitat.COST);
        station.input().setItemStackForSlot((short) 0, new ItemStack(CRYSTAL), false);
        player.click("Start");
        test.when(() -> station.progress() >= .98f, 135, () -> {
            if (!test.expect(station.progress() >= .98f && station.state() == State.RUNNING,
                    "the owner's Hatch 1 command prepared the pad, got " + station.state())) {
                station.stop(player.ref().getUuid());
                next.run();
                return;
            }
            var config = world.getWorldConfig();
            boolean spawning = config.isSpawningNPC();
            boolean frozen = config.isAllNPCFrozen();
            Runnable restore = () -> {
                if (!spawning) config.setSpawningNPC(false);
                if (frozen) config.setIsAllNPCFrozen(true);
            };
            // Restore independently even if validation or another visitor's setup fails.
            test.later(3, restore);
            if (!spawning) config.setSpawningNPC(true);
            if (frozen) config.setIsAllNPCFrozen(false);
            test.later(4, () -> {
                test.expect(config.isSpawningNPC() == spawning && config.isAllNPCFrozen() == frozen,
                    "habitat fixture restores the world's NPC settings");
                if (!test.expect(station.state() == State.DONE && station.remaining() == 0
                        && station.input().isEmpty() && station.getAmount() == 0,
                        "one attended hatch pays once, got " + station.state())) {
                    station.stop(player.ref().getUuid());
                    next.run();
                    return;
                }
                var store = world.getEntityStore().getStore();
                var chickens = Creatures.touching(world, low, high).stream()
                    .filter(ref -> !before.contains(ref) && ref.isValid())
                    .filter(ref -> {
                        var npc = store.getComponent(ref, NPCComponent.getComponentType());
                        return npc != null && "Chicken".equals(npc.getRoleName());
                    }).toList();
                if (test.expect(chickens.size() == 1, "one new native chicken on the projector pad")) {
                    store.removeEntity(chickens.getFirst(), RemoveReason.REMOVE);
                }
                next.run();
            });
        });
    }
}
