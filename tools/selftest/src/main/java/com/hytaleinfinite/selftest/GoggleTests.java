package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.command.system.CommandManager;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.kinetic.power.HandCranks;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.fluid.KineticTank;
import com.hytaleinfinite.kinetic.fluid.Spout;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.kinetic.steam.SteamPlacement;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences;
import com.hytaleinfinite.kinetic.workshop.WorkshopPreferences.Overlay;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** Observe the actual HUD packets sent to one connected player as the world changes under the reticle. */
record GoggleTests(SelfTest test, World world, int x, int y, int z) {
    void use(PretendPlayer visitor, Runnable then) {
        tooltips();
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var manager = store.getComponent(ref, Player.getComponentType()).getHudManager();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var pose = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        var original = armor.getItemStack(Headgear.HEAD);
        var oldPose = pose.getMovementStates();
        var oldPosition = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var oldRotation = new Rotation3f(head.getRotation());
        String key = "Infinite_Kinetic_Instruments";
        var text = visitor.instruments;
        var style = visitor.instrumentStyle;
        var custom = new Overlay(-230, 70, 0x0a7bd4);
        int wait = Math.max(8, world.getTps() / 2);
        int[] updates = {0};
        String location = " " + (x + .5) + " " + (y + .5) + " " + (z + .5);
        String extra = " " + (x + 1.5) + " " + (y + .5) + " " + (z + .5);
        // The full suite reuses this visitor and these coordinates after the placement tests.
        visitor.forgetParticles();
        visitor.stand(x + .5, y - 1, z + 4.5);
        var eye = BlockHit.eye(store, ref);
        var look = Rotation3f.lookAt(eye, new Vector3d(x + .5, y + .5, z + .5));
        head.setRotation(look);
        equip(armor, null);
        test.place(x - 1, y, z, "SelfTest_Weak_Motor", Direction.EAST);
        test.place(x, y, z, "Kinetic_Dynamo", Direction.WEST);
        test.later(wait, () -> {
            var node = KineticNetworks.of(world).node(x, y, z);
            test.expect(node != null && node.speed() == 0 && node.stress() > 0 && node.stress() == node.network().stress(),
                "an overloaded dynamo still accounts for its own requested SU");
            test.expect(manager.getCustomHud(key) != null && text.getOrDefault("Line0", "").contains("Overloaded"),
                "an uncovered eye sees a fault on the aimed drive · " + text);
            equip(armor, Headgear.charged(new ItemStack(WorkshopKit.HELMET), 73));
        });
        test.later(wait + wait / 2, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("Overloaded")
                    && text.getOrDefault("AirReserve", "").contains("1 min 13 s"),
                "a diving helmet keeps both its reserve and the machine fault visible · " + text);
            equip(armor, new ItemStack(WorkshopKit.GOGGLES));
        });
        test.later(2 * wait, () -> {
            test.expect(text.getOrDefault("AirReserve", "").isEmpty() && "Dynamo".equals(text.get("PartName")) && text.getOrDefault("Mode", "").contains("OVERSTRESSED")
                    && text.getOrDefault("Line0", "").contains("Part demand") && text.getOrDefault("Line1", "").contains("Network"),
                "equipped goggles show the part, stopped speed, individual and shared load · " + text);
            test.expect(visitor.particles().contains("Kinetic_Overload" + location), "overload smoke reaches nearby players");
            test.place(x - 1, y, z, "Kinetic_Creative_Motor", Direction.EAST);
        });
        test.later(3 * wait, () -> {
            test.expect(visitor.particles().contains("Kinetic_Recovery" + location), "the same dynamo puffs once when power returns");
            test.place(x, y, z, "Kinetic_Shaft", Direction.EAST);
            test.place(x + 1, y, z, "Kinetic_Shaft", Direction.WEST);
        });
        test.later(3 * wait + 3, () -> {
            test.expect(KineticNetworks.of(world).speed(x + 1, y, z) != 0
                && visitor.particles().stream().noneMatch(s -> s.startsWith("Kinetic_Ring_") && s.endsWith(extra)),
                "first observing an already turning shaft does not announce a speed change · " + visitor.particles());
            KineticSource.set(world, x - 1, y, z, -32);
        });
        test.later(4 * wait, () -> {
            var motor = KineticNetworks.of(world).node(x - 1, y, z);
            test.expect(motor != null && motor.capacity() == 32 * 16384 && motor.capacity() == motor.network().capacity(),
                "the generator shows only its solved contribution");
            test.expect("Shaft".equals(text.get("PartName")) && text.getOrDefault("Mode", "").contains("-32 RPM · WEST")
                    && "Moderate".equals(text.get("TierModerate")) && text.getOrDefault("TierSlow", "").isEmpty()
                    && text.getOrDefault("Line2", "").isEmpty(),
                "looking at the same cell follows a new part and clears the fault · " + text);
            // Observe the same fresh shaft as above. The neighbour may still have the dynamo's effect cooldown.
            test.expect(visitor.particles().contains("Kinetic_Ring_Moderate_West" + extra),
                "a reversed shaft sends a blue rotation ring about its west axis · " + visitor.particles());
            updates[0] = visitor.instrumentUpdates.get();
        });
        test.later(5 * wait, () -> {
            test.expect(updates[0] == visitor.instrumentUpdates.get(), "a steady instrument sends no repeat packets");
            CommandManager.get().handleCommand(visitor.ref(), "kinetic overlay move -230 70");
            head.setRotation(Rotation3f.lookAt(eye, new Vector3d(x + 1.5, y + .5, z + .5)));
        });
        test.later(6 * wait, () -> {
            var panel = style.get("#Readout.Anchor");
            var strip = style.get("#AirStrip.Anchor");
            test.expect(WorkshopPreferences.overlay(ref).x() == -230 && panel != null && strip != null
                    && panel.getInt32("Left").getValue() == 100 && panel.getInt32("Top").getValue() == 283
                    && strip.getInt32("Left").getValue() == 100 && strip.getInt32("Top").getValue() == 242,
                "a personal offset moves the instruments and air strip together " + panel + " / " + strip);
            CommandManager.get().handleCommand(visitor.ref(), "kinetic overlay color 0A7BD4");
            test.expect(visitor.particles().stream().filter(("Kinetic_Recovery" + location)::equals).count() == 1,
                "steady power does not repeat the recovery effect");
            var network = KineticNetworks.of(world);
            test.expect(network.speed(x, y, z) == -32 && network.speed(x + 1, y, z) == 32
                    && text.getOrDefault("Mode", "").contains("-32 RPM · WEST"),
                "opposite shaft fronts show the same rotation in world coordinates · " + text);
            test.place(x + 1, y, z, "air", Direction.UP);
            head.setRotation(Rotation3f.lookAt(eye, new Vector3d(x - .5, y + .5, z + .5)));
            var crouch = new MovementStates();
            crouch.onGround = true;
            crouch.crouching = true;
            pose.setMovementStates(crouch);
        });
        test.later(7 * wait, () -> {
            var edge = style.get("#Accent1.Background");
            test.expect(custom.equals(WorkshopPreferences.overlay(ref)) && edge != null
                    && edge.equals(style.get("#Accent3.Background")) && edge.equals(style.get("#Tick11.Background"))
                    && custom.color().equals(edge.getString("Color").getValue()), "update every panel size and bar " + edge);
            var prefs = WorkshopPreferences.CODEC;
            var saved = prefs.encode(ref.getStore().getComponent(ref, WorkshopPreferences.type()).clone(), new ExtraInfo());
            test.expect(custom.equals(prefs.decode(saved, new ExtraInfo()).overlay()), "keep the personal layout across save and clone");
            CommandManager.get().handleCommand(visitor.ref(), "kinetic overlay move 999 -11");
            CommandManager.get().handleCommand(visitor.ref(), "kinetic overlay color nope");
            test.expect(text.getOrDefault("Line0", "").contains("524,288 SU")
                    && text.values().stream().anyMatch(s -> s.contains("Connected blocks")),
                "crouching on a source shows exact supply and network size · " + text);
            pose.setMovementStates(oldPose);
            head.setRotation(look);
            test.place(x, y, z, "Kinetic_Fluid_Tank", Direction.UP);
        });
        test.later(8 * wait, () -> {
            var tank = KineticTank.at(world, x, y, z);
            test.expect(tank != null && tank.fluidPort(null).insert("Water", 1375, false) == 1375, "fill a tank in sight");
        });
        test.later(9 * wait, () -> {
            test.expect(custom.equals(WorkshopPreferences.overlay(ref)), "ignore malformed colors and out-of-bounds offsets");
            CommandManager.get().handleCommand(visitor.ref(), "kinetic overlay reset");
            test.expect(text.values().stream().anyMatch(s -> s.contains("1,375") && s.contains("mB")),
                "a non-drive shows changing liquid contents · " + text);
            test.place(x, y - 1, z, "Kinetic_Burner", Direction.UP);
            for (int h = 1; h < 4; h++) test.place(x, y + h, z, "Kinetic_Fluid_Tank", Direction.UP);
            var turn = SteamPlacement.align(world, new Vector3i(x, y + 1, z - 1));
            test.expect(turn != null && Blocks.place(world, x, y + 1, z - 1, "Kinetic_Steam_Engine", turn),
                "mount an engine on the far tank wall");
        });
        test.later(10 * wait, () -> {
            var panel = style.get("#Readout.Anchor");
            var edge = style.get("#Accent1.Background");
            test.expect(WorkshopPreferences.overlay(ref).equals(Overlay.DEFAULT) && panel != null && edge != null
                    && panel.getInt32("Left").getValue() == 582 && panel.getInt32("Top").getValue() == 213
                    && Overlay.DEFAULT.color().equals(edge.getString("Color").getValue()),
                "reset a visible readout without changing the inspected block");
            test.expect("BOILER LEVEL 1".equals(text.get("Mode")) && text.getOrDefault("Line0", "").contains("engine")
                && text.getOrDefault("Line1", "").contains("4 sections") && text.getOrDefault("Line2", "").contains("mB")
                && text.getOrDefault("Line3", "").contains("Passive") && text.getOrDefault("Line4", "").contains("Needs continuous water flow")
                && text.getOrDefault("Line0", "").contains("0 SU"),
                "goggles update in place with boiler power, size, water, heat and the missing feed · " + text);
            test.place(x, y + 1, z - 1, "air", Direction.UP);
        });
        test.later(11 * wait, () -> {
            test.expect("WORKSHOP".equals(text.get("Mode")) && KineticTank.at(world, x, y, z).boiler() == null
                && !Blocks.state(world, x, y, z).startsWith("Boiler"), "removing the engine restores ordinary tank readings · " + text);
            for (int h = 1; h < 4; h++) test.place(x, y + h, z, "air", Direction.UP);
            test.place(x, y - 1, z, "air", Direction.UP);
            head.setRotation(Rotation3f.lookAt(eye, new Vector3d(x + .5, y + 8, z + 4.5)));
        });
        test.later(12 * wait, () -> {
            test.expect(manager.getCustomHud(key) == null && text.isEmpty(),
                "looking away clears the overlay for this wearer · " + text);
            equip(armor, Headgear.charged(new ItemStack(WorkshopKit.HELMET), 73));
        });
        test.later(13 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("1 min 13 s"), "helmet shows remaining air · " + text);
            equip(armor, null);
            head.setRotation(look);
        });
        test.later(14 * wait, () -> {
            test.expect(manager.getCustomHud(key) == null && text.isEmpty(), "removing the helmet clears the air meter");
            equip(armor, new ItemStack(WorkshopKit.GOGGLES));
            test.place(x, y - 1, z, "Kinetic_Elevator_Pulley", Direction.NORTH);
            test.expect(Blocks.place(world, x, y, z, "Kinetic_Rope_Pulley", RotationTuple.NONE), "fit a rope pulley over a fixed elevator pulley");
            KineticSource.set(world, x - 1, y, z, 64);
        });
        test.later(15 * wait, () -> {
            test.expect("ASSEMBLY STOP".equals(text.get("Mode")) && "Cannot move".equals(text.get("Line0"))
                && "Elevator Pulley".equals(text.get("Line1")) && ("X " + x + "  Y " + (y - 1) + "  Z " + z).equals(text.get("Line2")),
                "a stopped pulley sends reason, block and exact coordinates to the goggles · " + text);
            equip(armor, null);
        });
        test.later(16 * wait, () -> {
            test.expect("Cannot move".equals(text.get("Line0")) && text.getOrDefault("Line1", "").isEmpty(),
                "assembly failure is still visible without goggles · " + text);
            test.place(x, y - 1, z, "air", Direction.UP);
            test.place(x - 1, y, z, "air", Direction.UP);
            test.place(x, y, z, "Kinetic_Mixer", Direction.UP);
        });
        test.later(17 * wait, () -> {
            test.expect("Mixing needs 30 RPM".equals(text.get("Line0")), "an idle mixer explains its minimum speed · " + text);
            test.place(x, y, z, "Kinetic_Funnel", Direction.UP);
        });
        test.later(18 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").startsWith("Attach an inventory on "),
                "a funnel names the missing connection without goggles · " + text);
            test.place(x, y, z, "Kinetic_Sorting_Tunnel", Direction.UP);
        });
        test.later(19 * wait, () -> {
            test.expect("Needs a running level belt below".equals(text.get("Line0")), "explain an idle tunnel · " + text);
            test.place(x, y, z, "Kinetic_Chain_Station", Direction.UP);
        });
        test.later(20 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("spool"), "a station explains how to connect it · " + text);
            test.place(x, y, z, "Kinetic_Shaft", Direction.UP);
        });
        test.later(21 * wait, () -> {
            test.expect(manager.getCustomHud(key) == null && text.isEmpty(), "a normal stopped shaft has no warning");
            test.place(x, y, z, "Kinetic_Stock_Link", Direction.UP);
        });
        test.later(22 * wait, () -> {
            test.expect("Mount the Stock Link on a Packager".equals(text.get("Line0")),
                "a misplaced stock link explains which block to use · " + text);
            test.place(x, y, z, "Kinetic_Stock_Requester", Direction.UP);
        });
        test.later(23 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("shopping list"), "an empty requester explains F · " + text);
            var requester = Freight.at(world, x, y, z);
            var stranger = java.util.UUID.randomUUID();
            test.expect(requester != null && requester.togglePrivate(stranger), "privately reserve an unconfigured requester");
        });
        test.later(24 * wait, () -> {
            test.expect(manager.getCustomHud(key) == null && text.isEmpty(), "private order hints stay hidden from visitors");
            equip(armor, new ItemStack(WorkshopKit.GOGGLES));
        });
        test.later(25 * wait, () -> {
            test.expect("Private".equals(text.get("Line0")) && "Owner access required".equals(text.get("Line1"))
                    && text.getOrDefault("Line2", "").isEmpty(),
                "goggles show neither address nor network on a private requester · " + text);
            equip(armor, null);
            test.place(x, y, z, "Kinetic_Factory_Gauge", Direction.UP);
        });
        test.later(26 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("Choose an item"), "explain a fresh gauge · " + text);
            test.place(x, y, z, "Kinetic_Delivery_Port", Direction.UP);
        });
        test.later(27 * wait, () -> {
            var parcel = Parcel.seal(java.util.List.of(new ItemStack("Kinetic_Shaft")), "Harbor 718");
            var port = ItemLookup.find(world, x, y, z, null);
            test.expect(parcel != null && port != null && port.insert(parcel, false) == 1, "give the port a parcel with no destination");
        });
        test.later(29 * wait, () -> {
            test.expect("No matching postbox".equals(text.get("Line0")), "a stranded parcel explains why delivery stopped · " + text);
            equip(armor, new ItemStack(WorkshopKit.GOGGLES));
        });
        test.later(30 * wait, () -> {
            test.expect("LOGISTICS".equals(text.get("Mode")) && "No matching postbox".equals(text.get("Line0"))
                    && text.getOrDefault("Line1", "").contains("Range"), "the goggles add the port range · " + text);
            // The port pays out the stranded parcel. It must not become the basin's first ingredient.
            test.place(x, y, z, "air", Direction.UP);
            test.later(4, () -> {
                var recovery = new SimpleItemContainer((short) 4);
                DroppedItems.collect(world, new Vector3d(x - 2, y - 2, z - 2), new Vector3d(x + 3, y + 3, z + 3),
                    ContainerPort.of(recovery));
                test.expect(Blocks.place(world, x, y, z, "Kinetic_Basin",
                    RotationTuple.of(Rotation.OneEighty, Rotation.None, Rotation.None)), "turn a basin to face backwards");
            });
        });
        test.later(31 * wait, () -> {
            var bowl = Basins.at(world, x, y, z);
            test.expect(bowl != null && bowl.insert(new ItemStack("Kinetic_Shaft", 2), false) == 2
                && bowl.fluidPort(Direction.WEST).insert("Water", 423, false) == 423
                && bowl.fluidPort(Direction.NORTH).insert("Lava", 341, false) == 341,
                "put two fluids and an ingredient into one basin");
        });
        test.later(32 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("2 Shaft")
                    && text.getOrDefault("Line1", "").contains("In EAST · 423 mB Water")
                    && text.getOrDefault("Line2", "").contains("In SOUTH · 341 mB Lava"),
                "a standing player sees the ingredients and both independent fluids · " + text);
            test.place(x, y, z, "Kinetic_Spout", Direction.UP);
        });
        test.later(33 * wait, () -> {
            var nozzle = Spout.at(world, x, y, z);
            test.expect(nozzle != null && nozzle.insert("Water", 531, false) == 531, "half fill the overhead nozzle");
        });
        test.later(34 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("531") && text.get("Line0").contains("Water"),
                "a spout reports its actual liquid and volume · " + text);
            test.place(x, y, z, Deployer.BLOCK, Direction.UP);
        });
        test.later(35 * wait, () -> {
            var cog = new ItemStack("Kinetic_Cogwheel", 3);
            var hand = Deployer.at(world, x, y, z);
            test.expect(hand != null && hand.insert(cog, false) == 3 && Deployers.filter(world, x, y, z, cog),
                "filter a hand that already holds three cogs");
        });
        test.later(36 * wait, () -> {
            test.expect(text.values().stream().anyMatch(s -> s.contains("Hand · 3 Cogwheel")),
                "a selected filter cannot push the held item off the compact panel · " + text);
            test.place(x, y, z, "Kinetic_Analog_Lever", Direction.UP);
        });
        test.later(37 * wait, () -> Controls.configure(world, x, y, z, 11));
        test.later(38 * wait, () -> {
            test.expect(text.getOrDefault("Line0", "").contains("11 / 15"), "goggles follow lever strength · " + text);
            test.place(x, y, z, "Kinetic_Mechanical_Piston", Direction.UP);
            test.place(x, y - 1, z, "Kinetic_Extension_Pole", Direction.UP);
        });
        test.later(39 * wait, () -> {
            test.expect(text.values().stream().anyMatch(s -> s.contains("1 behind") && s.contains("0 in arm")),
                "an unpowered piston shows fitted pole stock · " + text);
            test.place(x, y - 1, z, "air", Direction.UP);
            test.place(x, y, z, "Kinetic_Hose_Pulley", Direction.UP);
        });
        test.later(40 * wait, () -> {
            test.expect(text.values().stream().anyMatch(s -> s.contains("Depth 0")), "show hose depth and buffer · " + text);
            test.place(x, y, z, "Kinetic_Steam_Whistle", Direction.UP);
        });
        test.later(41 * wait, () -> {
            test.expect(text.values().stream().anyMatch(s -> s.contains("Note ") && s.contains("/ 13")),
                "the whistle reports its selected note · " + text);
            equip(armor, null);
            test.place(x, y, z, "Kinetic_Smart_Chute", Direction.UP);
            var chute = com.hytaleinfinite.kinetic.logistics.Chutes.at(world, x, y, z);
            chute.amount(21);
            chute.sample(new ItemStack("Kinetic_Cogwheel"));
            head.setRotation(Rotation3f.lookAt(BlockHit.eye(store, ref), new Vector3d(x + .5, y + .7, z + 1)));
        });
        test.later(42 * wait, () -> {
            test.expect("ITEM FILTER".equals(text.get("Mode")) && "Cogwheel".equals(text.get("PartName"))
                    && "Up to 21 per batch".equals(text.get("Line0")),
                "a working chute window shows its current filter and batch size without goggles · " + text);
            test.place(x, y, z, "air", Direction.UP);
            checkCrank(store.getComponent(ref, EntityStatMap.getComponentType()));
            equip(armor, original);
            head.setRotation(oldRotation);
            visitor.stand(oldPosition.x, oldPosition.y, oldPosition.z);
            new CaptionTests(test, world, visitor).run(then);
        });
    }

    private void checkCrank(EntityStatMap stats) {
        int index = DefaultEntityStatTypes.getStamina();
        var delay = stats.get("StaminaRegenDelay");
        if (!test.expect(stats.get(index) != null && delay != null, "the visitor has a stamina meter and recovery delay")) return;
        float saved = stats.get(index).get(), recovery = delay.get();
        try {
            stats.setStatValue(index, 2);
            stats.setStatValue(delay.getIndex(), 0);
            test.expect(!HandCranks.turnByHand(world, x, y, z, false, stats) && stats.get(index).get() == 2,
                "a missing crank costs no effort");
            test.place(x, y, z, "Kinetic_Hand_Crank", Direction.EAST);
            test.expect(HandCranks.turnByHand(world, x, y, z, true, stats)
                && Math.abs(stats.get(index).get() - 1.68f) < .0001 && delay.get() == -.5f
                && KineticSource.get(world, x, y, z) == 32, "a reverse turn spends 0.32 stamina and pauses recovery");
            stats.setStatValue(delay.getIndex(), -2);
            test.expect(HandCranks.turnByHand(world, x, y, z, false, stats) && delay.get() == -2,
                "cranking cannot shorten an existing recovery delay");
            stats.setStatValue(index, .25f);
            test.expect(!HandCranks.turnByHand(world, x, y, z, true, stats) && stats.get(index).get() == .25f
                && KineticSource.get(world, x, y, z) == -32, "too little stamina cannot reverse a running crank");
        } finally {
            test.place(x, y, z, "air", Direction.UP);
            stats.setStatValue(index, saved);
            stats.setStatValue(delay.getIndex(), recovery);
        }
    }

    private void tooltips() {
        int count = 0;
        for (var type : BlockType.getAssetMap().getAssetMap().values()) {
            if (type.isState() || !type.getId().startsWith("Kinetic_")) continue;
            var drive = KineticBlock.of(type);
            var item = Item.getAssetMap().getAsset(type.getId());
            if (drive == null || item == null) continue;
            var key = item.getDescriptionTranslationKey();
            var text = key == null ? null : I18nModule.get().getMessage(I18nModule.DEFAULT_LANGUAGE, key);
            String rate = drive.capacity() > 0 ? "Supplies " + Format.number(drive.capacity()) + " SU per RPM"
                : drive.impact() > 0 ? "load · " + Format.number(drive.impact()) + " SU per RPM" : "Adds no shaft load.";
            test.expect(text != null && text.contains(rate), "inventory shaft rating matches " + type.getId() + " · " + rate);
            count++;
        }
        test.expect(count >= 53, "all drive and attachment descriptions are checked · " + count);
    }

    private static void equip(ItemContainer armor, ItemStack item) {
        if (item == null) armor.removeItemStackFromSlot(Headgear.HEAD, false);
        else armor.setItemStackForSlot(Headgear.HEAD, item, false);
    }
}
