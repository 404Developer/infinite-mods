package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.asset.type.model.config.ModelAsset;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.nameplate.Nameplate;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HealthRegenState;
import com.hypixel.hytale.server.core.modules.entity.component.PersistentDisplayName;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.arcane.MobContainer;
import com.hytaleinfinite.circuitry.arcane.SoulMachine;
import com.hytaleinfinite.circuitry.arcane.SoulMachines;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.joml.Vector3d;

import static com.hytaleinfinite.circuitry.arcane.SoulMachine.*;

/** Capture and save an individual bird, then verify exactly what the crowded farm reproduces. */
final class BeaconTests {
    private static final String NAME = "Tangerine";
    private static final String LOOT = "Ingredient_Bar_Iron";
    private static final String GEAR = "Weapon_Sword_Iron";
    private static final String TRAITS = "CircuitryMobTraits";
    private final SelfTest test;
    private final World world;
    private final int x, y, z;
    private final UUID owner;
    private final List<Ref<EntityStore>> crowd = new ArrayList<>();
    private ItemStack sample;
    private Model.ModelReference appearance;
    private UUID identity;
    private boolean frozen, spawning;

    BeaconTests(SelfTest test, World world, int x, int y, int z, UUID owner) {
        this.test = test;
        this.world = world;
        this.x = x;
        this.y = y;
        this.z = z;
        this.owner = owner;
    }

    private SoulMachine beacon() { return SoulMachines.at(world, x, y, z); }

    /** Compare every installed role with the server's spawnable list before trying a real reproduction. */
    void roles() {
        var npc = NPCPlugin.get();
        var spawnable = new java.util.HashSet<>(npc.getRoleTemplateNames(true));
        int accepted = 0, excluded = 0, templates = 0;
        var wrong = new ArrayList<String>();
        for (String role : npc.getRoleTemplateNames(false)) {
            var key = role.toLowerCase(java.util.Locale.ROOT);
            boolean debug = key.startsWith("test_") || key.startsWith("debug");
            boolean allow = spawnable.contains(role) && !debug;
            var specimen = new MobContainer.Imprint(role, 1, 1, 1);
            var item = specimen.item();
            if (allow != specimen.equals(MobContainer.sample(item)) || allow != beacon().accepts(0, item)) wrong.add(role);
            if (allow) accepted++;
            else if (spawnable.contains(role)) excluded++;
            else templates++;
        }
        test.expect(accepted > 0 && wrong.isEmpty(),
            "the installed role catalogue accepts " + accepted + " spawnable roles and rejects " + excluded
                + " test roles and " + templates + " templates. Differences " + wrong);
    }

    private static boolean apply(Ref<EntityStore> bird, String id, float seconds) {
        var effects = bird.getStore().getComponent(bird, EffectControllerComponent.getComponentType());
        var effect = EntityEffect.getAssetMap().getAsset(id);
        return effects != null && effect != null
            && effects.addEffect(bird, effect, seconds, OverlapBehavior.OVERWRITE, bird.getStore(), bird);
    }

    private static ActiveEntityEffect condition(Ref<EntityStore> bird, String id) {
        var effects = bird.getStore().getComponent(bird, EffectControllerComponent.getComponentType());
        return effects == null ? null : effects.getActiveEffects().get(EntityEffect.getAssetMap().getIndex(id));
    }

    void prepare(Ref<EntityStore> bird) {
        var store = bird.getStore();
        // The default Fire immunity asset is permanent. Use a timed instance, then shorten its live timer.
        test.expect(apply(bird, "Immunity_Fire", 240) && apply(bird, "Immunity_Fire", 120)
                && apply(bird, "Antidote", 24.5f) && apply(bird, "Red_Flash", 30),
            "give the captured bird two timed conditions and a transient hit flash");
        test.expect(apply(bird, "Stoneskin", 9.5f) && apply(bird, "FruitVeggie_Buff_T1", 31.5f),
            "the live bird carries a movement effect and a native maximum stamina buff");
        var fire = condition(bird, "Immunity_Fire");
        test.expect(fire != null && fire.getInitialDuration() == 240 && fire.getRemainingDuration() == 120
                && !fire.isInfinite() && bird.equals(fire.getOwner()),
            "the live fire immunity has 120 seconds remaining and an owner reference");
        var effects = store.getComponent(bird, EffectControllerComponent.getComponentType());
        var immunity = EntityEffect.getAssetMap().getAsset("Immunity_Poison");
        test.expect(effects != null && immunity != null && effects.addEffect(bird, immunity, store)
                && condition(bird, "Immunity_Poison").isInfinite(), "the bird also has permanent poison immunity");
        store.putComponent(bird, Nameplate.getComponentType(), new Nameplate("Flock A"));
        store.putComponent(bird, PersistentDisplayName.getComponentType(), new PersistentDisplayName(Message.raw(NAME)));
        var inventory = store.getComponent(bird, InventoryComponent.Storage.getComponentType());
        if (inventory == null || inventory.getInventory().getCapacity() == 0) {
            inventory = new InventoryComponent.Storage((short) 1);
            store.putComponent(bird, InventoryComponent.Storage.getComponentType(), inventory);
        }
        inventory.getInventory().setItemStackForSlot((short) 0, new ItemStack(LOOT, 3), false);
        var gear = new InventoryComponent.Hotbar((short) 3);
        store.putComponent(bird, InventoryComponent.Hotbar.getComponentType(), gear);
        test.expect(gear.getInventory().setItemStackForSlot((short) 0, new ItemStack(GEAR), false).succeeded(),
            "give the original creature a real weapon distinct from its storage");
        var current = store.getComponent(bird, ModelComponent.getComponentType()).getModel();
        var asset = ModelAsset.getAssetMap().getAsset(current.getModelAssetId());
        var large = Model.createScaledModel(asset, asset.getMaxScale(), current.getRandomAttachmentIds());
        store.putComponent(bird, ModelComponent.getComponentType(), new ModelComponent(large));
        store.getComponent(bird, BoundingBox.getComponentType()).setBoundingBox(large.getBoundingBox());
        appearance = large.toReference();
        test.expect(large.getBoundingBox().max.y > 1 && large.getBoundingBox().max.y < 2,
            "a large live bird requires two blocks of headroom");
        identity = store.getComponent(bird, UUIDComponent.getComponentType()).getUuid();
        var healing = new HealthRegenState();
        healing.setRegenEnabled(false);
        store.putComponent(bird, HealthRegenState.getComponentType(), healing);
        store.getComponent(bird, EntityStatMap.getComponentType()).setStatValue(DefaultEntityStatTypes.getHealth(), 17);
    }

    void save(ItemStack captured) {
        if (ItemStack.isEmpty(captured)) return;
        var info = new ExtraInfo();
        var encoded = ItemStack.CODEC.encode(captured, info);
        sample = ItemStack.CODEC.decode(encoded, info);
        var imprint = MobContainer.sample(sample);
        String record = encoded.asDocument().toJson();
        test.expect(imprint != null && imprint.traits() != null && record.contains(NAME)
                && !record.contains(LOOT) && !record.contains(GEAR) && identity != null && !record.contains(identity.toString()),
            "the saved imprint records the individual without carrying the creature's inventory, weapon or identity");
        test.expect(record.contains("Immunity_Fire") && record.contains("Antidote") && !record.contains("Red_Flash"),
            "a saved imprint keeps supported conditions by name and drops the hit flash");
        test.expect(record.contains("Stoneskin") && record.contains("FruitVeggie_Buff_T1"),
            "the imprint includes both Stoneskin and the safe maximum stamina buff");
        test.expect(MobContainer.sample(sample.withMetadata("CircuitryMobHeight", Codec.STRING, "bad")) == null,
            "invalid saved dimensions cannot spawn a creature or interrupt the beacon tick");
        checkConditions();
    }

    private static BsonDocument traits(ItemStack stack) {
        return ItemStack.CODEC.encode(stack, new ExtraInfo()).asDocument().getDocument("Metadata")
            .getDocument(TRAITS, new BsonDocument());
    }

    private void checkConditions() {
        var original = traits(sample);
        if (!test.expect(original.isArray("Conditions"), "saved traits contain live effect timers")) return;
        var changed = original.clone();
        var entries = changed.getArray("Conditions");
        entries.add(BsonDocument.parse("{Effect:'Immunity_Fire',Seconds:1000.0}"));
        entries.add(BsonDocument.parse("{Effect:'Stun',Permanent:true}"));
        entries.add(BsonDocument.parse("{Effect:'Vulnerable',Seconds:-5.0}"));
        entries.add(BsonDocument.parse("{Effect:'Immunity_Webs',Seconds:1.0E30}"));
        entries.add(BsonDocument.parse("{Effect:'Slow'}").append("Seconds", new BsonDouble(Double.NaN)));
        entries.add(BsonDocument.parse("{Effect:'Poison',Seconds:5.0}"));
        entries.add(BsonDocument.parse("{Effect:'FruitVeggie_Buff_T2',Seconds:20.0}"));
        entries.add(BsonDocument.parse("{Effect:'HealthRegen_Buff_Raw',Seconds:20.0}"));
        entries.add(BsonDocument.parse("{Effect:'Creative',Seconds:5.0}"));
        entries.add(BsonDocument.parse("{Effect:'Missing_Effect',Seconds:5.0}"));
        var clean = MobContainer.sample(sample.withMetadata(TRAITS, changed));
        test.expect(clean != null && original.getArray("Conditions").equals(traits(clean.item()).getArray("Conditions", new BsonArray())),
            "unsafe, unknown, duplicate and invalid timers cannot enter an imprint or extend a valid timer");
        changed.remove("Conditions");
        var legacy = MobContainer.sample(sample.withMetadata(TRAITS, changed));
        test.expect(legacy != null && legacy.traits() != null && NAME.equals(traits(legacy.item()).getString("Name").getValue()),
            "an older imprint with no conditions still keeps its name");
    }

    void begin(Runnable done) {
        var imprint = MobContainer.sample(sample);
        if (!test.expect(imprint != null, "reload the captured imprint for the crowded farm")) {
            done.run();
            return;
        }
        var config = world.getWorldConfig();
        frozen = config.isAllNPCFrozen();
        spawning = config.isSpawningNPC();
        config.setSpawningNPC(true);
        config.setIsAllNPCFrozen(false);
        var machine = beacon();
        machine.input().removeItemStackFromSlot((short) 0);
        var accepted = machine.input().setItemStackForSlot((short) 0, sample).succeeded();
        test.expect(accepted && SoulMachines.cage(world, x, y, z, imprint),
            "the captured bird fits the existing cage · " + imprint.dimensions());
        var npc = NPCPlugin.get();
        var store = world.getEntityStore().getStore();
        for (int i = 0; i < 20; i++) {
            int bx = x + i % 10 - 5, bz = z + 2 + i / 10;
            Blocks.place(world, bx, y - 1, bz, "Rock_Stone", Direction.UP);
            var bird = npc.spawnNPC(store, "Chicken", null, new Vector3d(bx + .5, y + .05, bz + .5), new Rotation3f());
            if (bird != null) crowd.add(bird.first());
        }
        var denied = MachinePermissions.register(c -> c.world() == world && c.action().equals(BEACON)
            && owner.equals(c.builder()) && c.kind() == MachinePermissions.Kind.USE
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        machine.input().setItemStackForSlot((short) 1, new ItemStack(BLOOM, imprint.price()));
        machine.command(owner, "Start");
        int wait = Math.max(25, world.getTps());
        test.later(wait, () -> {
            denied.close();
            var birds = near();
            long total = birds.stream().filter(crowd::contains).count();
            test.expect(total >= 16 && machine.souls() == imprint.price() && machine.state() == State.NO_SPACE,
                "a denied spawn spends nothing beside " + total + " live birds · " + machine.state());
            lowRoof(birds, imprint.price(), done);
        });
    }

    private void lowRoof(List<Ref<EntityStore>> before, int price, Runnable done) {
        boolean[] lowered = {false};
        var listener = MachinePermissions.register(c -> {
            if (c.world() != world || !c.action().equals(BEACON) || !owner.equals(c.builder())
                    || c.kind() != MachinePermissions.Kind.USE) return MachinePermissions.Decision.PASS;
            if (c.x() != x || c.y() != y + 1 || c.z() != z) return MachinePermissions.Decision.DENY;
            if (!lowered[0]) {
                test.place(x, y + 2, z, "Rock_Stone", Direction.UP);
                lowered[0] = true;
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(2 * world.getTps(), () -> {
            listener.close();
            var machine = beacon();
            var added = near().stream().filter(r -> !before.contains(r) && !crowd.contains(r)).toList();
            test.expect(lowered[0] && added.isEmpty() && machine.souls() == price && machine.running()
                    && machine.state() == State.NO_SPACE,
                "a ceiling lowered during permission blocks the saved large bird without spending souls · "
                    + added.size() + " spawned, " + machine.souls() + " souls, " + machine.state());
            test.place(x, y + 2, z, "air", Direction.UP);
            restartedOrder(before, price, done);
        });
    }

    private void restartedOrder(List<Ref<EntityStore>> before, int price, Runnable done) {
        var machine = beacon();
        int[] changes = {0};
        var listener = MachinePermissions.register(c -> {
            if (c.world() == world && c.action().equals(BEACON) && owner.equals(c.builder())
                    && c.kind() == MachinePermissions.Kind.USE
                    && machine.command(owner, "Stop") && machine.command(owner, "Start")) changes[0]++;
            return MachinePermissions.Decision.PASS;
        });
        test.later(world.getTps(), () -> {
            listener.close();
            test.expect(changes[0] >= 2 && machine.running() && machine.souls() == price
                    && near().stream().allMatch(r -> before.contains(r) || crowd.contains(r)),
                "a beacon restarted in every spawn callback retains the imprint and payment");
            changedOrder(before, price, true, done);
        });
    }

    private void changedOrder(List<Ref<EntityStore>> before, int price, boolean stop, Runnable done) {
        var machine = beacon();
        boolean[] changed = {false};
        var listener = MachinePermissions.register(c -> {
            if (!changed[0] && c.world() == world && c.action().equals(BEACON) && owner.equals(c.builder())
                    && c.kind() == MachinePermissions.Kind.USE) {
                changed[0] = stop ? machine.command(owner, "Stop")
                    : machine.input().removeItemStackFromSlot((short) 0).succeeded();
            }
            return MachinePermissions.Decision.PASS;
        });
        test.later(Math.max(18, world.getTps() / 2), () -> {
            listener.close();
            var birds = near();
            boolean spawned = birds.stream().anyMatch(r -> !before.contains(r) && !crowd.contains(r)
                && "Chicken".equals(r.getStore().getComponent(r, NPCComponent.getComponentType()).getRoleName()));
            test.expect(changed[0] && !spawned && machine.souls() == price
                    && (stop ? !machine.running() : machine.sample() == null),
                (stop ? "stopping a beacon" : "removing its imprint")
                    + " during spawn authorization preserves the full payment without producing a child");
            if (!stop) machine.input().setItemStackForSlot((short) 0, sample);
            machine.command(owner, "Start");
            if (stop) changedOrder(birds, price, false, done);
            else test.later(Math.max(25, world.getTps()), () -> children(birds, done));
        });
    }

    private List<Ref<EntityStore>> near() {
        return Creatures.touching(world, new Vector3d(x - 8, y - 8, z - 8), new Vector3d(x + 9, y + 9, z + 9))
            .stream().filter(r -> r.isValid() && r.getStore().getComponent(r, NPCComponent.getComponentType()) != null).toList();
    }

    private void children(List<Ref<EntityStore>> before, Runnable done) {
        var store = world.getEntityStore().getStore();
        var born = near().stream().filter(r -> !before.contains(r) && !crowd.contains(r))
            .filter(r -> "Chicken".equals(store.getComponent(r, NPCComponent.getComponentType()).getRoleName())).toList();
        test.expect(born.size() == 1 && beacon().state() == State.DONE && beacon().souls() == 0
                && !beacon().running() && beacon().sample() != null,
            "a paid beacon spawns exactly once while the farm still has " + before.size() + " neighbors · " + beacon().state());
        for (var ref : born) {
            var display = store.getComponent(ref, PersistentDisplayName.getComponentType());
            var plate = store.getComponent(ref, Nameplate.getComponentType());
            var hp = store.getComponent(ref, EntityStatMap.getComponentType()).get(DefaultEntityStatTypes.getHealth()).get();
            var model = store.getComponent(ref, ModelComponent.getComponentType()).getModel().toReference();
            var id = store.getComponent(ref, UUIDComponent.getComponentType()).getUuid();
            test.expect(!id.equals(identity), "a captured bird receives a new identity");
            test.expect(display != null && NAME.equals(display.getDisplayName().getRawText())
                    && plate != null && "Flock A".equals(plate.getText()),
                "both names survive spawning · " + (display == null ? "no name" : display.getDisplayName().getRawText())
                + " / " + (plate == null ? "no plate" : plate.getText()));
            var healing = store.getComponent(ref, HealthRegenState.getComponentType());
            test.expect(healing != null && !healing.isRegenEnabled() && hp == 17,
                "a non-regenerating bird keeps the original 17 HP · " + hp + " HP");
            var fire = condition(ref, "Immunity_Fire");
            test.expect(fire != null && fire.getOwner() == null && !fire.isInfinite()
                    && fire.getInitialDuration() == 120 && fire.getRemainingDuration() > 118 && fire.getRemainingDuration() <= 120,
                "the new bird resumes 120 s of fire immunity without the former owner · "
                    + (fire == null ? "missing" : fire.getRemainingDuration() + " s"));
            var antidote = condition(ref, "Antidote");
            test.expect(antidote != null && antidote.getOwner() == null && antidote.getInitialDuration() == 24.5f
                    && condition(ref, "Red_Flash") == null,
                "a second fractional timer survives beside fire immunity and no hit flash replays");
            var skin = condition(ref, "Stoneskin");
            var stamina = condition(ref, "FruitVeggie_Buff_T1");
            test.expect(skin != null && skin.getOwner() == null && skin.getInitialDuration() == 9.5f
                    && stamina != null && stamina.getOwner() == null && stamina.getInitialDuration() == 31.5f,
                "a child resumes timed Stoneskin and stamina capacity without copying either source actor");
            var poison = condition(ref, "Immunity_Poison");
            test.expect(poison != null && poison.isInfinite() && poison.getOwner() == null,
                "genuine permanent immunity is distinct from a time-limited one");
            test.expect(appearance.equals(model), "saved markings and model scale survive spawning");
            var shape = store.getComponent(ref, BoundingBox.getComponentType());
            test.expect(shape != null && shape.getBoundingBox().max.y > 1
                    && Math.abs(shape.getBoundingBox().max.y - store.getComponent(ref, ModelComponent.getComponentType())
                        .getModel().getBoundingBox().max.y) < 1e-4,
                "the new bird's collision height agrees with its saved large model");
            boolean empty = true;
            for (var type : InventoryComponent.EVERYTHING) {
                var inventory = store.getComponent(ref, type);
                if (inventory != null && !inventory.getInventory().isEmpty()) empty = false;
            }
            test.expect(empty, "no equipment or inventory accompanies the new individual");
        }
        for (var ref : crowd) if (ref.isValid()) store.removeEntity(ref, RemoveReason.REMOVE);
        if (born.size() == 1 && beacon().sample() != null) {
            second(born.getFirst(), done);
        } else direct(done);
    }

    private void second(Ref<EntityStore> first, Runnable done) {
        var store = first.getStore();
        var effects = store.getComponent(first, EffectControllerComponent.getComponentType());
        effects.removeEffect(first, EntityEffect.getAssetMap().getIndex("Immunity_Fire"), store);
        store.getComponent(first, TransformComponent.getComponentType()).setPosition(new Vector3d(x + 4.5, y + .05, z + 2.5));
        var sample = beacon().sample();
        beacon().input().setItemStackForSlot((short) 1, new ItemStack(BLOOM, sample.price()));
        beacon().command(owner, "Start");
        test.later(Math.max(25, world.getTps()), () -> {
            var born = near().stream().filter(r -> !r.equals(first) && !crowd.contains(r))
                .filter(r -> NAME.equals(store.getComponent(r, PersistentDisplayName.getComponentType()) == null ? ""
                    : store.getComponent(r, PersistentDisplayName.getComponentType()).getDisplayName().getRawText())).toList();
            var fire = born.size() == 1 ? condition(born.getFirst(), "Immunity_Fire") : null;
            test.expect(first.isValid() && condition(first, "Immunity_Fire") == null && fire != null
                    && fire.getInitialDuration() == 120 && fire.getRemainingDuration() > 118 && fire.getOwner() == null
                    && condition(first, "Antidote") != condition(born.getFirst(), "Antidote")
                    && beacon().souls() == 0 && !beacon().running(),
                "clearing one offspring's condition leaves the sample and the next offspring's timer independent");
            for (var ref : born) store.removeEntity(ref, RemoveReason.REMOVE);
            if (first.isValid()) store.removeEntity(first, RemoveReason.REMOVE);
            direct(done);
        });
    }

    private void direct(Runnable done) {
        var station = beacon();
        station.input().removeItemStackFromSlot((short) 0);
        test.expect(!station.command(UUID.randomUUID(), "Capture") && station.command(owner, "Capture")
                && station.clone().capturing() && !station.command(owner, "Start")
                && !station.input().setItemStackForSlot((short) 0, sample).succeeded(),
            "only the owner can arm an empty beacon and a second imprint cannot enter it");
        var denied = MachinePermissions.register(c -> c.world() == world && c.action().equals(BEACON)
            && owner.equals(c.builder()) && c.kind() == MachinePermissions.Kind.ATTACK
            ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
        var store = world.getEntityStore().getStore();
        var point = new Vector3d(x + .5, y + 1.01, z + .5);
        var bird = NPCPlugin.get().spawnNPC(store, "Chicken", null, point, new Rotation3f());
        test.expect(bird != null && apply(bird.first(), "Immunity_Fall", 80),
            "the visitor carries a timed condition before direct capture");
        int period = Math.max(12, world.getTps() / 2);
        for (int i = 1; i < 3 * period; i++) test.later(i, () -> {
            if (bird != null && bird.first().isValid() && store.getComponent(bird.first(), DeathComponent.getComponentType()) == null)
                store.getComponent(bird.first(), TransformComponent.getComponentType()).setPosition(point);
        });
        test.later(period, () -> {
            denied.close();
            test.expect(station.capturing() && !station.bound() && bird != null && bird.first().isValid()
                    && store.getComponent(bird.first(), DeathComponent.getComponentType()) == null,
                "attack protection stops direct capture without killing the visitor");
            var stop = MachinePermissions.register(c -> {
                if (c.world() == world && c.action().equals(BEACON) && owner.equals(c.builder())
                        && c.kind() == MachinePermissions.Kind.ATTACK) station.command(owner, "Stop");
                return MachinePermissions.Decision.PASS;
            });
            test.later(period, () -> {
                stop.close();
                test.expect(!station.capturing() && !station.bound() && bird != null && bird.first().isValid()
                        && store.getComponent(bird.first(), DeathComponent.getComponentType()) == null,
                    "a beacon disarmed inside the attack claim cannot kill or bind the visitor");
                test.expect(station.command(owner, "Capture"), "rearm a cancelled direct capture");
            });
        });
        test.later(3 * period, () -> {
            var info = new ExtraInfo();
            var restored = SoulMachine.CODEC.decode(SoulMachine.CODEC.encode(station, info), info);
            test.expect(station.bound() && !station.capturing() && restored.bound() && restored.sample() != null
                    && restored.sample().traits() != null && station.input().isEmpty(),
                "a creature on the armed beacon saves a bound imprint without giving a free container");
            var conditions = restored.sample() == null ? new BsonArray()
                : traits(restored.sample().item()).getArray("Conditions", new BsonArray());
            double fall = conditions.stream().map(v -> v.asDocument())
                .filter(c -> "Immunity_Fall".equals(c.getString("Effect").getValue()))
                .mapToDouble(c -> c.getNumber("Seconds").doubleValue()).findFirst().orElse(0);
            test.expect(fall > 77 && fall < 80,
                "direct capture keeps only the remaining fall immunity through a beacon save and reload · " + fall + " s");
            test.expect(station.command(owner, "Forget") && station.sample() == null && !station.bound(),
                "the owner can clear a bound imprint for another species");
            if (bird != null && bird.first().isValid()) store.removeEntity(bird.first(), RemoveReason.REMOVE);
            world.getWorldConfig().setSpawningNPC(spawning);
            world.getWorldConfig().setIsAllNPCFrozen(frozen);
            done.run();
        });
    }
}
