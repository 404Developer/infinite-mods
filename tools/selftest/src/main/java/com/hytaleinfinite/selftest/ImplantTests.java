package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InputActionTrigger;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionSyncData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.EntityScaleComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.util.TargetUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import com.hytaleinfinite.circuitry.augmentation.Augment;
import com.hytaleinfinite.circuitry.augmentation.AugmentProfile;
import com.hytaleinfinite.circuitry.augmentation.Augmentations;
import com.hytaleinfinite.circuitry.augmentation.Implant;
import com.hytaleinfinite.circuitry.augmentation.Lab;
import com.hytaleinfinite.circuitry.ui.UpgradeLabPage;
import com.hytaleinfinite.selftest.StorageScreenTests.Visit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.circuitry.augmentation.Augmentations.Operation.*;
import static com.hytaleinfinite.circuitry.augmentation.Implant.*;

/** Exercises the three research disciplines, real inventory payment, screen pagination and persistent learning. */
record ImplantTests(SelfTest test, World world, ScreenTests screens, int x, int y, int z) {
    private Vector3i desk() { return new Vector3i(x + 15, y, z + 8); }
    private Vector3i arcane() { return new Vector3i(x + 15, y, z + 14); }
    private Vector3i quantum() { return new Vector3i(x + 21, y, z + 8); }
    private Vector3i spare() { return new Vector3i(x + 21, y, z + 14); }
    private Vector3i study() { return new Vector3i(x + 9, y, z + 14); }

    int schedule() {
        var station = arcane();
        var optics = quantum();
        var second = spare();
        var study = study();
        test.step(0, () -> {
            UpgradeLabScreenTests.clear(test, world, station);
            UpgradeLabScreenTests.clear(test, world, optics);
            UpgradeLabScreenTests.clear(test, world, second);
            UpgradeLabScreenTests.clear(test, world, study);
            var known = EnumSet.noneOf(Implant.class);
            for (var item : Implant.values()) {
                test.expect(known.containsAll(item.requires) && item.energy >= 5_000_000 && item.energy <= 500_000_000
                        && !item.fitting.isEmpty() && !item.research.isEmpty(), "reachable research for " + item.title);
                known.add(item);
            }
            test.expect(known.size() == 31 && known.stream().filter(d -> d.switchable).count() == 16,
                "31 original designs with 16 switches alongside six physical chips");
        });
        test.step(6, () -> {
            test.place(station.x, y, station.z, Augmentations.ARCANE, Direction.UP);
            test.place(optics.x, y, optics.z, Implant.Discipline.QUANTUM.block, Direction.UP);
            test.place(second.x, y, second.z, Augmentations.AUGMENTATION, Direction.UP);
            test.place(study.x, y, study.z, Augmentations.ARCANE, Direction.UP);
        });
        test.step(20, () -> {
            UpgradeLabScreenTests.assemble(test, world, station, 3);
            UpgradeLabScreenTests.assemble(test, world, optics, 3);
            UpgradeLabScreenTests.assemble(test, world, second, 10);
            UpgradeLabScreenTests.assemble(test, world, study, 3);
        });
        int ready = 5 * world.getTps() + 56;
        test.step(ready, () -> {
            var viewer = InstrumentSnapshot.viewer();
            var page = UpgradeLabPage.open(viewer, world, station, true);
            if (test.expect(page != null, "a fitted Arcane Research Station opens its catalogue")) {
                routing(station);
                StudyStockTests.filters(test, Augmentations.at(world, station.x, y, station.z));
                screens.checkFeed("the Arcane Research Station", page, false);
                var snapshot = InstrumentSnapshot.read(page);
                test.expect(FORTUNE.title.equals(snapshot.labels().get("#Selection"))
                    && snapshot.labels().get("#Capacity").contains("500,000,000")
                    && snapshot.visible().contains("#StockPanel") && !snapshot.visible().contains("#ChipTrays")
                    && snapshot.controls().contains("#Stock5") && !snapshot.controls().contains("#Combine"),
                    "the first arcane page has its own research and energy display");
            }
        });
        return ready + 1;
    }

    private void routing(Vector3i at) {
        var lab = Augmentations.at(world, at.x, y, at.z);
        var side = ItemLookup.find(world, at.x, y, at.z, Direction.WEST);
        var top = ItemLookup.find(world, at.x, y, at.z, Direction.UP);
        var part = FORTUNE.research.getFirst().stack().withQuantity(1);
        test.expect(side != null && top != null && side.insert(part, true) == 1 && lab.stock().isEmpty()
                && side.insert(part, false) == 1 && stock(lab, part.getItemId()) == 1 && lab.input().isEmpty()
                && top.insert(part, false) == 1 && stock(lab, part.getItemId()) == 1 && !lab.input().isEmpty(),
            "arcane side feeds stock the implant library and top feeds supply the same metal to the chip tray");
        test.expect(side != null && !side.outputsOnly().canExtract() && side.outputsOnly().extract(1, s -> true, false) == null
                && side.extract(1, item -> false, false) == null && part.equals(side.extract(1, part::equals, true))
                && part.equals(side.extract(1, part::equals, false)) && side.extract(1, part::equals, false) == null
                && !lab.input().isEmpty() && lab.stock().isEmpty(),
            "a targeted side request recovers stock once, leaving chip ingredients untouched");
        lab.input().clear();
        lab.stock().clear();
    }

    private String act(PretendPlayer visitor, Implant design, Augmentations.Operation operation) {
        var at = desk();
        return Augmentations.operate(world, at.x, y, at.z, visitor.ref(), design, operation);
    }

    private static void give(Visit visit, List<Implant.Part> parts) {
        int slot = 0;
        for (var part : parts) {
            var stack = part.stack();
            int max = Math.max(1, stack.getItem().getMaxStack());
            for (int left = part.quantity(); left > 0; left -= max) {
                visit.give(slot++, stack.withQuantity(Math.min(max, left)));
            }
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        var seat = desk();
        var ref = visitor.ref().getReference();
        var mode = ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode();
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
        var visit = new Visit(visitor, () -> {
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, ref.getStore());
            if ("augments".equals(System.getProperty("infinite.test"))) creativeGuest(visitor, then);
            else then.run();
        });
        Lab rig = Augmentations.at(world, seat.x, y, seat.z);
        if (!test.expect(rig != null && visit.open(world, Augmentations.AUGMENTATION, seat),
                "a visitor opens the permanent research catalogue")) {
            visit.finish();
            return;
        }
        test.later(3, () -> {
            visitor.click("Next");
            var study = study();
            test.place(study.x, y, study.z + 1, "Signals_Constant", Direction.UP);
        });
        test.later(8, () -> {
            test.expect(HEART.title.equals(visitor.text("Selection")) && "Research".equals(visitor.text("FitText"))
                && visitor.seen().contains("#StockPanel") && !visitor.seen().contains("#ChipTrays")
                && visitor.text("Material1").startsWith("4"), "the next page offers the first design and its stock slots");
            var casing = HEART.research.getFirst().stack().withQuantity(2);
            visit.give(0, casing);
            visit.deposit(casing.getItemId());
            visitor.click("Pick1");
        });
        test.later(13, () -> {
            test.expect(visitor.text("Material1").contains("Hazard") && visitor.text("Material2").contains("Spring"),
                "selecting Pulse again shows the alternate casing and alloy");
            test.expect(visitor.slots("Stock1").equals(List.of("2 " + HEART.research.getFirst().item()))
                && rig.input().isEmpty(), "permanent materials enter the visible stock slot and never the chip socket");
            visitor.click("Previous");
        });
        test.later(17, () -> {
            test.expect(!visitor.seen().contains("#StockPanel") && visitor.seen().contains("#ChipTrays"),
                "the chip page restores the original chip trays");
            visitor.click("Stock1", 0, false);
            visitor.click(BlockScreen.CLOSE);
            pausedStudy(visitor);
            test.later(4, () -> exercise(visitor, visit, rig));
        });
    }

    private static int stock(Lab lab, String id) {
        return Containers.stacks(lab.stock()).stream().filter(stack -> id.equals(stack.getItemId()))
            .mapToInt(ItemStack::getQuantity).sum();
    }

    private void pausedStudy(PretendPlayer visitor) {
        var at = study();
        var lab = Augmentations.at(world, at.x, y, at.z);
        var side = ItemLookup.find(world, at.x, y, at.z, Direction.NORTH);
        var parts = StudyStockTests.bill(FORTUNE, true).stream().map(Implant.Part::stack).toList();
        test.expect(side != null && side.canInsertAll(parts)
                && parts.stream().allMatch(item -> side.insert(item, false) == item.getQuantity()) && lab.input().isEmpty(),
            "a side feed delivers the entire Fortune bill without diverting metal into the chip tray");
        lab.setEnergy(FORTUNE.energy);
        visitor.stand(at.x + .5, y + 2, at.z + .5);
        test.expect(Augmentations.operate(world, at.x, y, at.z, visitor.ref(), FORTUNE, DISCOVER).startsWith("Wait")
                && !lab.knows(FORTUNE) && lab.getAmount() == FORTUNE.energy && side != null && !side.canExtract()
                && parts.stream().allMatch(item -> stock(lab, item.getItemId()) == item.getQuantity()),
            "a high signal holds a fully funded arcane order and its materials");
        test.place(at.x, y, at.z + 1, "air", Direction.UP);
        var chair = desk();
        visitor.stand(chair.x + .5, y + 2, chair.z + .5);
    }

    private void mixedPayment(PretendPlayer visitor, Visit visit, Lab rig) {
        var casing = HEART.research.getFirst().stack();
        var carbide = StudyStockTests.alternatives() ? new ItemStack("Circuitry_Ingot_Spring_Steel", 2)
            : HEART.research.getLast().stack();
        String id = casing.getItemId();
        test.expect(stock(rig, id) == 2 && visit.count(id) == 0, "hidden stock is protected from a stale page click");
        visit.give(0, casing);
        rig.setEnergy(HEART.energy);
        test.expect(act(visitor, VITAL, DISCOVER).contains(SHELL.title)
                && act(visitor, HEART, DISCOVER).startsWith("Carry") && rig.getAmount() == HEART.energy
                && stock(rig, id) == 2 && visit.count(id) == 4,
            "a missing prerequisite or ingredient preserves both stock and carried materials and power");
        var encoded = Lab.CODEC.encode(rig, new ExtraInfo());
        var saved = Lab.CODEC.decode(encoded, new ExtraInfo()).clone();
        encoded.asDocument().remove("Stock");
        var older = Lab.CODEC.decode(encoded, new ExtraInfo());
        test.expect(stock(saved, id) == 2 && older.stock().isEmpty() && older.getAmount() == HEART.energy,
            "five shared slots survive save and clone, and older stations have empty stock");
        test.expect(rig.stock().getCapacity() == 5 && rig.port(Direction.UP).insert(carbide.withQuantity(1), false) == 1
                && rig.port(Direction.NORTH).insert(new ItemStack("Rock_Stone"), false) == 0
                && rig.port(Direction.DOWN).insert(casing, false) == 0
                && rig.port(Direction.DOWN).extract(10, stack -> true, false) == null
                && rig.port(null).extract(10, stack -> true, false) == null,
            "pipes can supply implant parts and cannot withdraw shared inputs through the chip output");
        var marked = casing.withMetadata("Keep", com.hypixel.hytale.codec.Codec.STRING, "Family");
        visit.give(0, marked);
        visit.give(1, carbide);
        visit.give(2, casing);
        var actor = visitor.ref().getReference();
        var pocket = actor.getStore().getComponent(actor, InventoryComponent.Storage.getComponentType()).getInventory();
        for (var host : List.of(Augmentations.RESEARCH, Augmentations.AUGMENTATION)) {
            var contacted = new java.util.concurrent.atomic.AtomicBoolean();
            try (var ignored = MachinePermissions.register(c -> {
                if (c.world() != world || !visitor.ref().getUuid().equals(c.builder())
                        || c.kind() != MachinePermissions.Kind.USE || !host.equals(c.action())) {
                    return MachinePermissions.Decision.PASS;
                }
                contacted.set(true);
                return MachinePermissions.Decision.DENY;
            })) {
                act(visitor, HEART, DISCOVER);
                test.expect(contacted.get() && !rig.knows(HEART) && !Augmentations.profile(visitor.ref()).knows(HEART)
                        && rig.getAmount() == HEART.energy && stock(rig, id) == 2 && stock(rig, carbide.getItemId()) == 1
                        && visit.count(id) == 8 && visit.count(carbide.getItemId()) == 2,
                    "a denied study contact preserves the complete mixed bill and both libraries at " + host);
            }
        }
        var away = desk();
        try (var ignored = MachinePermissions.register(c -> {
            if (c.world() == world && visitor.ref().getUuid().equals(c.builder()) && Augmentations.RESEARCH.equals(c.action())) {
                visitor.stand(away.x + 12.5, y + 2, away.z + .5);
            }
            return MachinePermissions.Decision.PASS;
        })) {
            act(visitor, HEART, DISCOVER);
            test.expect(!rig.knows(HEART) && rig.getAmount() == HEART.energy && stock(rig, id) == 2
                    && visit.count(id) == 8 && visit.count(carbide.getItemId()) == 2,
                "the last study contact cannot authorize payment after the wearer moved away");
        }
        visitor.stand(away.x + .5, y + 2, away.z + .5);
        var result = act(visitor, HEART, DISCOVER);
        test.expect(marked.equals(pocket.getItemStack((short) 0))
                && casing.withQuantity(2).equals(pocket.getItemStack((short) 2)),
            "study spends only the plain supplies even if a marked stack is first");
        visit.give(0, ItemStack.EMPTY);
        test.expect(result.startsWith("Research saved") && rig.knows(HEART)
                && rig.getAmount() == 0 && rig.stock().isEmpty() && stock(saved, id) == 2
                && visit.count(id) == 2 && visit.count(carbide.getItemId()) == 1,
            "research spends each shared partial stack first and takes exactly the balance from the wearer");
        visit.give(2, ItemStack.EMPTY);
        visit.give(0, ItemStack.EMPTY);
        visit.give(1, ItemStack.EMPTY);
        var fitting = StudyStockTests.alternatives() ? List.of(new ItemStack("Circuitry_Marine_Casing", 2),
            new ItemStack("Circuitry_Hazard_Casing", 1), new ItemStack("Circuitry_Violet_Casing", 1),
            new ItemStack("Circuitry_Graphite_Casing", 2), new ItemStack("Circuitry_Jade_Casing", 2))
            : List.of(HEART.fitting.getFirst().stack());
        test.expect(fitting.stream().allMatch(item -> rig.port(Direction.WEST).insert(item, false) == item.getQuantity())
                && act(visitor, HEART, INSTALL).startsWith("Fitted") && rig.stock().isEmpty()
                && Augmentations.profile(visitor.ref()).has(HEART), "an empty-handed visitor fits Pulse from station stock");
    }

    private void shareFitted(PretendPlayer visitor) {
        var second = spare();
        var lab = Augmentations.at(world, second.x, y, second.z);
        var profile = Augmentations.profile(visitor.ref());
        var desk = desk();
        visitor.stand(desk.x + .5, y + 2, desk.z + .5);
        UpgradeLabPage.open(visitor.ref(), world, second, false);
        test.expect(!lab.knows(HEART) && !lab.knows(NIGHT) && profile.has(HEART)
                && profile.has(NIGHT) && !profile.active(NIGHT) && profile.knows(FORTUNE) && !profile.has(FORTUNE),
            "an out-of-range catalogue preview leaves another station's library alone");
        visitor.stand(second.x + .5, y + 2, second.z + .5);
        var page = UpgradeLabPage.open(visitor.ref(), world, second, false);
        var saved = Lab.CODEC.decode(Lab.CODEC.encode(lab, new ExtraInfo()), new ExtraInfo()).clone();
        test.expect(page != null && saved.knows(HEART) && saved.knows(NIGHT) && !saved.knows(FORTUNE)
                && saved.getAmount() == 0 && saved.stock().isEmpty() && profile.has(HEART) && !profile.active(NIGHT),
            "opening a second rig shares passive and paused fitted designs without sharing unfitted research");
        visitor.stand(desk.x + .5, y + 2, desk.z + .5);
    }

    private void exercise(PretendPlayer visitor, Visit visit, Lab rig) {
        var player = visitor.ref();
        var ref = player.getReference();
        var store = ref.getStore();
        var manager = store.getComponent(ref, MovementManager.getComponentType());
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        var hp = stats.get(DefaultEntityStatTypes.getHealth());
        float health = hp.getMax(), speed = manager.getSettings().baseSpeed;
        mixedPayment(visitor, visit, rig);
        var baseScale = store.getComponent(ref, EntityScaleComponent.getComponentType());
        float natural = baseScale == null ? 1 : baseScale.getScale();
        for (var design : Implant.values()) {
            if (design == HEART) continue;
            var at = design.discipline == Discipline.ARCANE ? study() : desk();
            var station = Augmentations.at(world, at.x, y, at.z);
            visitor.stand(at.x + .5, y + 2, at.z + .5);
            var feed = ItemLookup.find(world, at.x, y, at.z, Direction.NORTH);
            var studyCost = StudyStockTests.bill(design, true);
            var fitCost = StudyStockTests.bill(design, false);
            var first = studyCost.getFirst().stack();
            int supplied;
            if (design == FORTUNE) {
                visitor.stand(at.x + 12.5, y + 2, at.z + .5);
                String distant = Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER);
                visitor.stand(at.x + .5, y + 2, at.z + .5);
                test.expect(distant.startsWith("Move within")
                        && Augmentations.operate(world, at.x, y, at.z, player, design, INSTALL).startsWith("Use an Augmentation")
                        && !station.knows(design) && station.getAmount() == design.energy
                        && studyCost.stream().allMatch(part -> stock(station, part.item()) == part.quantity()),
                    "a distant visitor and an invalid fitting request leave arcane research intact");
                supplied = first.getQuantity();
            } else {
                supplied = feed == null ? 0 : feed.insert(first.withQuantity(1), false);
                var rest = new ArrayList<>(studyCost);
                if (first.getQuantity() == 1) rest.removeFirst();
                else rest.set(0, new Implant.Part(first.getItemId(), first.getQuantity() - 1));
                give(visit, rest);
            }
            station.setEnergy(design.energy - 1);
            String unpaid = Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER);
            test.expect(supplied > 0 && unpaid.startsWith("Need") && !station.knows(design)
                    && stock(station, first.getItemId()) == supplied && station.getAmount() == design.energy - 1,
                design.title + " refuses a short energy payment without consuming the automated stock · " + unpaid);
            station.setEnergy(design.energy);
            if (design == SHELL && StudyStockTests.alternatives()) {
                var spring = new ItemStack("Circuitry_Ingot_Spring_Steel", 8);
                visit.give(0, spring.withQuantity(7));
                test.expect(Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER).startsWith("Carry")
                        && !station.knows(design) && station.getAmount() == design.energy
                        && stock(station, spring.getItemId()) == 1 && visit.count(spring.getItemId()) == 7
                        && visit.count("Circuitry_Ingot_Steel") == 15,
                    "the same Spring Steel cannot pay both the steel and dedicated Shell lines");
                visit.give(0, spring.withQuantity(6));
                visit.give(1, new ItemStack("Circuitry_Ingot_Steel", 17));
                test.expect(Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER).startsWith("Carry")
                        && !station.knows(design) && station.getAmount() == design.energy
                        && stock(station, spring.getItemId()) == 1 && visit.count(spring.getItemId()) == 6
                        && visit.count("Circuitry_Ingot_Steel") == 17,
                    "24 total bars still need eight suitable for the dedicated Shell line");
                visit.give(0, spring);
                visit.give(1, new ItemStack("Circuitry_Ingot_Steel", 15));
            }
            if (design == FORTUNE && StudyStockTests.alternatives()) {
                var blocks = feed.extract(32, stack -> "Rock_Crystal_Blue_Block".equals(stack.getItemId()), false);
                visit.give(0, new ItemStack("Ingredient_Crystal_Blue", 32));
                test.expect(blocks != null && blocks.getQuantity() == 32
                        && Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER).startsWith("Carry")
                        && station.getAmount() == design.energy && stock(station, "Rock_Gold_Brick") == 18
                        && visit.count("Ingredient_Crystal_Blue") == 32 && feed.insert(blocks, false) == 32,
                    "loose blue crystals cannot substitute for the storage blocks needed to research Fortune");
                visit.give(0, ItemStack.EMPTY);
            }
            if (design == FEED && StudyStockTests.alternatives()) {
                var meal = new ItemStack("Food_Bread");
                visit.give(4, meal.withMetadata("Owner", com.hypixel.hytale.codec.Codec.STRING, "Saved"));
                test.expect(Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER).startsWith("Carry")
                        && !station.knows(design) && station.getAmount() == design.energy
                        && stock(station, first.getItemId()) == supplied && visit.count("Plant_Grass_Lush") == 27
                        && visit.count("Ingredient_Life_Essence_Concentrated") == 64 && visit.count("Food_Bread") == 1,
                    "63 raw supplies, a named meal and 64 concentrates cannot pay for both Feeder requirements");
                visit.give(4, meal);
            }
            try (var ignored = MachinePermissions.register(c -> c.world() == world && player.getUuid().equals(c.builder())
                    && c.kind() == MachinePermissions.Kind.USE && design.discipline.block.equals(c.action())
                    ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS)) {
                Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER);
                test.expect(!station.knows(design) && !Augmentations.profile(player).knows(design)
                        && station.getAmount() == design.energy && stock(station, first.getItemId()) == supplied,
                    "denied " + design.discipline.label + " cannot unlock " + design.title);
            }
            String result = Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER);
            test.expect(station.knows(design) && station.getAmount() == 0 && station.stock().isEmpty()
                    && studyCost.stream().allMatch(p -> visit.count(p.item()) == 0)
                    && Augmentations.operate(world, at.x, y, at.z, player, design, DISCOVER).startsWith("Already"),
                "research " + design.title + " exactly once at " + at + " · " + result);
            if (design == FORTUNE) shareFitted(visitor);
            visitor.stand(desk().x + .5, y + 2, desk().z + .5);
            give(visit, fitCost);
            result = act(visitor, design, INSTALL);
            test.expect(Augmentations.profile(player).has(design) && rig.knows(design)
                    && fitCost.stream().allMatch(p -> visit.count(p.item()) == 0),
                "fit " + design.title + " · " + result);
        }
        var known = Augmentations.profile(player);
        var restored = Lab.CODEC.decode(Lab.CODEC.encode(rig, new ExtraInfo()), new ExtraInfo());
        test.expect(restored.knows(HEART) && restored.knows(FORTUNE) && restored.knows(NIGHT)
            && known.count() == 31, "shared research and all 31 fitted designs survive station reload");
        test.expect(!known.active(NIGHT) && act(visitor, NIGHT, SWITCH).contains("on") && known.active(NIGHT),
            "a wearer can activate a switch without another payment");
        var copy = AugmentProfile.CODEC.decode(AugmentProfile.CODEC.encode(known, new ExtraInfo()), new ExtraInfo()).clone();
        test.expect(copy.active(NIGHT) && act(visitor, NIGHT, SWITCH).contains("off") && !known.active(NIGHT)
            && copy.active(NIGHT), "switch state belongs to the saved wearer");
        test.expect(act(visitor, SMALL, SWITCH).contains("on") && act(visitor, TINY, SWITCH).contains("on")
                && !known.active(SMALL) && known.active(TINY), "a new size deactivates other size switches");
        var marker = new Vector3i(desk()).add(0, 7, 0);
        test.place(marker.x, marker.y, marker.z, "Circuitry_Uranium_Ore", Direction.UP);
        test.place(marker.x, marker.y - 1, marker.z, "Rock_Stone", Direction.UP);
        visitor.surveyOutline = null;
        test.expect(act(visitor, SIGHT, SWITCH).contains("on") && known.active(SIGHT), "enable ore sight at one eighth scale");
        test.later(world.getTps(), () -> {
            var outline = visitor.surveyOutline;
            test.expect(outline != null && outline.color.x() == .08f && outline.color.z() == 1f,
                "Ore sight outlines a Circuitry uranium vein hidden behind solid rock");
            visitor.surveyOutline = null;
            test.place(marker.x, marker.y, marker.z, "Ore_Iron_Stone", Direction.UP);
        });
        test.later(world.getTps() * 2, () -> {
            var outline = visitor.surveyOutline;
            test.expect(outline != null && outline.color.x() == .08f && outline.color.z() == 1f,
                "the wearer receives a private wireframe for ore behind solid rock");
            test.place(marker.x, marker.y, marker.z, "air", Direction.UP);
            test.place(marker.x, marker.y - 1, marker.z, "air", Direction.UP);
            visitor.surveyOutline = null;
            var scaled = store.getComponent(ref, EntityScaleComponent.getComponentType());
            test.expect(scaled != null && scaled.getScale() == natural / 8, "the wearer actually shrinks to one eighth scale");
            test.expect(hp.getMax() == health + 30 && Math.abs(manager.getSettings().baseSpeed - speed * 1.25f) < .001,
                "health and movement modifiers apply once");
            var abilities = new ImplantAbilityTests(test, world, desk(), visitor, visit);
            panel(visitor, () -> combinedSize(visitor, visit, natural, () -> abilities.run(speed, () -> {
                for (var implant : Implant.values()) if (known.has(implant)) act(visitor, implant, REMOVE);
                test.later(world.getTps() / 2, () -> {
                    var original = store.getComponent(ref, EntityScaleComponent.getComponentType());
                    test.expect(!foodSetting(known, "PreparedMeals") && !foodSetting(known, "RawIngredients"),
                        "removing Feeder withdraws both food permissions");
                    test.expect(hp.getMax() == health && manager.getSettings().baseSpeed == speed
                            && (original == null ? 1 : original.getScale()) == natural
                            && known.count() == 0 && known.knows(HEART), "removal restores native stats without losing research");
                    visit.finish();
                });
            })));
        });
    }

    private static boolean foodSetting(AugmentProfile profile, String key) {
        return AugmentProfile.CODEC.encode(profile, new ExtraInfo()).asDocument()
            .getBoolean(key, org.bson.BsonBoolean.FALSE).getValue();
    }

    private void panel(PretendPlayer visitor, Runnable then) {
        var profile = Augmentations.profile(visitor.ref());
        var ref = visitor.ref().getReference();
        var states = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType()).getMovementStates();
        visitor.input("Circuitry_Implants", InputActionTrigger.Started);
        test.later(5, () -> {
            visitor.input("Circuitry_Implants", InputActionTrigger.Completed);
            test.expect(visitor.hasPage() && "31 fitted".equals(visitor.text("Count"))
                    && visitor.seen().contains("#Switch16") && visitor.seen().contains("#Combine4")
                    && !visitor.seen().contains("#Combine6") && "Pulse".equals(visitor.text("Passive1"))
                    && "Vital core".equals(visitor.text("Passive15")) && "Gateway · Open".equals(visitor.text("Switch14 #Caption")),
                "the assigned key opens every fitted switch and passive design, got " + visitor.text("Count")
                    + " and " + visitor.text("Switch14 #Caption"));
            if (visitor.hasPage()) visitor.click("Combine4");
        });
        test.later(10, () -> {
            test.expect(!profile.active(SMALL) && profile.active(TINY) && visitor.text("Hint").contains("one eighth"),
                "Combine on the portable panel checks the same minimum size as the station");
            if (visitor.hasPage()) {
                visitor.click("Switch11");
                visitor.click("Switch11");
            }
        });
        test.later(15, () -> {
            test.expect(profile.active(NIGHT) && "Night · On".equals(visitor.text("Switch11 #Caption")),
                "a real panel switch changes the wearer once and reports the new state");
            if (visitor.hasPage()) visitor.click("Switch11");
        });
        test.later(20, () -> {
            test.expect(!profile.active(NIGHT), "the same portable control can restore a paused switch");
            test.expect(visitor.seen().contains("#Combine2") && "Diet".equals(visitor.text("Combine2 #Action"))
                    && visitor.text("Detail2").contains("Rations"),
                "the fitted Feeder row has a separate diet selector");
            if (visitor.hasPage() && visitor.seen().contains("#Combine2")) visitor.click("Combine2");
        });
        for (int i = 1; i <= 4; i++) {
            int diet = i % 4;
            test.later(20 + 5 * i, () -> {
                test.expect(!profile.active(FEED) && foodSetting(profile, "PreparedMeals") == ((diet & 1) != 0)
                        && foodSetting(profile, "RawIngredients") == ((diet & 2) != 0),
                    "the personal diet selector changes permissions without enabling Feeder · " + diet);
                if (diet != 0 && visitor.hasPage() && visitor.seen().contains("#Combine2")) visitor.click("Combine2");
            });
        }
        test.later(45, () -> {
            states.passenger = true;
            if (visitor.hasPage()) visitor.click("Switch11");
        });
        test.later(50, () -> {
            states.passenger = false;
            test.expect(!visitor.hasPage() && !profile.active(NIGHT), "new passenger state rejects a pending personal switch");
            if (visitor.hasPage()) visitor.dismiss();
            test.later(3, then);
        });
    }

    private float scale(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var size = ref.getStore().getComponent(ref, EntityScaleComponent.getComponentType());
        return size == null ? 1 : size.getScale();
    }

    private void combinedSize(PretendPlayer visitor, Visit visit, float natural, Runnable then) {
        var profile = Augmentations.profile(visitor.ref());
        test.expect(act(visitor, SMALL, COMBINE).contains("one eighth") && !profile.active(SMALL) && profile.active(TINY),
            "Compact and Micro alone cannot shrink below the one eighth minimum");
        CommandManager.get().handleCommand(visitor.ref(), "augment combine-large");
        int pause = world.getTps() / 2 + 4;
        test.later(pause, () -> {
            test.expect(profile.active(TINY) && profile.active(LARGE) && scale(visitor) == natural / 4,
                "the combine command leaves Micro active and Colossus doubles it to one quarter");
            visit.open(world, Augmentations.AUGMENTATION, desk());
        });
        test.later(pause + 4, () -> {
            int count = Implant.values().length, pages = Math.ceilDiv(count, 6);
            int page = Math.ceilDiv((SMALL.ordinal() + 1) * pages, count);
            for (int i = 0; i < page; i++) visitor.click("Next");
            visitor.click("Pick" + (SMALL.ordinal() - (page - 1) * count / pages + 1));
        });
        test.later(pause + 10, () -> {
            test.expect(SMALL.title.equals(visitor.text("Selection")) && visitor.seen().contains("#Combine"),
                "the station offers Combine alongside the familiar switch for a fitted size design");
            visitor.click("Combine");
        });
        test.later(2 * pause + 10, () -> {
            var saved = AugmentProfile.CODEC.decode(AugmentProfile.CODEC.encode(profile, new ExtraInfo()), new ExtraInfo());
            test.expect(saved.active(SMALL) && saved.active(LARGE) && saved.active(TINY) && scale(visitor) == natural * .1875f,
                "all three switches persist and produce three sixteenths of natural size");
            test.expect(act(visitor, LARGE, REMOVE).contains("one eighth") && profile.has(LARGE),
                "removal cannot leave an undersized combination");
            var roof = desk().add(0, 4, 0);
            test.place(roof.x, roof.y, roof.z, "Rock_Stone", Direction.UP);
            test.expect(act(visitor, TINY, REMOVE).contains("open space") && act(visitor, TINY, SWITCH).contains("open space")
                    && profile.active(TINY), "both removal and switching check the whole enlarged body under a roof");
            test.place(roof.x, roof.y, roof.z, "air", Direction.UP);
            act(visitor, TINY, SWITCH);
            visitor.click(BlockScreen.CLOSE);
        });
        test.later(3 * pause + 10, () -> {
            test.expect(scale(visitor) == natural * 1.5f, "Compact plus Colossus grows to one and a half after the roof clears");
            then.run();
        });
    }

    private void creativeGuest(PretendPlayer visitor, Runnable then) {
        var guest = new PretendPlayer(66);
        guest.join();
        test.when(guest::hasJoined, 45 * world.getTps(), () -> {
            if (!test.expect(guest.hasJoined(), "a second character joins the shared implant laboratory")) {
                then.run();
                return;
            }
            guest.keepUp(true);
            var ref = guest.ref().getReference();
            Player.setGameMode(ref, GameMode.Creative, ref.getStore());
            var at = arcane();
            var lab = Augmentations.at(world, at.x, y, at.z);
            guest.stand(at.x + .5, at.y + 2, at.z + .5);
            var parts = FORTUNE.research.getLast().stack();
            var feeder = ItemLookup.find(world, at.x, y, at.z, Direction.UP);
            lab.setEnergy(0);
            test.expect(feeder != null && feeder.insert(parts, false) == parts.getQuantity()
                    && feeder.insert(HEART.fitting.getFirst().stack(), false) == 0
                    && Augmentations.operate(world, at.x, y, at.z, guest.ref(), SIGHT, DISCOVER).contains(NIGHT.title),
                "Arcane stock accepts only relevant materials and Creative still respects prerequisites");
            test.expect(Augmentations.operate(world, at.x, y, at.z, guest.ref(), FORTUNE, DISCOVER).startsWith("Research saved")
                    && lab.knows(FORTUNE) && lab.getAmount() == 0 && stock(lab, parts.getItemId()) == parts.getQuantity(),
                "an unpowered Arcane Research Station supports Creative discovery without consuming shared supplies");
            lab.setEnergy(GATE.energy);
            test.expect(Augmentations.operate(world, at.x, y, at.z, guest.ref(), GATE, DISCOVER).startsWith("Research saved")
                    && lab.getAmount() == GATE.energy, "Creative discovery preserves stored energy even when fully funded");
            var chair = desk();
            var rig = Augmentations.at(world, chair.x, y, chair.z);
            var second = spare();
            guest.stand(second.x + .5, y + 2, second.z + .5);
            test.expect(!Augmentations.profile(guest.ref()).knows(NIGHT)
                    && Augmentations.operate(world, second.x, y, second.z, guest.ref(), NIGHT, INSTALL).startsWith("Fitted")
                    && Augmentations.profile(guest.ref()).has(NIGHT) && !Augmentations.active(guest.ref(), NIGHT),
                "a different wearer fits shared research at the second rig after the donor removed every implant");
            var fitting = HEART.fitting.getFirst().stack();
            rig.port(Direction.UP).insert(fitting, false);
            guest.stand(chair.x + 12.5, y + 2, chair.z + .5);
            test.expect(act(guest, HEART, INSTALL).startsWith("Move within"), "Creative still requires a nearby station");
            guest.stand(chair.x + .5, y + 2, chair.z + .5);
            test.expect(act(guest, HEART, INSTALL).startsWith("Fitted") && Augmentations.profile(guest.ref()).has(HEART)
                    && !Augmentations.profile(visitor.ref()).has(HEART) && stock(rig, fitting.getItemId()) == fitting.getQuantity(),
                "a Creative guest can fit shared research without consuming stock or changing the first wearer");
            // The other visitor will aim from this station. Leave their line of sight before testing Lunge.
            guest.stand(chair.x + 12.5, y + 2, chair.z + .5);
            var drops = new ArrayList<ItemStack>();
            test.expect(ScatterOnBreak.collect(world, BlockPos.pack(at.x, y, at.z),
                    () -> Blocks.place(world, at.x, y, at.z, "air", Direction.UP), drops::add)
                    && drops.equals(List.of(parts)) && feeder != null && feeder.insert(parts, false) == 0,
                "breaking a stocked lab returns each material once and invalidates the former feed port");
            new CircuitryGoalTests(test, world, guest, visitor, chair.x + 12, y + 24, chair.z).run(then);
        });
    }

    /** The isolated suite uses the real player death and respawn lifecycle after the ordinary UI fixture. */
    void death(PretendPlayer visitor, Runnable then) {
        var seat = desk();
        test.place(seat.x + 3, y, seat.z, SoulMachine.CRUCIBLE, Direction.UP);
        var visit = new Visit(visitor, () -> test.later(world.getTps(), () -> die(visitor, then)));
        visitor.stand(seat.x + .5, y + 2, seat.z + .5);
        for (var design : Arrays.asList(HEART, NIGHT, SMALL, REACH, DISTANT, LUNGE)) {
            give(visit, design.fitting);
            act(visitor, design, INSTALL);
        }
        act(visitor, NIGHT, SWITCH);
        var profile = Augmentations.profile(visitor.ref());
        test.expect(profile.has(HEART) && profile.active(NIGHT) && profile.has(SMALL) && !profile.active(SMALL),
            "fit one passive, one enabled and one disabled implant before the native death");
        reach(visitor, () -> fitChips(visitor, 0, visit::finish));
    }

    /** Printed chips and researched implants have separate fitted sets on the same character. */
    private void fitChips(PretendPlayer visitor, int index, Runnable done) {
        var chips = Augment.values();
        if (index == chips.length) {
            CommandManager.get().handleCommand(visitor.ref(), "augment menu");
            test.later(6, () -> {
                test.expect(visitor.hasPage() && "12 fitted".equals(visitor.text("Count"))
                        && "Prospector · chip".equals(visitor.text("Passive4"))
                        && "Surveyor · chip".equals(visitor.text("Passive9"))
                        && "Night · On".equals(visitor.text("Switch3 #Caption")),
                    "the menu command lists the six printed chips alongside fitted designs");
                if (visitor.hasPage()) {
                    visitor.click("Switch16");
                    visitor.click("Combine3");
                    visitor.click(BlockScreen.CLOSE);
                }
                test.later(4, () -> {
                    test.expect(!visitor.hasPage() && Augmentations.profile(visitor.ref()).active(NIGHT),
                        "unfitted switches and forged combine actions leave the wearer unchanged");
                    done.run();
                });
            });
            return;
        }
        var seat = desk();
        var lab = Augmentations.at(world, seat.x, seat.y, seat.z);
        var chip = chips[index];
        lab.setEnergy(Augmentations.FIT_COST);
        lab.input().setItemStackForSlot((short) 0, new ItemStack(chip.item()));
        String result = Augmentations.fit(world, seat.x, seat.y, seat.z, visitor.ref(), chip);
        test.when(() -> !lab.busy(), 3 * world.getTps(), () -> {
            test.expect(Augmentations.fitted(visitor.ref(), chip) && lab.input().isEmpty() && lab.getAmount() == 0,
                "calibrate the printed " + chip.title() + " chip before death · " + result);
            fitChips(visitor, index + 1, done);
        });
    }

    private void reach(PretendPlayer visitor, Runnable done) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var before = store.getComponent(ref, Player.getComponentType()).getGameMode();
        var rotation = new Rotation3f(head.getRotation());
        byte active = bar.getActiveSlot();
        short slot = active < 0 ? 0 : active;
        if (before != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        if (active < 0) bar.setActiveSlot((byte) slot, ref, store);
        var pick = new ItemStack("Tool_Pickaxe_Mithril");
        bar.getInventory().setItemStackForSlot(slot, pick, false);
        head.setRotation(new Rotation3f());
        var look = TargetUtil.getLook(ref, store);
        var aim = new Vector3d(look.getPosition()).fma(8.5, look.getDirection()).floor();
        int bx = (int) aim.x, by = (int) aim.y, bz = (int) aim.z;
        test.place(bx, by, bz, "Rock_Stone", Direction.UP);
        test.expect(act(visitor, REACH, SWITCH).startsWith("Aim"), "Reach alone cannot strike eight blocks away");
        act(visitor, DISTANT, SWITCH);
        String result = act(visitor, REACH, SWITCH);
        var after = bar.getInventory().getItemStack(slot);
        test.expect(result.startsWith("Extended") && after != null && after.getDurability() < pick.getDurability(),
            "Remote sends a native pickaxe strike and wears the tool · " + result);
        test.place(bx, by, bz, "air", Direction.UP);
        var sword = new ItemStack("Weapon_Sword_Iron");
        bar.getInventory().setItemStackForSlot(slot, sword, false);
        var point = new Vector3d(look.getPosition()).fma(3.6, look.getDirection()).sub(0, .25, 0);
        var target = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(point), new Rotation3f());
        // Wait for the server's entity index before asking the pilot to swing at the new creature.
        test.when(() -> {
            if (target == null || !target.first().isValid()) return true;
            var aimNow = TargetUtil.getLook(ref, store);
            var eye = new Vector3d(aimNow.getPosition()).fma(3.6, aimNow.getDirection());
            store.getComponent(target.first(), TransformComponent.getComponentType())
                .setPosition(new Vector3d(eye).sub(0, .25, 0));
            return Creatures.touching(world, new Vector3d(eye).sub(.1, .1, .1), new Vector3d(eye).add(.1, .1, .1))
                .contains(target.first());
        }, world.getTps(), () -> {
            var health = target == null || !target.first().isValid() ? null
                : store.getComponent(target.first(), EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
            float initial = health == null ? 0 : health.get();
            String strike = act(visitor, LUNGE, SWITCH);
            var used = bar.getInventory().getItemStack(slot);
            test.expect(health != null && health.get() < initial && strike.equals("Lunge.")
                    && used != null && used.getDurability() < sword.getDurability()
                    && act(visitor, LUNGE, SWITCH).equals("Recovering."),
                "Lunge damages its live target at 3.6 blocks and respects weapon wear and recovery · " + strike);
            if (target != null && target.first().isValid()) store.removeEntity(target.first(), RemoveReason.REMOVE);
            test.later(world.getTps() + 3, () -> automaticLunge(visitor, () ->
                new ReachTests(test, world, x + 7, y + 17, z + 4).run(visitor, () -> act(visitor, DISTANT, SWITCH), () -> {
                head.setRotation(rotation);
                if (active < 0) bar.setActiveSlot(active, ref, store);
                if (before != GameMode.Adventure) Player.setGameMode(ref, before, store);
                done.run();
            })));
        });
    }

    private void automaticLunge(PretendPlayer visitor, Runnable done) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var bar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        short slot = bar.getActiveSlot();
        var sword = new ItemStack("Weapon_Sword_Iron");
        bar.getInventory().setItemStackForSlot(slot, sword, false);
        head.setRotation(new Rotation3f(0, (float) Math.PI, 0));
        var look = TargetUtil.getLook(ref, store);
        var eye = new Vector3d(look.getPosition()).fma(3.7, look.getDirection());
        var point = new Vector3d(eye).sub(0, .25, 0);
        // Keep the creature from falling out of this ray between the start and release of the sword swing.
        var floor = new Vector3i((int) Math.floor(eye.x), (int) Math.floor(eye.y) - 1, (int) Math.floor(eye.z));
        boolean platform = Blocks.isClear(Blocks.type(world, floor.x, floor.y, floor.z));
        if (platform) test.place(floor.x, floor.y, floor.z, "Rock_Stone", Direction.UP);
        var target = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(point), new Rotation3f());
        var type = InteractionType.Primary;
        var root = HeldToolAssetTests.binding(sword, type);
        var managers = InteractionModule.get().getInteractionManagerComponent();
        if (!test.expect(root != null && target != null, "prepare the sword swing and a distant live target")) {
            if (platform) test.place(floor.x, floor.y, floor.z, "air", Direction.UP);
            done.run();
            return;
        }
        test.when(() -> {
            if (!target.first().isValid()) return true;
            store.getComponent(target.first(), TransformComponent.getComponentType()).setPosition(new Vector3d(point));
            return Creatures.touching(world, new Vector3d(eye).sub(.1, .1, .1), new Vector3d(eye).add(.1, .1, .1))
                .contains(target.first());
        }, world.getTps(), () -> {
            var enemy = target.first();
            if (!test.expect(enemy.isValid(), "the sword target remains loaded")) {
                if (platform) test.place(floor.x, floor.y, floor.z, "air", Direction.UP);
                done.run();
                return;
            }
            var health = store.getComponent(enemy, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth());
            float initial = health.get();
            store.getComponent(enemy, TransformComponent.getComponentType()).setPosition(new Vector3d(point));
            boolean[] started = {false};
            store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                for (int i = 0; i < chunk.size(); i++) {
                    if (!chunk.getReferenceTo(i).equals(ref)) continue;
                    var manager = chunk.getComponent(i, managers);
                    var context = InteractionContext.forInteraction(manager, ref, type, buffer);
                    started[0] = manager.tryStartChain(ref, buffer, type, context, root);
                }
            });
            test.expect(started[0], "start the sword primary interaction");
            long release = world.getTick() + Math.max(3, world.getTps() / 6);
            test.when(() -> {
                if (enemy.isValid()) store.getComponent(enemy, TransformComponent.getComponentType()).setPosition(new Vector3d(point));
                // A headless player has no input loop. Report a released click with no client hits.
                if (world.getTick() >= release) {
                    for (var chain : store.getComponent(ref, managers).getChains().values()) {
                        if (chain.getType() != type || chain.getInitialRootInteraction() != root) continue;
                        var action = chain.getInteraction(chain.getOperationIndex());
                        if (action != null && action.getServerState() != null) {
                            var released = new InteractionSyncData(action.getServerState());
                            released.state = InteractionState.Finished;
                            released.progress = 1;
                            released.chainingIndex = 0;
                            released.chargeValue = .1f;
                            action.setClientState(released);
                        }
                        chain.setClientState(InteractionState.Finished);
                    }
                }
                return health.get() < initial && store.getComponent(ref, managers).getChains().isEmpty();
            }, 2 * world.getTps(), () -> {
                var used = bar.getInventory().getItemStack(slot);
                float damage = initial - health.get();
                // Native damage handling can apply the weapon's own fractional durability cost.
                boolean worn = used != null && used.getDurability() < sword.getDurability();
                String response = act(visitor, LUNGE, SWITCH);
                test.expect(damage == Math.min(initial, 8f) && worn && response.equals("Recovering."),
                    "one automatic Lunge at 3.7 blocks damages the target, wears the sword and starts recovery · "
                        + damage + " of " + initial + " HP · " + response);
                if (enemy.isValid()) store.removeEntity(enemy, RemoveReason.REMOVE);
                if (platform) test.place(floor.x, floor.y, floor.z, "air", Direction.UP);
                done.run();
            });
        });
    }

    @SuppressWarnings("deprecation")
    private void die(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        visitor.stand(desk().x + .5, y + 2, desk().z + .5);
        var collector = SoulMachines.at(world, desk().x + 3, y, desk().z);
        int initial = collector.souls();
        DeathComponent.tryAddComponent(ref.getStore(), ref, new Damage(Damage.NULL_SOURCE, DamageCause.FALL, 200));
        test.later(5, () -> {
            test.expect(collector.souls() == initial + 1, "a player death supplies one soul to a nearby crucible");
            if (!test.expect(ref.isValid() && ref.getStore().getComponent(ref, DeathComponent.getComponentType()) != null,
                    "the pilot enters native death state")) {
                then.run();
                return;
            }
            var result = DeathComponent.respawn(ref.getStore(), ref);
            test.when(result::isDone, world.getTps() * 20, () -> {
                if (!test.expect(result.isDone() && !result.isCompletedExceptionally(), "complete native server respawn")) {
                    then.run();
                    return;
                }
                test.later(world.getTps(), () -> {
                    var revived = visitor.ref().getReference();
                    var restored = Augmentations.profile(visitor.ref());
                    test.expect(collector.souls() == initial + 1, "respawn cannot duplicate the player's soul");
                    test.expect(revived != null && revived.isValid()
                            && revived.getStore().getComponent(revived, DeathComponent.getComponentType()) == null
                            && restored != null && restored.knows(TINY) && restored.knows(FORTUNE)
                            && restored.has(HEART) && restored.active(NIGHT) && restored.has(SMALL) && !restored.active(SMALL),
                        "known designs, installed augments and independent switches survive a real respawn");
                    test.expect(restored != null && Arrays.stream(Augment.values())
                            .allMatch(chip -> restored.fitted(chip) && restored.unlocked(chip)),
                        "all six printed chips stay fitted and unlocked after native respawn");
                    then.run();
                });
            });
        });
    }
}
