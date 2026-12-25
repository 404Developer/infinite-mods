package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hytaleinfinite.signals.SurfaceWires;
import com.hytaleinfinite.api.signal.WireFaces;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.modules.entity.item.ItemComponent;
import com.hypixel.hytale.server.core.modules.entity.item.PreventPickup;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.gadgets.PrinterEdit;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.mixing.Basins;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.blueprint.BlueprintArchive;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import com.hytaleinfinite.kinetic.blueprint.MobileDrawing;
import com.hytaleinfinite.kinetic.blueprint.BuilderEdits;
import com.hytaleinfinite.kinetic.blueprint.LiveMirror;
import com.hytaleinfinite.kinetic.blueprint.SurveyInteraction;
import com.hytaleinfinite.kinetic.control.Controls;
import com.hytaleinfinite.kinetic.workshop.ClipboardBook;
import com.hytaleinfinite.kinetic.workshop.PostedClipboard;
import com.hytaleinfinite.kinetic.workshop.ControlNotes;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.UP;

/** Draw a two-material base with a stair on one end, then build a rotated copy and a matching pair. */
record BlueprintTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SCROLL = "Kinetic_Blueprint";
    private static final String PRINTER = "Kinetic_Blueprint_Printer";
    private static final String MIRROR = "Kinetic_Symmetry_Mirror";
    private static final String STONE = "Rock_Stone";
    private static final String PLANK = "Wood_Hardwood_Planks";
    private static final String STAIR = "Kinetic_Riveted_Stairs";
    private static final String CHEST = "Furniture_Crude_Chest_Small";
    private static final String TIMER = "Kinetic_Timer";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final int SINGLE = 11;
    private static final int PAIR = 15;
    private static final int GUARD = 19;

    int schedule() {
        test.step(0, this::clear);
        test.step(3, this::build);
        test.step(9, this::survey);
        test.step(12, this::terrain);
        test.step(14, this::stock);
        test.step(17, this::breakLoaded);
        test.step(23, this::collect);
        return 24;
    }

    private void clear() {
        for (int i = 2; i <= 14; i++) {
            for (int j = 2; j <= 21; j++) {
                for (int dy = 3; dy >= 0; dy--) {
                    int bx = x + i, by = y + dy, bz = z + j;
                    if (Blocks.type(world, bx, by, bz) != BlockType.EMPTY) Blocks.place(world, bx, by, bz, "air", UP);
                    if (Fluids.fluid(world, bx, by, bz) != null) Fluids.set(world, bx, by, bz, null, 0);
                }
            }
        }
    }

    private void build() {
        for (int i = 7; i <= 13; i++) {
            for (int j = 10; j <= 20; j++) test.place(x + i, y, z + j, STONE, UP);
        }
        test.place(x + 3, y + 1, z + 3, STONE, UP);
        test.place(x + 4, y + 1, z + 3, PLANK, UP);
        test.place(x + 4, y + 2, z + 3, STAIR, UP);
        test.place(x + 6, y, z + 3, STONE, UP);
        test.place(x + 6, y + 1, z + 3, CHEST, UP);
        test.place(x + 8, y + 1, z + 3, SHAFT, UP);
        for (int i = 2; i <= 24; i++) test.place(x + i, y + 3, z + 3, STONE, UP);
        for (int i = 8; i <= 12; i++) {
            for (int j = 5; j <= 9; j++) test.place(x + i, y, z + j, STONE, UP);
        }
        test.place(x + 10, y + 1, z + 7, PRINTER, UP);
        test.place(x + 10, y + 1, z + SINGLE, PRINTER, UP);
        test.place(x + 10, y + 1, z + PAIR, MIRROR, UP);
        test.place(x + 10, y + 1, z + GUARD, PRINTER, UP);
        test.place(x + 11, y + 1, z + GUARD, PLANK, UP);
    }

    private BlueprintStation station(int row) {
        return BlueprintStation.at(world, x + 10, y + 1, z + row);
    }

    private boolean is(int i, int dy, int j, String id) {
        var type = Blocks.type(world, x + i, y + dy, z + j);
        return type != null && type.getId().equals(id);
    }

    private static int stock(BlueprintStation station, String id) {
        return station.contents().stream().filter(s -> id.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum();
    }

    private static ItemStack save(ItemStack item) {
        return ItemStack.CODEC.decode(ItemStack.CODEC.encode(item, new ExtraInfo()), new ExtraInfo());
    }

    private boolean aimed() {
        Query<EntityStore> heads = Query.and(ItemComponent.getComponentType(), PreventPickup.getComponentType(),
            TransformComponent.getComponentType());
        boolean[] seen = {false};
        world.getEntityStore().getStore().forEachChunk(heads, (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                var item = chunk.getComponent(i, ItemComponent.getComponentType()).getItemStack();
                if (!"Kinetic_Print_Head".equals(item.getItemId())) continue;
                var t = chunk.getComponent(i, TransformComponent.getComponentType());
                if (t.getPosition().distanceSquared(x + 10.5, y + 1.96, z + SINGLE + .5) < .01
                        && Math.abs(t.getRotation().yaw() + Math.PI * .75) < .01 && t.getRotation().pitch() > .3) seen[0] = true;
            }
        });
        return seen[0];
    }

    private BlueprintStation reload(BlueprintStation station) {
        var encoded = BlueprintStation.CODEC.encode(station, new ExtraInfo());
        var restored = BlueprintStation.CODEC.decode(encoded, new ExtraInfo());
        test.expect(encoded.equals(BlueprintStation.CODEC.encode(station.clone(), new ExtraInfo()))
                && restored.running() == station.running() && restored.mode() == station.mode()
                && (!restored.running() || restored.status().equals("Resuming confirmed print") || restored.paused())
                && restored.projectile() == null && restored.contents().equals(station.contents())
                && restored.progress() == station.progress() && restored.transform().equals(station.transform())
                && restored.offset().equals(station.offset()) && restored.total() == station.total(),
            "drawings, progress and stock survive a save without retaining a live approval or projectile");
        return restored;
    }

    private void surveyFurniture(BlueprintStation printer) {
        var p = new Vector3i(x + 4, y + 1, z + 13);
        for (int i = -2; i <= 2; i++) for (int j = -2; j <= 2; j++)
            Blocks.place(world, p.x + i, p.y - 1, p.z + j, "Soil_Dirt", UP);
        for (String id : List.of("Furniture_Crude_Bed", "Furniture_Crude_Door", "Furniture_Village_Chair",
                "Furniture_Crude_Chest_Large", "Bench_WorkBench", "Bench_Furnace", "Bench_Salvage", "Bench_Tannery",
                "Signals_Soldering_Bench", "Signals_Automatic_Door",
                "Plant_Flower_Common_White", "Plant_Sapling_Oak", "Plant_Grass_Lush")) {
            boolean material = BlueprintStation.supply(new ItemStack(id));
            boolean placed = Blocks.place(world, p.x, p.y, p.z, id, RotationTuple.NONE);
            var low = new Vector3i(p);
            var high = new Vector3i(p);
            for (long space : Blocks.spaces(world, p.x, p.y, p.z)) {
                var cell = new Vector3i(BlockPos.x(space), BlockPos.y(space), BlockPos.z(space));
                low.min(cell);
                high.max(cell);
            }
            var sheet = placed ? BlueprintStation.survey(world, low, high) : null;
            test.expect(material && placed && sheet != null && printer.accepts(0, save(sheet)), "survey the whole " + id
                + " · material " + material + " · placed " + placed + " · saved " + (sheet != null));
            Blocks.place(world, p.x, p.y, p.z, "air", UP);
        }
    }

    private void surveyMachines(BlueprintStation printer) {
        var at = new Vector3i(x + 4, y + 1, z + 13);
        for (String id : List.of("Kinetic_Large_Cogwheel", "Kinetic_Encased_Large_Cogwheel", "Kinetic_Flywheel",
                "Kinetic_Water_Wheel", "Kinetic_Large_Water_Wheel", "Kinetic_Crushing_Wheel", "Kinetic_Mechanical_Piston",
                "Kinetic_Extension_Pole", "Kinetic_Rope_Pulley", "Kinetic_Elevator_Pulley", "Kinetic_Gantry_Carriage",
                "Kinetic_Clockwork_Bearing", "Kinetic_Chain_Conveyor", "Kinetic_Chain_Station", "Kinetic_Display_Board",
                "Kinetic_Display_Link", "Kinetic_Stock_Link", "Kinetic_Stock_Requester", "Kinetic_Factory_Gauge",
                "Kinetic_Curved_Rail", "Kinetic_Standard_Switch_Rail", "Kinetic_Wide_Powered_Rail", "Kinetic_Toolbox_Red",
                "Signals_Lever", "Signals_Hopper", "Signals_AND", "Signals_Wire")) {
            boolean supply = BlueprintStation.supply(new ItemStack(id));
            boolean placed = Blocks.place(world, at.x, at.y, at.z, id, RotationTuple.NONE);
            var sheet = placed ? BlueprintStation.survey(world, at, at) : null;
            test.expect(supply && placed && sheet != null && printer.accepts(0, save(sheet)), "draw a fresh " + id
                + " · material " + supply + " · placed " + placed + " · drawn " + (sheet != null));
            Blocks.place(world, at.x, at.y, at.z, "air", UP);
        }
        signalSettings(printer, at);
        int parts = 0;
        for (var entry : Item.getAssetMap().getAssetMap().entrySet()) {
            String id = entry.getKey();
            var item = entry.getValue();
            if (!id.startsWith("Signals_") || item.isState() || !item.hasBlockType() || !id.equals(item.getBlockId())) continue;
            // The relays are for operators, and nobody else may put one down.
            boolean ordinary = !id.endsWith("_Piston_Head") && !id.equals("Signals_Command_Relay") && !id.equals("Signals_Prefab_Relay");
            test.expect(BlueprintStation.supply(new ItemStack(id)) == ordinary, "printer material rule for " + id);
            if (ordinary) parts++;
        }
        test.expect(parts >= 96 && !BlueprintStation.supply(new ItemStack("Kinetic_Piston_Head")),
            "survey independent wiring parts without charging for piston heads · " + parts);
    }

    private void signalSettings(BlueprintStation printer, Vector3i at) {
        for (String config : List.of("Repeater 3", "Timer 2", "Pulse_Extender 2", "Comparator 1", "Daylight_Sensor 1",
                "Bundled_Gate 5", "Note_Block 21", "Junction 10", "Item_Tube 17", "Distributor 20",
                "Filter_Tube 0|Rock_Stone", "Wire_Relay 7", "Vibration_Sensor 3|Rock_Stone", "Tripwire_Hook 2",
                "Trapped_Reader 1|Rock_Stone", "Light_Weighted_Pressure_Plate 2", "Light_Weighted_Pressure_Plate 4|Rock_Stone", "Heavy_Weighted_Pressure_Plate 1",
                "Target_Pad 2", "Utility_Dispenser 2", "Wire 1")) {
            var pair = config.split(" ");
            String id = "Signals_" + pair[0], note = "S1:" + pair[1];
            boolean placed = Blocks.place(world, at.x, at.y, at.z, id, RotationTuple.NONE);
            boolean tuned = placed && ControlNotes.restore(world, at, id, note);
            var copy = ControlNotes.drawing(world, at);
            var drawing = BlueprintStation.survey(world, at, at);
            test.expect(tuned && note.equals(copy) && drawing != null && printer.accepts(0, save(drawing))
                    && !ControlNotes.restore(world, at, id, "S1:500")
                    && note.equals(ControlNotes.drawing(world, at)),
                "save only the chosen configuration for " + id + " · " + tuned + " · " + copy + " · " + (drawing != null));
            Blocks.place(world, at.x, at.y, at.z, "air", UP);
        }
        test.expect(!ControlNotes.accepts("Signals_Filter_Tube", "S1:0|Removed_Item")
                && !ControlNotes.accepts("Signals_Repeater", "S1:2|Rock_Stone")
                && !ControlNotes.accepts("Signals_Timer", "S1:-2") && !ControlNotes.accepts("Signals_Daylight_Sensor", "S1:2")
                && !ControlNotes.accepts("Signals_Wire_Relay", "S1:8")
                && "S1:8".equals(ControlNotes.orient("Signals_Junction", "S1:2", 0, 1)),
            "reject malformed settings and reflect the junction's local right side");
    }

    private void survey() {
        var scroll = Item.getAssetMap().getAsset(SCROLL);
        var root = RootInteraction.getAssetMap().getAsset(scroll.getInteractions().get(InteractionType.Secondary));
        test.expect(scroll.getMaxStack() == 1 && root != null && root.toPacket().requireNewClick
                && Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]) instanceof SurveyInteraction,
            "the drawing tool records one corner per secondary click");
        var start = new Vector3i(x + 3, y + 1, z + 3);
        var end = new Vector3i(x + 4, y + 2, z + 3);
        var complete = BlueprintStation.survey(world, end, start);
        var base = BlueprintStation.survey(world, start, new Vector3i(x + 4, y + 1, z + 3));
        var single = BlueprintStation.survey(world, start, start);
        var printer = station(SINGLE);
        var mirror = station(PAIR);
        if (!test.expect(printer != null && mirror != null && station(GUARD) != null && complete != null
                && base != null && single != null, "both drafting benches accept a real selection in either corner order")) return;
        printer.inventory().setItemStackForSlot((short) 0, save(complete));
        mirror.inventory().setItemStackForSlot((short) 0, save(base));
        station(GUARD).inventory().setItemStackForSlot((short) 0, single);
        test.expect(printer.total() == 3 && printer.dimensions().equals("2 × 2 × 1")
                && printer.materials().size() == 3 && printer.materials().stream().allMatch(m -> m.needed() == 1)
                && is(3, 1, 3, STONE) && is(4, 1, 3, PLANK) && is(4, 2, 3, STAIR),
            "a sparse drawing preserves all three source blocks and omits the gap");
        test.expect(mirror.symmetry() && mirror.dimensions().equals("4 × 1 × 1") && mirror.total() == 4
                && mirror.materials().stream().allMatch(m -> m.needed() == 2),
            "the X mirror adds the reflected half to the cost");
        var chest = new Vector3i(x + 6, y + 1, z + 3);
        var machine = new Vector3i(x + 10, y + 1, z + SINGLE);
        var air = new Vector3i(x + 5, y + 1, z + 3);
        test.expect(BlueprintStation.survey(world, chest, chest) != null, "a closed one-cell box can be surveyed");
        test.expect(BlueprintStation.survey(world, machine, machine) != null
                && BlueprintStation.survey(world, air, air) == null && stock(printer, SCROLL) == 1,
            "draw the printer shell with no inserted stock and refuse an empty area");
        surveyMachines(printer);
        var extra = new Vector3i(x + 3, y + 2, z + 7);
        Blocks.place(world, extra.x, extra.y - 1, extra.z, STONE, UP);
        for (String material : List.of("Metal_Iron_Fence", "Build_White_Cube", "Furniture_Feran_Candle")) {
            var part = new ItemStack(material);
            boolean accepted = BlueprintStation.supply(part);
            boolean placed = Blocks.place(world, extra.x, extra.y, extra.z, material, RotationTuple.NONE);
            var drawing = BlueprintStation.survey(world, extra, extra);
            test.expect(accepted && placed && drawing != null && printer.accepts(0, save(drawing)),
                "save a plain architectural block by properties · " + material + " · accepted " + accepted + " · placed " + placed);
            Blocks.place(world, extra.x, extra.y, extra.z, "air", UP);
        }
        Blocks.place(world, extra.x, extra.y - 1, extra.z, "air", UP);
        test.expect(BlueprintStation.supply(new ItemStack("Furniture_Crude_Stool"))
            && BlueprintStation.supply(new ItemStack("Bench_Builders")), "fresh seats and crafting benches are paid materials");
        surveyFurniture(printer);
        var span = BlueprintStation.survey(world, new Vector3i(x + 2, y + 3, z + 3), new Vector3i(x + 24, y + 3, z + 3));
        var reader = new BlueprintStation();
        if (test.expect(span != null, "survey a beam longer than sixteen blocks")) {
            reader.inventory().setItemStackForSlot((short) 0, save(span));
            test.expect(reader.total() == 23 && reader.dimensions().equals("23 × 1 × 1"),
                "decode six-bit positions and sizes after a save");
        }
        var legacy = org.bson.BsonDocument.parse("{Width:2, Height:1, Depth:1, Palette:['Rock_Stone'], Cells:[0,4096]}");
        reader.inventory().setItemStackForSlot((short) 0, new ItemStack(SCROLL).withMetadata("KineticDrawing", legacy));
        test.expect(reader.total() == 2 && reader.dimensions().equals("2 × 1 × 1"), "still read a four-bit legacy drawing");
        legacy.put("Format", new org.bson.BsonInt32(1));
        legacy.put("Settings", new org.bson.BsonArray(List.of(new org.bson.BsonString("0:99"))));
        test.expect(!reader.accepts(0, new ItemStack(SCROLL).withMetadata("KineticDrawing", legacy)),
            "a control cannot be grafted onto a rock through item metadata");
        test.expect(BlueprintStation.survey(world, start, new Vector3i(start).add(65535, 0, 0)) == null
                && BlueprintStation.survey(world, start, new Vector3i(start).add(0, 65535, 0)) == null
                && BlueprintStation.survey(world, start, new Vector3i(Integer.MIN_VALUE, y + 1, z)) == null
                && BlueprintStation.survey(world, new Vector3i(x, -1, z), new Vector3i(x, -1, z)) == null,
            "bounds are checked before scanning, including oversized, overflowing and off-world corners");
        Fluids.set(world, air.x, air.y, air.z, "Water_Source", 8);
        var wet = BlueprintStation.survey(world, start, air);
        var water = new BlueprintStation();
        water.inventory().setItemStackForSlot((short) 0, save(wet));
        test.expect(wet != null && BlueprintStation.survey(world, air, air) != null
            && Fluids.level(world, air.x, air.y, air.z) == 8 && water.total() == 3
            && water.materials().contains(new BlueprintStation.Material(com.hytaleinfinite.api.fluid.LiquidMeasure.WATER, 1, 0)),
            "a mixed drawing includes a full water measure and leaves the original source in place");
        for (var liquid : List.of("Water", "Lava_Source")) {
            Fluids.set(world, air.x, air.y, air.z, liquid, 3);
            water.inventory().setItemStackForSlot((short) 0, BlueprintStation.survey(world, start, air));
            test.expect(water.total() == 2 && BlueprintStation.survey(world, air, air) == null,
                "skip unsupported liquid without losing neighboring blocks · " + liquid);
        }
        Fluids.set(world, air.x, air.y, air.z, null, 0);
        Blocks.place(world, air.x, air.y, air.z, "Rock_Bedrock", UP);
        var mixed = BlueprintStation.survey(world, start, air);
        test.expect(mixed != null && BlueprintStation.survey(world, air, air) == null,
            "a protected block alone cannot be copied but leaves a neighbouring drawing intact");
        if (mixed != null) {
            printer.inventory().setItemStackForSlot((short) 0, mixed);
            test.expect(printer.total() == 2 && printer.dimensions().equals("3 × 1 × 1"),
                "skipped cells preserve the outer dimensions without charging a material");
            printer.inventory().setItemStackForSlot((short) 0, save(complete));
        }
        Blocks.place(world, air.x, air.y, air.z, "air", UP);
        test.expect(!printer.accepts(0, new ItemStack(SCROLL)) && !printer.accepts(1, complete)
                && !printer.accepts(0, complete.withMetadata("KineticDrawing", Codec.STRING, "invalid"))
                && !printer.accepts(0, complete.withQuantity(2)),
            "an empty, damaged or stacked scroll cannot authorize printing or enter stock");
    }

    private void terrain() {
        var at = new Vector3i(x + 4, y + 1, z + 13);
        long pos = BlockPos.pack(at.x, at.y, at.z);
        Blocks.place(world, at.x, at.y - 1, at.z, "Soil_Dirt", UP);
        for (String id : List.of("Plant_Grass_Lush", "Plant_Flower_Common_White", "Plant_Sapling_Oak", "Soil_Snow_Half",
                "Soil_Sand", "Soil_Gravel", "Build_White_Cube", "Furniture_Feran_Candle")) {
            Blocks.place(world, at.x, at.y, at.z, id, UP);
            var replace = PrinterEdit.prepare(world, pos, STONE, RotationTuple.NONE, true);
            test.expect(id.equals(Blocks.withoutState(Blocks.type(world, at.x, at.y, at.z)).getId())
                && PrinterEdit.prepare(world, pos, STONE, RotationTuple.NONE, false) == null
                && replace != null && replace.allowed(world) && replace.write(world, at.x, at.y, at.z, true)
                && STONE.equals(Blocks.type(world, at.x, at.y, at.z).getId()), "print over " + id + " after approval");
            Blocks.place(world, at.x, at.y, at.z, "air", UP);
        }
        for (var liquid : List.of("Water_Source", "Lava_Source")) {
            Fluids.set(world, at.x, at.y, at.z, liquid, 9);
            var replace = PrinterEdit.prepare(world, pos, STONE, RotationTuple.NONE, true);
            Fluids.set(world, at.x, at.y, at.z, null, 0);
            test.expect(replace != null && !replace.allowed(world), "reject a stale " + liquid + " approval");
            Fluids.set(world, at.x, at.y, at.z, liquid, 9);
            replace = PrinterEdit.prepare(world, pos, STONE, RotationTuple.NONE, true);
            test.expect(replace != null && replace.allowed(world) && replace.write(world, at.x, at.y, at.z, true)
                && Fluids.fluid(world, at.x, at.y, at.z) == null && STONE.equals(Blocks.type(world, at.x, at.y, at.z).getId()),
                "displace " + liquid + " at the printing position");
            Blocks.place(world, at.x, at.y, at.z, "air", UP);
            Fluids.set(world, at.x, at.y, at.z, null, 0);
        }
        for (String id : List.of(CHEST, "Rock_Bedrock", "Kinetic_Millstone")) {
            Blocks.place(world, at.x, at.y, at.z, id, UP);
            var edit = PrinterEdit.prepare(world, pos, STONE, RotationTuple.NONE, true);
            test.expect(edit == null || !edit.allowed(world), "protected replacement target " + id);
            Blocks.place(world, at.x, at.y, at.z, "air", UP);
        }
    }

    private void stock() {
        for (int row : List.of(SINGLE, PAIR, GUARD)) {
            var station = station(row);
            var port = ItemLookup.find(world, x + 10, y + 1, z + row, UP);
            if (!test.expect(station != null && station.total() > 0 && port != null && !port.canExtract(),
                    "a station exposes only its supply input at row " + row)) continue;
            int amount = row == PAIR ? 2 : 1;
            var stone = new ItemStack(STONE, amount);
            test.expect(port.insert(station.inventory().getItemStack((short) 0), false) == 0
                    && port.insert(stone.withMetadata("Marked", Codec.INTEGER, 1), false) == 0
                    && port.insert(new ItemStack(CHEST), true) == 1 && port.insert(new ItemStack("Ingredient_Bar_Iron"), false) == 0 && port.insert(stone, true) == amount
                    && stock(station, STONE) == 0 && port.insert(stone, false) == amount
                    && port.extract(1, stack -> true, false) == null && stock(station, STONE) == amount,
                "only a paid building supply changes stock at row " + row);
            var powder = new ItemStack(BlueprintStation.POWDER);
            test.expect(port.insert(powder.withMetadata("Marked", Codec.INTEGER, 1), false) == 0
                && port.insert(powder, true) == 1 && station.shots() == 0 && port.insert(powder, false) == 1,
                "load a plain powder through the supply port at row " + row);
            if (row == PAIR) port.insert(new ItemStack(PLANK, 2), false);
            if (row == SINGLE) port.insert(new ItemStack(STAIR), false);
            var saved = reload(station);
            test.expect(saved.materials().equals(station.materials()) && saved.inventory() != station.inventory()
                    && SignalInputs.receiver(Blocks.type(world, x + 10, y + 1, z + row)) != null
                    && SignalReadings.read(world, x + 10, y + 1, z + row, SignalReadings.Kind.ITEMS).level() > 0,
                "copies keep a separate inventory and support material and signal readings");
        }
        test.expect(Inspector.inspect(world, x + 10, y + 1, z + SINGLE).stream().anyMatch(line -> line.startsWith("Need ")),
            "the Probe identifies the missing plank");
        var printer = new Vector3i(x + 10, y + 1, z + SINGLE);
        var note = ControlNotes.copy(world, printer, new ItemStack(WorkshopKit.CLIPBOARD));
        var summary = note == null ? List.<ClipboardBook.Line>of() : ClipboardBook.lines(save(note), true);
        test.expect(summary.size() == 3 && !summary.getFirst().done()
            && summary.stream().filter(row -> row.done() && row.text().startsWith("Ready · ")).count() == 2
            && !ControlNotes.paste(world, new Vector3i(x + 10, y + 1, z + PAIR), note),
            "the printer lists the missing plank first and checks off both supplied materials on the clipboard");
        var wanted = List.of(new ItemStack(PLANK));
        var copy = ClipboardBook.share(save(note), new ItemStack(WorkshopKit.CLIPBOARD));
        test.expect(wanted.equals(ClipboardBook.materials(note)) && wanted.equals(ClipboardBook.materials(copy)),
            "the exact outstanding product remains orderable after copying and sharing");
        if (copy != null && !ClipboardBook.lines(copy, true).isEmpty()) {
            var unlocked = ClipboardBook.write(copy, true,
                summary.stream().map(row -> new ClipboardBook.Line(row.text(), false)).toList());
            test.expect(wanted.equals(ClipboardBook.materials(unlocked)),
                "unchecking an already supplied line cannot create a phantom order");
            var text = ClipboardBook.lines(copy, true).getFirst().text();
            var done = ClipboardBook.write(copy, true, List.of(new ClipboardBook.Line(text, true)));
            var reopen = ClipboardBook.write(save(done), true, List.of(new ClipboardBook.Line(text, false)));
            var edited = ClipboardBook.write(reopen, true, List.of(new ClipboardBook.Line("Custom order", false)));
            test.expect(ClipboardBook.materials(done).isEmpty() && wanted.equals(ClipboardBook.materials(reopen))
                    && ClipboardBook.materials(edited).isEmpty()
                    && ClipboardBook.materials(ClipboardBook.write(edited, true, ClipboardBook.lines(copy, true))).isEmpty(),
                "only unchecked original material rows are orderable, including after reopening");
        }
    }

    private void breakLoaded() {
        var station = station(7);
        var input = ItemLookup.find(world, x + 10, y + 1, z + 7, UP);
        var source = new Vector3i(x + 3, y + 1, z + 3);
        var scroll = BlueprintStation.survey(world, source, source);
        if (!test.expect(station != null && input != null && scroll != null, "a spare printer is ready to dismantle")) return;
        var full = new ItemStack(STONE, Item.getAssetMap().getAsset(STONE).getMaxStack());
        for (short slot = 1; slot <= 9; slot++) station.inventory().setItemStackForSlot(slot, full);
        test.expect(input.insert(new ItemStack(STONE), true) == 0 && input.insert(new ItemStack(STONE), false) == 0
                && stock(station, STONE) == 9 * full.getQuantity() && ItemStack.isEmpty(station.inventory().getItemStack((short) 0)),
            "full supply slots leave the drawing slot free and reject another block");
        station.inventory().clear();
        station.inventory().setItemStackForSlot((short) 0, scroll);
        test.expect(input.insert(new ItemStack(STONE, 5), false) == 5, "load five blocks before dismantling");
        Blocks.place(world, x + 10, y + 1, z + 7, "air", UP);
        test.expect(input.insert(new ItemStack(STONE), false) == 0, "a detached supply port cannot take a delivery");
    }

    private void collect() {
        var items = new SimpleItemContainer((short) 12);
        DroppedItems.collect(world, new Vector3d(x + 7, y - 1, z + 4), new Vector3d(x + 14, y + 5, z + 10),
            ContainerPort.of(items));
        var drops = Containers.stacks(items);
        test.expect(drops.stream().filter(s -> station(SINGLE).accepts(0, s)).count() == 1
                && drops.stream().filter(s -> STONE.equals(s.getItemId())).mapToInt(ItemStack::getQuantity).sum() == 5,
            "dismantling a printer returns the one reusable drawing and all five unspent blocks once");
    }

    private void click(PretendPlayer visitor, int row, String button) {
        station(row).click(world, x + 10, y + 1, z + row, visitor.ref(), button);
    }

    private void useScroll(PretendPlayer visitor, Vector3i target) {
        var ref = visitor.ref().getReference();
        ref.getStore().forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
            for (int i = 0; i < chunk.size(); i++) {
                if (!chunk.getReferenceTo(i).equals(ref)) continue;
                var manager = chunk.getComponent(i, InteractionModule.get().getInteractionManagerComponent());
                var context = InteractionContext.forInteraction(manager, ref, InteractionType.Secondary, buffer);
                if (target == null) SurveyInteraction.aim(world, buffer, context);
                else SurveyInteraction.use(world, buffer, context, context.getHeldItem(), target);
            }
        });
    }

    private void draw(PretendPlayer visitor) {
        var ref = visitor.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var motion = ref.getStore().getComponent(ref, MovementStatesComponent.getComponentType());
        byte selected = bar.getActiveSlot();
        short slot = selected < 0 ? 0 : selected;
        var before = bar.getInventory().getItemStack(slot);
        var states = motion.getMovementStates();
        try {
            if (selected < 0) bar.setActiveSlot((byte) slot, ref, ref.getStore());
            var movement = new MovementStates();
            movement.onGround = true;
            motion.setMovementStates(movement);
            visitor.stand(x + 5.5, y + 1, z + 4.5);
            bar.getInventory().setItemStackForSlot(slot, new ItemStack(SCROLL), false);
            var head = ref.getStore().getComponent(ref, HeadRotation.getComponentType());
            var prior = new Rotation3f(head.getRotation());
            var eye = BlockHit.eye(ref.getStore(), ref);
            var high = new Vector3i(x + 5, y + 26, z + 4);
            Blocks.place(world, high.x, high.y, high.z, STONE, UP);
            head.setRotation(Rotation3f.lookAt(eye, new Vector3d(high.x + .5, high.y + .5, high.z + .5)));
            useScroll(visitor, null);
            var far = bar.getInventory().getItemStack(slot).getFromMetadataOrNull("KineticCorner", Codec.LONG);
            test.expect(far != null && far == BlockPos.pack(high.x, high.y, high.z),
                "a right-click can mark the first block in sight beyond normal interaction reach · " + far);
            bar.getInventory().setItemStackForSlot(slot, new ItemStack(SCROLL), false);
            movement.crouching = true;
            test.expect(visitor.requestHotbar(slot, (slot + bar.getInventory().getCapacity() - 1) % bar.getInventory().getCapacity()),
                "a crouched wheel step on a blank scroll chooses air distance");
            movement.crouching = false;
            useScroll(visitor, null);
            var air = bar.getInventory().getItemStack(slot).getFromMetadataOrNull("KineticCorner", Codec.LONG);
            test.expect(air != null && BlockPos.y(air) == (int) Math.floor(eye.y + 1) && BlockPos.x(air) == high.x
                && BlockPos.z(air) == high.z, "a set distance marks the air instead of the distant terrain · " + air);
            Blocks.place(world, high.x, high.y, high.z, "air", UP);
            head.setRotation(prior);
            bar.getInventory().setItemStackForSlot(slot, new ItemStack(SCROLL), false);
            var corner = new Vector3i(x + 3, y + 1, z + 3);
            useScroll(visitor, corner);
            var marked = bar.getInventory().getItemStack(slot);
            test.expect(!station(SINGLE).accepts(0, marked) && marked.getFromMetadataOrNull("KineticCorner", Codec.LONG) != null,
                "the first click records a corner on this particular scroll");
            bar.getInventory().setItemStackForSlot(slot, save(marked), false);
            useScroll(visitor, new Vector3i(x + 4, y + 2, z + 3));
            var filled = bar.getInventory().getItemStack(slot);
            test.expect(station(SINGLE).accepts(0, filled) && filled.getFromMetadataOrNull("KineticCorner", Codec.LONG) == null,
                "a second click after saving creates a reusable drawing without a world anchor");
            useScroll(visitor, corner);
            test.expect(filled.equals(bar.getInventory().getItemStack(slot)), "reading a finished plan leaves it unchanged");
            movement.crouching = true;
            motion.setMovementStates(movement);
            useScroll(visitor, corner);
            test.expect(!station(SINGLE).accepts(0, bar.getInventory().getItemStack(slot)),
                "crouching clears the scroll without erasing any source blocks");
        } finally {
            motion.setMovementStates(states);
            if (ItemStack.isEmpty(before)) bar.getInventory().removeItemStackFromSlot(slot, false);
            else bar.getInventory().setItemStackForSlot(slot, before, false);
            if (selected < 0) bar.setActiveSlot(selected, ref, ref.getStore());
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        // The mixed print needs a live timer only when its builder arrives. Keep the earlier idle-world
        // measurement free from background pulses.
        test.place(x + 7, y + 1, z + 3, TIMER, UP);
        var printer = station(SINGLE);
        var mirror = station(PAIR);
        var guard = station(GUARD);
        if (!test.expect(printer != null && mirror != null && guard != null && printer.total() == 3
                && mirror.total() == 4 && guard.total() == 1, "the stocked construction yard is ready for a visitor")) {
            then.run();
            return;
        }
        var ref = visitor.ref().getReference();
        var from = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        draw(visitor);
        visitor.stand(x + 8.5, y + 1, z + 14.5);
        visitor.forgetParticles();
        test.place(x + 9, y + 1, z + PAIR, "Signals_Constant", UP);
        click(visitor, SINGLE, "Print");
        test.expect(!printer.running(), "a print requires this viewer's preview");
        click(visitor, SINGLE, "Rotate");
        click(visitor, SINGLE, "Mirror");
        click(visitor, PAIR, "Mirror");
        test.expect(printer.dimensions().equals("1 × 2 × 2") && mirror.dimensions().equals("2 × 1 × 2"),
            "a quarter turn swaps the footprint and the mirror changes axes");
        test.expect(printer.mode() == BlueprintStation.Mode.REPLACE && guard.mode() == BlueprintStation.Mode.REPLACE,
            "new printers default to replacing eligible terrain after confirmation");
        for (int i = 0; i < 3; i++) click(visitor, GUARD, "Obstructions");
        test.expect(guard.mode() == BlueprintStation.Mode.STRICT, "select Stop for a strictly clear site");
        for (int row : List.of(SINGLE, PAIR, GUARD)) click(visitor, row, "Preview");

        test.later(6, () -> {
            test.expect(visitor.particles().stream().anyMatch(s -> s.startsWith("Kinetic_Blueprint_Outline "))
                    && visitor.particles().stream().anyMatch(s -> s.startsWith("Infinite_Outline_In_The_Way ")),
                "the viewer sees clear and obstructed sites in different colours");
            for (int row : List.of(SINGLE, PAIR, GUARD)) click(visitor, row, "Print");
            test.expect(!guard.running() && is(11, 1, GUARD, PLANK) && stock(guard, STONE) == 1,
                "a different block at the destination prevents printing without a charge");
            click(visitor, SINGLE, "Rotate");
            test.expect(printer.running() && printer.dimensions().equals("1 × 2 × 2")
                    && !printer.accepts(0, guard.inventory().getItemStack((short) 0)),
                "layout and scroll stay locked after a confirmed print");
            Blocks.place(world, x + 11, y + 1, z + GUARD, "air", UP);
            visitor.stand(x + 11.5, y + 1, z + GUARD + .5);
            click(visitor, GUARD, "Preview");
            click(visitor, GUARD, "Print");
        });
        test.later(8, () -> {
            var shot = printer.projectile();
            test.expect(aimed(), "a noncollectible print head lifts and yaws diagonally along the initial shot tangent");
            test.expect(shot != null && shot.y > y + 2 && shot.x > x + 10.5 && shot.x < x + 11.5
                    && printer.progress() == 0 && stock(printer, STONE) == 1 && stock(printer, BlueprintStation.POWDER) == 1,
                "a block arcs toward its rotated target before the powder and stone are spent · " + shot);
        });
        test.later(12, () -> {
            test.expect(printer.projectile() == null && printer.progress() == 1 && printer.working() && is(11, 1, SINGLE + 1, STONE)
                    && stock(printer, STONE) == 0 && stock(printer, STAIR) == 1,
                "the first stroke pays for exactly one rotated block");
            test.expect(mirror.running() && mirror.progress() == 0 && stock(mirror, STONE) == 2
                    && SignalInputs.level(world, x + 10, y + 1, z + PAIR) > 0,
                "the mirror holds both halves while the signal is on");
            test.expect(guard.running() && guard.progress() == 0 && stock(guard, STONE) == 1
                    && Blocks.type(world, x + 11, y + 1, z + GUARD) == BlockType.EMPTY,
                "the printer never builds through its operator");
            click(visitor, GUARD, "Stop");
            visitor.stand(x + 8.5, y + 1, z + 14.5);
            Blocks.place(world, x + 9, y + 1, z + PAIR, "air", UP);
            test.expect(printer.shots() == 399 && stock(printer, BlueprintStation.POWDER) == 0
                && reload(printer).shots() == 399 && mirror.shots() == 0 && stock(mirror, BlueprintStation.POWDER) == 1
                && guard.shots() == 0 && stock(guard, BlueprintStation.POWDER) == 1,
                "the first payment loads 400, leaving 399 across a save, while blocked and signalled jobs keep loose powder");
            Blocks.place(world, x + 9, y + 1, z + SINGLE, "Kinetic_Creative_Supply_Crate", UP);
            test.expect(printer.fuel(world, x + 10, y + 1, z + SINGLE, visitor.ref()).startsWith("Creative Crate"),
                "an adjacent crate offers free supplies by default even after a paid first shot");
            Blocks.place(world, x + 9, y + 1, z + SINGLE, "air", UP);
        });
        test.later(27, () -> {
            test.expect(!aimed(), "the nozzle retracts once a stalled shot cycle ends");
            test.expect(printer.progress() == 1 && printer.running() && !printer.working() && printer.status().startsWith("Need "),
                "a removed crate cannot bypass a missing survival plank");
            click(visitor, SINGLE, "Stop");
            click(visitor, SINGLE, "Preview");
            test.expect(printer.materials().stream().anyMatch(row -> row.item().equals(STONE) && row.needed() == 0),
                "the resumed bill excludes the stone already in place");
            var port = ItemLookup.find(world, x + 10, y + 1, z + SINGLE, UP);
            test.expect(port != null && port.insert(new ItemStack(PLANK), false) == 1, "a chute can provide the missing plank");
            click(visitor, SINGLE, "Print");
            click(visitor, GUARD, "Preview");
            click(visitor, GUARD, "ZMinus");
            click(visitor, GUARD, "Print");
            test.expect(!guard.running() && stock(guard, STONE) == 1, "an offset change invalidates the previous preview");
        });
        test.later(76, () -> {
            test.expect(!printer.running() && printer.progress() == 3 && printer.contents().size() == 1
                    && stock(printer, SCROLL) == 1 && is(11, 1, SINGLE, PLANK) && is(11, 2, SINGLE, STAIR)
                    && Blocks.rotate(Blocks.rotation(world, x + 11, y + 2, z + SINGLE), 0, 0, 1).x == -1,
                "the reflected stair faces west and the reusable scroll is the only thing left");
            test.expect(printer.shots() == 397 && mirror.shots() == 396,
                "stops and matching cells cost nothing and the mirror pays once per copy");
            test.expect(!mirror.running() && mirror.progress() == 4 && mirror.contents().size() == 1
                    && is(11, 1, PAIR, STONE) && is(12, 1, PAIR, PLANK)
                    && is(11, 1, PAIR + 1, STONE) && is(12, 1, PAIR + 1, PLANK),
                "both halves use their own materials and finish after the signal clears");
            click(visitor, GUARD, "Preview");
            click(visitor, GUARD, "Print");
            visitor.stand(x + 26.5, y + 1, z + 1.5);
        });
        test.later(82, () -> {
            test.expect(!guard.running() && stock(guard, STONE) == 0 && is(11, 1, GUARD - 1, STONE),
                "a confirmed job continues in loaded terrain when its builder walks away");
            live(visitor, mirror, () -> factory(visitor, () -> {
                visitor.stand(from.x, from.y, from.z);
                visitor.forgetParticles();
                then.run();
            }));
        });
    }

    private void factory(PretendPlayer visitor, Runnable then) {
        visitor.stand(x + 8.5, y + 1, z + 14.5);
        var box = ItemLookup.find(world, x + 6, y + 1, z + 3, UP);
        var bars = new ItemStack("Ingredient_Bar_Iron", 9).withMetadata("Lot", Codec.INTEGER, 77);
        test.expect(box != null && box.insert(bars, false) == 9, "fill the source with nine marked bars");
        Controls.configure(world, x + 7, y + 1, z + 3, 137);
        var source = new Vector3i(x + 6, y + 1, z + 3);
        var plan = BlueprintStation.survey(world, source, new Vector3i(source).add(2, 0, 0));
        var station = station(GUARD);
        if (!test.expect(plan != null && station.accepts(0, plan), "a chest, timer and shaft form one drawing")) {
            then.run();
            return;
        }
        var stock = station.inventory();
        stock.setItemStackForSlot((short) 0, save(plan));
        stock.setItemStackForSlot((short) 1, new ItemStack(CHEST));
        stock.setItemStackForSlot((short) 2, new ItemStack(TIMER));
        stock.setItemStackForSlot((short) 3, new ItemStack(SHAFT));
        var at = new Vector3i(x + 10, y + 1, z + GUARD);
        test.expect(station.configure(world, at, new int[]{0, 0, 1, 0, 1}) && station.total() == 3
            && station.materials().stream().allMatch(row -> row.needed() == 1 && row.available() == 1),
            "budget each ordinary item exactly once without cargo");
        click(visitor, GUARD, "Preview");
        click(visitor, GUARD, "Print");
        test.later(55, () -> {
            var printed = ItemLookup.find(world, x + 11, y + 1, z + GUARD + 1, UP);
            test.expect(station.progress() == 3 && !station.running() && station.contents().size() == 1
                && is(13, 1, GUARD + 1, SHAFT), "a paid mixed drawing finishes · " + station.status());
            test.expect(Controls.setting(world, x + 12, y + 1, z + GUARD + 1) == 137,
                "restore a non-default control setting on a new timer");
            test.expect(printed != null && printed.extract(64, s -> true, true) == null
                && box != null && bars.equals(box.extract(64, s -> true, true)),
                "print an empty chest and keep all nine original marked bars at the source");
            restock(visitor, station, at, then);
        });
    }

    private void restock(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        test.place(x + 9, y + 1, z + GUARD, CHEST, UP);
        test.later(5, () -> {
            var port = ItemLookup.find(world, x + 9, y + 1, z + GUARD, UP);
            if (!test.expect(port != null && port.insert(new ItemStack(CHEST), false) == 1
                    && port.insert(new ItemStack(SHAFT), false) == 1, "two materials in a neighbouring supply chest")) {
                then.run();
                return;
            }
            station.configure(world, at, new int[]{0, 0, 1, 0, -2});
            for (var action : List.of("Missing", "Feed", "Preview", "Print", "Pause")) click(visitor, GUARD, action);
            test.later(7, () -> {
                test.expect(station.paused() && station.running() && station.progress() == 0
                    && port.extract(1, s -> SHAFT.equals(s.getItemId()), true) != null,
                    "manual pause preserves every supply and the confirmed print");
                click(visitor, GUARD, "Pause");
            });
            test.later(51, () -> {
                test.expect(!station.running() && station.status().startsWith("Skipped 1")
                    && is(11, 1, GUARD - 2, CHEST) && is(13, 1, GUARD - 2, SHAFT)
                    && Blocks.type(world, x + 12, y + 1, z + GUARD - 2) == BlockType.EMPTY
                    && port.extract(1, s -> true, true) == null,
                    "skip a missing timer and draw both available items once · " + station.status());
                replace(visitor, station, at, then);
            });
        });
    }

    private void replace(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        test.place(x + 11, y + 1, z + GUARD, PLANK, UP);
        var source = new Vector3i(x + 3, y + 1, z + 3);
        station.inventory().clear();
        station.inventory().setItemStackForSlot((short) 0, BlueprintStation.survey(world, source, source));
        station.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 2));
        station.configure(world, at, new int[]{0, 0, 1, 0, 0});
        for (var action : List.of("Missing", "Obstructions", "Preview", "Print")) click(visitor, GUARD, action);
        test.later(7, () -> {
            test.expect(!station.running() && is(11, 1, GUARD, PLANK) && stock(station, STONE) == 2,
                "fill gaps skips an existing block and keeps the payment");
            click(visitor, GUARD, "Obstructions");
            click(visitor, GUARD, "Preview");
            test.place(x + 11, y + 1, z + GUARD, "Rock_Stone_Cobble", UP);
            click(visitor, GUARD, "Print");
            test.expect(!station.running() && stock(station, STONE) == 2 && is(11, 1, GUARD, "Rock_Stone_Cobble"),
                "a changed block cannot inherit an older replacement confirmation");
        });
        test.later(14, () -> {
            click(visitor, GUARD, "Preview");
            click(visitor, GUARD, "Print");
        });
        test.later(23, () -> {
            test.expect(!station.running() && is(11, 1, GUARD, STONE) && stock(station, STONE) == 1,
                "replace a loose plain block after fresh break and place checks · " + station.status());
            station.configure(world, at, new int[]{0, 0, 1, 0, 1});
            test.expect(station.mode() == BlueprintStation.Mode.REPLACE, "replacement remains the ordinary mode");
            for (var action : List.of("Preview", "Print")) click(visitor, GUARD, action);
            test.expect(!station.running() && is(11, 1, GUARD + 1, CHEST) && stock(station, STONE) == 1,
                "even explicit replacement cannot remove storage");
            test.later(8, () -> table(visitor, station, at, () ->
                foldedWire(visitor, station, at, () -> test.later(7, () -> signalRow(visitor, station, at, () -> glue(visitor, station, at, then))))));
        });
    }

    private void table(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        String table = "Furniture_Crude_Table";
        var from = new Vector3i(x + 4, y + 6, z + 17);
        var to = new Vector3i(x + 11, y + 6, z + 17);
        for (var p : List.of(from, to)) for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) {
            Blocks.place(world, p.x + i, p.y - 1, p.z + j, STONE, UP);
        }
        var far = new Vector3i(to).add(1, 0, 1);
        Blocks.place(world, from.x, from.y, from.z, table, RotationTuple.NONE);
        Blocks.place(world, far.x, far.y, far.z, PLANK, UP);
        var corner = new Vector3i(from).add(1, 0, 1);
        test.expect(BlueprintStation.survey(world, from, from) == null && BlueprintStation.survey(world, corner, corner) == null,
            "a cut through a four-cell table cannot leave a partial plan");
        var drawing = BlueprintStation.survey(world, from, corner);
        station.inventory().clear();
        if (test.expect(drawing != null && station.accepts(0, drawing),
                "a full two by two selection records the table once · " + BlueprintStation.supply(new ItemStack(table))
                    + " · spaces " + Blocks.spaces(world, from.x, from.y, from.z).length)) {
            station.inventory().setItemStackForSlot((short) 0, save(drawing));
            station.inventory().setItemStackForSlot((short) 1, new ItemStack(table));
            station.configure(world, at, new int[]{1, 1, 1, 5, -2});
            for (String key : List.of("Preview", "Print")) click(visitor, GUARD, key);
            test.expect(!station.running() && stock(station, table) == 1 && station.total() == 1 && station.status().startsWith("Blocked")
                    && PLANK.equals(Blocks.type(world, far.x, far.y, far.z).getId()),
                "a far corner obstruction blocks the rotated, mirrored table without payment · " + station.status());
            Blocks.place(world, far.x, far.y, far.z, "air", UP);
            test.later(8, () -> {
                for (String key : List.of("Preview", "Print")) click(visitor, GUARD, key);
            });
        }
        int before = station.shots();
        test.later(10, () -> {
            test.expect(station.projectile() != null && stock(station, table) == 1, "a displayed table is still in stock");
            station.inventory().removeItemStackFromSlot((short) 1);
        });
        test.later(16, () -> {
            test.expect(station.progress() == 0 && station.projectile() == null && station.shots() == before
                    && Blocks.type(world, to.x, to.y, to.z) == BlockType.EMPTY,
                "removing a supply in flight cannot create a block or debit a shot");
            station.inventory().setItemStackForSlot((short) 1, new ItemStack(table));
        });
        test.later(41, () -> {
            long base = Blocks.origin(world, to.x, to.y, to.z);
            boolean complete = true;
            for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) {
                complete &= Blocks.origin(world, to.x + i, to.y, to.z + j) == base;
            }
            test.expect(drawing != null && complete && station.progress() == 1 && stock(station, table) == 0,
                "one paid rotated table fills all and only four selected cells · " + station.status());
            for (var p : List.of(from, to)) for (int i = 0; i < 2; i++) for (int j = 0; j < 2; j++) {
                Blocks.place(world, p.x + i, p.y, p.z + j, "air", UP);
                Blocks.place(world, p.x + i, p.y - 1, p.z + j, "air", UP);
            }
            then.run();
        });
    }

    private void foldedWire(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        var start = new Vector3i(x + 4, y + 6, z + 17);
        var end = new Vector3i(x + 11, y + 6, z + 17);
        for (var side : new Direction[]{Direction.DOWN, UP, Direction.EAST})
            Blocks.place(world, start.x + side.dx, start.y + side.dy, start.z + side.dz, STONE, UP);
        Blocks.place(world, start.x, start.y, start.z, SurfaceWires.WIRE, RotationTuple.NONE);
        var wire = WireFaces.provider();
        if (!test.expect(wire != null && wire.fit(world, start, Direction.EAST, SurfaceWires.ITEM)
                && wire.fit(world, start, UP, SurfaceWires.WIRE), "fit ordinary floor and ceiling strips plus a surface wall strip")) {
            then.run();
            return;
        }
        var drawing = BlueprintStation.survey(world, new Vector3i(start).add(0, -1, 0), new Vector3i(start).add(1, 1, 0));
        station.inventory().clear();
        if (!test.expect(drawing != null && station.accepts(0, drawing), "survey a cell shared by two wire materials")) {
            then.run();
            return;
        }
        station.inventory().setItemStackForSlot((short) 0, save(drawing));
        station.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 3));
        station.inventory().setItemStackForSlot((short) 2, new ItemStack(SurfaceWires.WIRE, 2));
        station.inventory().setItemStackForSlot((short) 3, new ItemStack(SurfaceWires.ITEM));
        station.configure(world, at, new int[]{1, 2, 1, 4, -2});
        int before = station.shots();
        test.later(7, () -> {
            click(visitor, GUARD, "Preview");
            click(visitor, GUARD, "Print");
            test.expect(station.running() && station.total() == 6, "turn and reflect three supports and three paid faces · "
                + station.status() + " · " + station.materials());
            test.when(() -> !station.running(), 160, () -> {
                int plain = 1 << Direction.DOWN.ordinal() | 1 << UP.ordinal();
                int folded = plain | 1 << Direction.SOUTH.ordinal();
                test.expect(new WireFaces.State(folded, plain).equals(wire.read(world, end))
                        && station.progress() == 6 && before - station.shots() == 6
                        && stock(station, SurfaceWires.WIRE) == 0 && stock(station, SurfaceWires.ITEM) == 0,
                    "one shot and one correct item per face, including ceiling and mirrored wall · " + station.status()
                        + " · " + wire.read(world, end) + " · " + station.progress() + " · " + station.materials());
                click(visitor, GUARD, "Preview");
                test.expect(station.materials().stream().allMatch(row -> row.needed() == 0),
                    "a repeat preview needs no extra strips for complete wiring");
                click(visitor, GUARD, "Stop");
                for (var p : List.of(start, end)) {
                    Blocks.place(world, p.x, p.y, p.z, "air", UP);
                    for (var d : new Direction[]{Direction.DOWN, UP, p == start ? Direction.EAST : Direction.SOUTH})
                        Blocks.place(world, p.x + d.dx, p.y + d.dy, p.z + d.dz, "air", UP);
                }
                then.run();
            });
        });
    }

    private void signalRow(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        var from = new Vector3i(x + 4, y + 6, z + 17);
        var to = new Vector3i(x + 11, y + 6, z + 17);
        String[] items = {"Signals_Repeater", "Signals_Filter_Tube", "Signals_Item_Tube", PostedClipboard.ID};
        String[] values = {"S1:3", "S1:0|Ingredient_Bar_Iron", "S1:32", "N1:1\n1Bring copper\n0Check water\n1Turn pump\n0Add fuel\n1Start line"};
        station.inventory().clear();
        for (int i = 0; i < items.length; i++) {
            var src = new Vector3i(from).add(i, 0, 0);
            Blocks.place(world, src.x, src.y - 1, src.z, STONE, UP);
            Blocks.place(world, to.x, to.y - 1, to.z + i, STONE, UP);
            Blocks.place(world, src.x, src.y, src.z, items[i], RotationTuple.NONE);
            test.expect(ControlNotes.restore(world, src, items[i], values[i]), "prepare " + items[i]);
            station.inventory().setItemStackForSlot((short) (1 + i), new ItemStack(i == 3 ? WorkshopKit.CLIPBOARD : items[i]));
        }
        var plan = BlueprintStation.survey(world, from, new Vector3i(from).add(items.length - 1, 0, 0));
        if (plan != null) station.inventory().setItemStackForSlot((short) 0, save(plan));
        station.configure(world, at, new int[]{1, 2, 1, 5, -2});
        test.expect(station.total() == 4 && station.materials().stream().anyMatch(m -> WorkshopKit.CLIPBOARD.equals(m.item())
                && m.needed() == 1 && m.available() == 1) && !BlueprintStation.supply(new ItemStack(PostedClipboard.ID))
                && !ControlNotes.accepts(PostedClipboard.ID, "N1:0\n1<unsafe>")
                && !ControlNotes.accepts(PostedClipboard.ID, "N1:1\n1Short"),
            "quote one blank clipboard and reject malformed checklists · " + station.materials());
        click(visitor, GUARD, "Preview");
        click(visitor, GUARD, "Print");
        test.when(() -> !station.running(), 120, () -> {
            var face = new Vector3i(to).add(0, 0, 2);
            var delay = com.hytaleinfinite.signals.SignalLogic.at(world, to.x, to.y, to.z);
            var filter = com.hytaleinfinite.signals.Tube.at(world, to.x, to.y, to.z + 1);
            var tube = com.hytaleinfinite.signals.Tube.at(world, face.x, face.y, face.z);
            test.expect(station.progress() >= 3 && delay != null && delay.delay() == 4 && delay.output() == 0
                    && filter != null && new ItemStack("Ingredient_Bar_Iron").equals(filter.sample()) && filter.contents().isEmpty()
                    && tube != null && !tube.open(Direction.SOUTH) && tube.open(Direction.NORTH) && tube.open(Direction.EAST),
                "print a four-step repeater, an empty sample filter and a reflected closed tube end · " + station.status()
                    + " · " + ControlNotes.drawing(world, to) + " · " + ControlNotes.drawing(world, face));
            var board = PostedClipboard.at(world, to.x, to.y, to.z + 3);
            test.expect(station.progress() == 4 && stock(station, WorkshopKit.CLIPBOARD) == 0
                    && board != null && board.page() == 1 && board.display().equals("+ Start line")
                    && ClipboardBook.lines(board.item(), false).size() == 5 && ClipboardBook.lines(board.item(), true).isEmpty()
                    && ClipboardBook.profiles(board.item()).isEmpty(),
                "the printed clipboard keeps the public checklist, marks and page · " + station.status()
                    + " · " + (board == null ? "missing" : board.display()));
            for (int i = 0; i < items.length; i++) for (int j = 0; j >= -1; j--) {
                Blocks.place(world, from.x + i, from.y + j, from.z, "air", UP);
                Blocks.place(world, to.x, to.y + j, to.z + i, "air", UP);
            }
            then.run();
        });
    }

    private void glue(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        var source = new Vector3i(x + 4, y + 6, z + 17);
        for (int i = 0; i < 4; i++) Blocks.place(world, source.x + i, source.y, source.z, STONE, UP);
        long a = BlockPos.pack(source.x, source.y, source.z);
        long b = BlockPos.pack(source.x + 1, source.y, source.z);
        long c = BlockPos.pack(source.x + 2, source.y, source.z);
        long d = BlockPos.pack(source.x + 3, source.y, source.z);
        test.expect(Bonds.join(world, a, b) == 1 && Bonds.join(world, c, d) == 1, "two independent glued pairs touch");
        var drawing = BlueprintStation.survey(world, source, new Vector3i(source).add(2, 0, 0));
        var owner = visitor.ref().getUuid();
        var transfer = BlueprintArchive.request(owner, 7, false, true, true, drawing)
            .thenCompose(done -> BlueprintArchive.request(owner, 7, false, false, false, null));
        var bag = new SimpleItemContainer((short) 1);
        bag.setItemStackForSlot((short) 0, new ItemStack(SCROLL));
        test.when(transfer::isDone, 90, () -> {
            var result = transfer.getNow(null);
            test.expect(result != null && result.copyTo(bag).startsWith("Copied 3"), "transfer a glued drawing through a file");
            station.inventory().clear();
            station.inventory().setItemStackForSlot((short) 0, save(bag.getItemStack((short) 0)));
            station.inventory().setItemStackForSlot((short) 1, new ItemStack(STONE, 3));
            station.configure(world, at, new int[]{1, 2, 1, 5, -3});
            for (String key : List.of("Preview", "Print")) click(visitor, GUARD, key);
            test.later(60, () -> {
                int dx = at.x + 1, dy = at.y + 5, dz = at.z - 3;
                long first = BlockPos.pack(dx, dy, dz);
                long next = BlockPos.pack(dx, dy, dz + 1);
                long last = BlockPos.pack(dx, dy, dz + 2);
                test.expect(station.progress() == 3 && Bonds.linked(world, first, next) && !Bonds.linked(world, next, last)
                        && Bonds.group(world, last).length == 1 && Bonds.linked(world, c, d),
                    "mirror and rotate exactly one interior bond, preserving the original external bond · " + station.status());
                for (int i = 0; i < 4; i++) Blocks.place(world, source.x + i, source.y, source.z, "air", UP);
                for (int i = 0; i < 3; i++) Blocks.place(world, dx, dy, dz + i, "air", UP);
                slabs(visitor, station, at, then);
            });
        });
    }

    private void slabs(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        String half = "Rock_Stone_Brick_Half";
        var source = new Vector3i(x + 4, y + 6, z + 17);
        var target = new Vector3i(at).add(1, 5, -3);
        for (int i = 0; i < 2; i++) {
            test.expect(Blocks.place(world, source.x + i, source.y, source.z, half, RotationTuple.NONE), "lay half " + i);
        }
        test.expect(Blocks.setState(world, source.x, source.y, source.z, "Block"), "combine two stone slabs in the survey");
        var sheet = BlueprintStation.survey(world, source, new Vector3i(source).add(1, 0, 0));
        if (!test.expect(sheet != null && station.accepts(0, save(sheet)), "save a native double slab next to a single")) {
            then.run();
            return;
        }
        station.inventory().clear();
        station.inventory().setItemStackForSlot((short) 0, save(sheet));
        station.inventory().setItemStackForSlot((short) 1, new ItemStack(half, 2));
        test.expect(station.configure(world, at, new int[]{0, 0, 1, 5, -3}) && station.total() == 3
                && station.materials().equals(List.of(new BlueprintStation.Material(half, 3, 2, 3))),
            "one pair and one single cost three halves · " + station.materials());
        test.expect(Blocks.place(world, target.x, target.y, target.z, half, RotationTuple.NONE),
            "start with one paid slab at the destination");
        int shots = station.shots();
        click(visitor, GUARD, "Preview");
        test.expect(station.materials().equals(List.of(new BlueprintStation.Material(half, 2, 2, 3))),
            "credit the first installed half before printing · " + station.materials());
        click(visitor, GUARD, "Print");
        test.later(55, () -> {
            test.expect(station.progress() == 3 && !station.running() && stock(station, half) == 0 && station.shots() == shots - 2
                    && "Block".equals(Blocks.state(world, target.x, target.y, target.z))
                    && half.equals(Blocks.type(world, target.x + 1, target.y, target.z).getId()),
                "finish the pair and the neighbouring single for two shots · " + station.status());
            click(visitor, GUARD, "Preview");
            test.expect(station.materials().equals(List.of(new BlueprintStation.Material(half, 0, 0, 3))),
                "recognize both installed halves on the next preview · " + station.materials());
            for (int i = 0; i < 2; i++) {
                Blocks.place(world, source.x + i, source.y, source.z, "air", UP);
                Blocks.place(world, target.x + i, target.y, target.z, "air", UP);
            }
            long pos = BlockPos.pack(target.x, target.y, target.z);
            var pinned = sheet.withMetadata("KineticAnchor", Codec.LONG, pos)
                .withMetadata("KineticAnchorWorld", Codec.STRING, world.getWorldConfig().getUuid().toString());
            var mobile = MobileDrawing.bind(world, visitor.ref(), pinned);
            if (test.expect(mobile != null, "pin the slab drawing to a moving deployer")) {
                var paid = new ItemStack(half);
                Fluids.set(world, target.x, target.y, target.z, "Water_Source", 8);
                test.expect(mobile.place(world, pinned, pos, paid, () -> true)
                    && half.equals(Blocks.type(world, target.x, target.y, target.z).getId()),
                    "one moving print stroke lays only one half");
                test.expect(Fluids.fluid(world, target.x, target.y, target.z) == null,
                    "a moving print stroke displaces the water in its target");
                test.expect(!mobile.place(world, pinned, pos, paid, () -> false)
                    && half.equals(Blocks.type(world, target.x, target.y, target.z).getId()),
                    "a cancelled second stroke leaves the paid half in place");
                test.expect(mobile.place(world, pinned, pos, paid, () -> true)
                    && "Block".equals(Blocks.state(world, target.x, target.y, target.z))
                    && mobile.material(world, pinned, pos) == null
                    && !mobile.place(world, pinned, pos, paid, () -> true),
                    "a moving head completes the pair once and cannot charge a third half");
                Blocks.place(world, target.x, target.y, target.z, "air", UP);
            }
            String door = "Furniture_Crude_Door";
            Blocks.place(world, source.x, source.y - 1, source.z, STONE, UP);
            Blocks.place(world, target.x, target.y - 1, target.z, STONE, UP);
            Blocks.place(world, source.x, source.y, source.z, door, RotationTuple.NONE);
            var fixture = BlueprintStation.survey(world, source, new Vector3i(source).add(0, 1, 0));
            if (test.expect(fixture != null, "draw a two-block door for a moving head")) {
                var scroll = fixture.withMetadata("KineticAnchor", Codec.LONG, pos)
                    .withMetadata("KineticAnchorWorld", Codec.STRING, world.getWorldConfig().getUuid().toString());
                var tall = MobileDrawing.bind(world, visitor.ref(), scroll);
                test.expect(tall != null && !tall.fits(world, scroll, pos, p -> p == pos)
                        && tall.fits(world, scroll, pos, p -> true),
                    "a mounted printer must have space for both halves of a door");
                test.expect(tall != null && tall.place(world, scroll, pos, new ItemStack(door), () -> true)
                        && door.equals(Blocks.type(world, target.x, target.y, target.z).getId())
                        && Blocks.origin(world, target.x, target.y + 1, target.z) == pos,
                    "a moving printer installs both halves of the door for one item");
            }
            for (var p : List.of(source, target)) {
                Blocks.place(world, p.x, p.y, p.z, "air", UP);
                Blocks.place(world, p.x, p.y - 1, p.z, "air", UP);
            }
            test.later(8, () -> turnBasin(visitor, station, at, then));
        });
    }

    private void turnBasin(PretendPlayer visitor, BlueprintStation station, Vector3i at, Runnable then) {
        var source = new Vector3i(x + 4, y + 6, z + 17);
        int bx = at.x + 1, by = at.y + 5, bz = at.z - 3;
        test.expect(Blocks.place(world, source.x, source.y, source.z, "Kinetic_Basin", RotationTuple.NONE),
            "place a basin facing the default way");
        var sample = FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "SelfTest_Sap");
        var original = Basins.at(world, source.x, source.y, source.z);
        if (!test.expect(original != null && sample != null
                && Basins.configure(world, source.x, source.y, source.z, Direction.EAST, sample)
                && original.insert(new ItemStack(SHAFT), false) == 1
                && original.fluidPort(UP).insert("Water", 880, false) == 880,
                "load the survey basin and point its product filter and outlet at different targets")) {
            then.run();
            return;
        }
        var note = ControlNotes.copy(world, source, new ItemStack(WorkshopKit.CLIPBOARD));
        var data = ControlNotes.drawing(world, source);
        var sheet = BlueprintStation.survey(world, source, source);
        test.expect(data != null && !data.isEmpty() && note != null && original.contents().size() == 1
                && original.fluidPort(UP).amount() == 880 && original.route() == Direction.EAST
                && !ControlNotes.accepts("Kinetic_Basin", data + "AA=="),
            "reading the settings leaves contents alone and trailing data is rejected");
        if (data != null) {
            var reflected = ControlNotes.orient("Kinetic_Basin", data, 0, 1);
            test.expect(ControlNotes.restore(world, source, "Kinetic_Basin", reflected) && original.route() == Direction.WEST
                    && ControlNotes.orient("Kinetic_Basin", reflected, 0, 1).equals(data),
                "reflect just the outlet across the drawing and get the original settings back on a second reflection");
        }
        test.expect(note != null && ControlNotes.paste(world, source, save(note))
                && ControlNotes.paste(world, source, save(note)) && original.route() == Direction.EAST
                && original.contents().size() == 1 && original.fluidPort(UP).amount() == 880,
            "pasting twice keeps the saved outlet and never adds or consumes contents");
        Blocks.place(world, source.x, source.y, source.z, "air", UP);
        if (!test.expect(sheet != null, "survey a basin for a quarter turn")) {
            then.run();
            return;
        }
        station.inventory().clear();
        station.inventory().setItemStackForSlot((short) 0, save(sheet));
        station.inventory().setItemStackForSlot((short) 1, new ItemStack("Kinetic_Basin"));
        test.expect(station.configure(world, at, new int[]{1, 0, 1, 5, -3}), "rotate the basin drawing once");
        click(visitor, GUARD, "Preview");
        click(visitor, GUARD, "Print");
        test.later(40, () -> {
            var basin = Basins.at(world, bx, by, bz);
            var rotation = Blocks.rotation(world, bx, by, bz);
            if (!test.expect(basin != null && station.progress() == 1 && stock(station, "Kinetic_Basin") == 0
                    && Direction.of(Blocks.rotate(rotation, -1, 0, 0)) == Direction.SOUTH,
                    "print and turn the paid basin · " + station.status() + " · " + rotation)) {
                then.run();
                return;
            }
            test.expect(basin.route() == Direction.NORTH && basin.contents().isEmpty()
                    && basin.fluidPorts(null).stream().allMatch(p -> p.amount() == 0)
                    && FluidContainers.fluid(basin.productExample()).equals("SelfTest_Sap"),
                "print the exact liquid choice and rotated outlet without any ingredient or liquid");
            for (var local : Direction.ALL) {
                var side = Direction.of(local.dz, local.dy, -local.dx);
                var first = FluidLookup.find(world, bx, by, bz, side);
                var all = FluidLookup.findAll(world, bx, by, bz, side);
                var expected = FluidLookup.identity(basin.fluidPort(local));
                test.expect(first != null && FluidLookup.identity(first) == expected && all.size() == 4
                        && FluidLookup.identity(all.getFirst()) == expected,
                    "all four stores stay connected with the correct preference on " + side);
            }
            var water = FluidLookup.find(world, bx, by, bz, Direction.SOUTH);
            var lava = FluidLookup.find(world, bx, by, bz, Direction.WEST);
            test.expect(water != null && lava != null && water.insert("Water", 350, false) == 350
                    && lava.insert("Lava", 125, false) == 125 && basin.fluidPort(Direction.WEST).amount() == 350
                    && basin.fluidPort(Direction.NORTH).amount() == 125,
                "the rotated feeds remain independent");
            var panel = Inspector.inspect(world, bx, by, bz);
            test.expect(panel.stream().anyMatch(s -> s.startsWith("In · South 350") && s.contains("West 125"))
                    && panel.stream().anyMatch(s -> s.startsWith("Out · North empty") && s.contains("East empty")),
                "inspect all four rotated faces · " + panel);
            test.expect(basin.route() == Direction.NORTH, "the rotated drawing selected the world north outlet");
            test.later(10, () -> {
                test.expect(basin.spout() == Direction.NORTH && "Spout_East".equals(Blocks.state(world, bx, by, bz)),
                    "the spout renders facing its actual exit after printing · " + Blocks.state(world, bx, by, bz));
                var atBasin = new Vector3i(bx, by, bz);
                test.expect(note != null && ControlNotes.paste(world, atBasin, save(note)) && basin.route() == Direction.EAST
                        && FluidContainers.fluid(basin.productExample()).equals("SelfTest_Sap")
                        && basin.fluidPort(Direction.NORTH).amount() == 125,
                    "the clipboard uses the saved compass choice without replacing existing liquid");
                test.expect(Basins.configure(world, bx, by, bz, Direction.DOWN, null), "set hold and clear the product");
                var hold = ControlNotes.drawing(world, atBasin);
                test.expect(hold != null && !hold.isEmpty() && ControlNotes.orient("Kinetic_Basin", hold, 3, 2).equals(hold)
                        && Basins.configure(world, bx, by, bz, UP, null) && "".equals(ControlNotes.drawing(world, atBasin))
                        && ControlNotes.restore(world, atBasin, "Kinetic_Basin", hold) && basin.route() == Direction.DOWN
                        && basin.productExample() == null, "hold survives turning and a blank automatic basin needs no settings");
                Blocks.place(world, bx, by, bz, "air", UP);
                new WaterDrawingTests(test, world, visitor, station, at).run(then);
            });
        });
    }

    private void live(PretendPlayer visitor, BlueprintStation mirror, Runnable then) {
        var ref = visitor.ref().getReference();
        var mode = ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode();
        var bag = InventoryComponent.getCombined(ref.getStore(), ref, InventoryComponent.STORAGE_HOTBAR_BACKPACK);
        var saved = new SimpleItemContainer(bag.getCapacity());
        Containers.copy(bag, saved);
        bag.clear();
        visitor.stand(x + 8.5, y + 1, z + 14.5);
        var pos = new Vector3i(x + 10, y + 1, z + PAIR);
        click(visitor, PAIR, "Mirror");
        test.expect(mirror.total() == 8 && mirror.dimensions().equals("4 × 1 × 2")
                && mirror.materials().stream().allMatch(m -> m.needed() == 4),
            "a cross accounts for all four quadrants of a rectangular drawing");
        var note = ControlNotes.copy(world, pos, new ItemStack(WorkshopKit.CLIPBOARD));
        click(visitor, PAIR, "Mirror");
        test.expect(mirror.total() == 8 && mirror.dimensions().equals("4 × 1 × 4")
                && reload(mirror).transform().contains("Spin") && note != null
                && ControlNotes.paste(world, pos, save(note)) && mirror.transform().contains("Cross"),
            "quarter turns share a square pivot and clipboard settings restore both planes");
        click(visitor, PAIR, "Link");
        var source = new Vector3i(x + 12, y + 2, z + PAIR + 1);
        bag.setItemStackForSlot((short) 0, new ItemStack(STAIR, 4), false);
        test.expect(LiveMirror.linked(world, visitor.ref(), mirror, false)
                && BuilderEdits.place(world, visitor.ref(), source, RotationTuple.NONE, bag, (short) 0, true, () -> true),
            "the visitor pays for the source stair through the ordinary placement event");
        test.later(4, () -> {
            test.expect(is(12, 2, PAIR + 1, STAIR) && is(10, 2, PAIR + 1, STAIR)
                    && is(12, 2, PAIR - 1, STAIR) && is(10, 2, PAIR - 1, STAIR) && bag.isEmpty()
                    && Blocks.rotate(Blocks.rotation(world, x + 12, y + 2, z + PAIR - 1), 0, 0, 1).z == -1,
                "a live build reflects three paid copies including the facing of a stair");
            click(visitor, PAIR, "Diagonal");
            var corner = new Vector3i(x + 13, y + 2, z + PAIR);
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 2), false);
            test.expect(LiveMirror.linked(world, visitor.ref(), mirror, true)
                    && BuilderEdits.place(world, visitor.ref(), corner, RotationTuple.NONE, bag, (short) 0, true, () -> true),
                "a different link applies diagonal planes to new placements");
        });
        test.later(8, () -> {
            var left = bag.getItemStack((short) 0);
            test.expect(ItemStack.isEmpty(left) && is(11, 2, PAIR + 2, STONE) && !is(11, 2, PAIR - 2, STONE),
                "an incomplete set buys just the first reflection");
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 4), false);
            var corner = new Vector3i(x + 13, y + 3, z + PAIR);
            test.expect(BuilderEdits.place(world, visitor.ref(), corner, RotationTuple.NONE, bag, (short) 0, true, () -> true),
                "place above the first corner with enough supplies");
        });
        test.later(12, () -> {
            test.expect(is(11, 3, PAIR + 2, STONE) && is(11, 3, PAIR - 2, STONE)
                    && is(9, 3, PAIR, STONE) && bag.isEmpty(), "diagonal planes exchange X and Z and charge only distinct cells");
            test.place(x + 10, y + 2, z + PAIR - 2, PLANK, UP);
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 4), false);
            var blocked = new Vector3i(x + 13, y + 2, z + PAIR + 1);
            test.expect(BuilderEdits.place(world, visitor.ref(), blocked, RotationTuple.NONE, bag, (short) 0, true, () -> true),
                "place a stone with one of its later reflections obstructed");
        });
        test.later(16, () -> {
            test.expect(new ItemStack(STONE, 1).equals(bag.getItemStack((short) 0))
                    && is(10, 2, PAIR - 2, PLANK) && is(12, 2, PAIR + 2, STONE) && is(9, 2, PAIR - 1, STONE),
                "charge for the two clear positions and preserve a blocked reflection");
            Player.setGameMode(ref, GameMode.Creative, ref.getStore());
            visitor.stand(x + 10.5, y + 48, z + PAIR + 1.5);
            bag.setItemStackForSlot((short) 0, new ItemStack(STONE, 2), false);
            for (int dy : new int[]{50, 52}) {
                var high = new Vector3i(x + 13, y + dy, z + PAIR);
                test.expect(BuilderEdits.place(world, visitor.ref(), high, RotationTuple.NONE, bag, (short) 0, true, () -> true),
                    "place high above a centred mirror at " + dy);
            }
        });
        test.later(21, () -> {
            test.expect(is(11, 50, PAIR + 2, STONE) && is(11, 50, PAIR - 2, STONE) && is(9, 50, PAIR, STONE)
                    && new ItemStack(STONE, 2).equals(bag.getItemStack((short) 0)),
                "creative grip placements and copies within fifty blocks leave the original stock intact");
            test.expect(!is(11, 52, PAIR + 2, STONE) && !is(11, 52, PAIR - 2, STONE) && !is(9, 52, PAIR, STONE),
                "the mirror stops outside its fifty-block radius");
            for (int dy : new int[]{50, 52}) for (int dx = -2; dx <= 2; dx += 2) for (int dz = -2; dz <= 2; dz += 2) {
                if (Math.abs(dx) + Math.abs(dz) == 2) Blocks.place(world, x + 11 + dx, y + dy, z + PAIR + dz, "air", UP);
            }
            visitor.stand(x + 8.5, y + 1, z + 14.5);
            Player.setGameMode(ref, mode, ref.getStore());
            click(visitor, PAIR, "Rotate");
        });
        test.later(25, () -> {
            test.expect(!LiveMirror.linked(world, visitor.ref(), mirror, true), "a transform change ends live placement");
            new CompassTests(test, world, x + 5, y + 7, z + 7).run(visitor, bag, () -> {
                Containers.copy(saved, bag);
                then.run();
            });
        });
    }
}
