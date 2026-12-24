package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.FXRenderMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.ParticleRotationInfluence;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSpawner;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.freight.CraftOrder;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.tutorial.BookRecipe;
import com.hytaleinfinite.kinetic.tutorial.FieldGuide;
import com.hytaleinfinite.kinetic.tutorial.RecipeIndex;
import com.hytaleinfinite.kinetic.tutorial.GuideBook;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.joml.Vector3d;

/** Real page packets, item grids and a bookmark on the actual held stack. */
record FieldGuideTests(SelfTest test, World world, int x, int y, int z) {
    private static final String BACKDROP = "Kinetic_Guide_Backdrop";
    private static final String SHAFT = "Kinetic_Shaft";
    private static final String MARK = "KineticFieldPage";

    int schedule() {
        test.step(1, this::catalogue);
        test.step(2, () -> {
            for (int i = 2; i <= 5; i++) test.place(x + 10, y + i, z + 12, SHAFT, Direction.EAST);
            test.place(x + 9, y + 3, z + 12, "Kinetic_Creative_Motor", Direction.EAST);
        });
        return 5;
    }

    private void recipes() {
        var book = RecipeIndex.read("en-US");
        var entries = book.entries();
        for (String product : List.of("Signals_Button", "Bench_Furnace", "Tool_Pickaxe_Cobalt")) {
            test.expect(entries.stream().anyMatch(row -> row.group() == BookRecipe.Group.BENCH
                && row.station().equals("Bench_WorkBench")
                && (!product.equals("Tool_Pickaxe_Cobalt") || row.note().contains("tier 2"))
                && row.outputs().stream().anyMatch(item -> product.equals(item.key()))),
                "keep the native Workbench recipe and its tier alongside wall recipes for " + product);
        }
        var missing = EnumSet.allOf(BookRecipe.Group.class);
        missing.remove(BookRecipe.Group.ALL);
        var invalid = new HashSet<String>();
        int total = 0;
        for (var row : entries) {
            missing.remove(row.group());
            if (row.inputs().isEmpty() || row.outputs().isEmpty() || row.layout().size() > 9
                    || row.layout().stream().anyMatch(line -> line.size() > 9)
                    || GuideBook.lines(row.note()).size() > 3
                    || Item.getAssetMap().getAsset(row.station()) == null) invalid.add(row.id());
            for (var list : List.of(row.inputs(), row.outputs())) {
                for (var part : list) {
                    total++;
                    if (part.quantity() <= 0 || part.name().isBlank() || part.chance() <= 0 || part.chance() > 1
                            || !part.icon().isEmpty() && Item.getAssetMap().getAsset(part.icon()) == null) {
                        invalid.add(row.id() + " · " + part.key());
                    }
                }
            }
        }
        test.expect(entries.size() > 1000 && invalid.isEmpty() && missing.isEmpty(),
            "loaded " + entries.size() + " recipes, " + total + " parts, missing " + missing + ", invalid "
                + invalid.stream().sorted().limit(10).toList() + " (" + invalid.size() + ")");
        test.expect(entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.MIX && r.note().contains("Heated Burner"))
                && entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.MIX && r.inputs().stream().anyMatch(BookRecipe.Part::liquid))
                && entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.COMPACT && r.outputs().stream().anyMatch(BookRecipe.Part::liquid)),
            "the index carries heat and loose liquid requirements and products");
        test.expect(entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.SERIES && r.note().startsWith("Step 03"))
                && entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.SAW
                    && r.matches(BookRecipe.Match.PRODUCT, "Wood_Blackwood_Planks", new String[0])),
            "sequenced steps and saw stock are indexed by their real products");
        test.expect(entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.WALL && r.layout().size() == 2
            && r.layout().getFirst().getFirst().alternatives() != null
            && r.layout().get(1).get(1).quantity() == 0 && r.outputs().getFirst().quantity() == 2
            && r.matches(BookRecipe.Match.PRODUCT, "Kinetic_Wooden_Bracket", new String[0])),
            "a wall recipe from a pack shows its corner, plank alternatives and two brackets");
        test.expect(entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.WALL && r.layout().size() == 9
            && r.layout().get(8).size() == 9 && r.layout().get(8).get(8).quantity() == 1
            && r.note().contains("exact orientation")), "the guide includes the ninth row and column of a fixed wall pattern");
        test.expect(entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.WALL && r.layout().size() == 5)
                && entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.WALL
                    && r.matches(BookRecipe.Match.USE, "Wood_Hardwood_Planks", new String[0])),
            "crafting shapes include full walls and ingredient alternatives");
        test.expect(entries.stream().anyMatch(r -> r.group() == BookRecipe.Group.SAW
                    && book.matches(r, BookRecipe.Match.PRODUCT, "#Wood_Planks", new String[0])),
            "following a wood resource finds recipes for actual planks");
        var timber = entries.stream().filter(r -> r.group() == BookRecipe.Group.WALL
            && r.inputs().stream().anyMatch(p -> "#Wood_Planks".equals(p.key()))).findFirst().orElseThrow();
        var slots = new com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer((short) 9);
        var stocked = List.of(new Freight.Offer(new ItemStack("Wood_Blackwood_Planks"), 20));
        var automatic = CraftOrder.draft(timber, slots);
        var paper = new ItemStack(ShoppingListUse.ITEM);
        var selected = automatic == null ? null : CraftOrder.read(automatic.write(paper, false));
        test.expect(selected != null && selected.stocked(stocked).unit().stream()
                .anyMatch(p -> p.getItemId().equals("Wood_Blackwood_Planks")),
            "a written family can select stocked planks without a sample");
        slots.setItemStackForSlot((short) 0, new ItemStack("Wood_Hardwood_Planks"), false);
        var manual = CraftOrder.draft(timber, slots);
        test.expect(manual != null && manual.stocked(stocked).unit().stream()
                .anyMatch(p -> p.getItemId().equals("Wood_Hardwood_Planks")),
            "a hotbar choice pins the requested wood even if other wood is stocked");
        var stone = entries.stream().filter(r -> r.group() == BookRecipe.Group.BUILD).toList();
        test.expect(stone.size() == 266 && stone.stream().allMatch(r -> !r.inputs().getFirst().icon().isEmpty()
                && r.matches(BookRecipe.Match.USE, r.inputs().getFirst().icon(), new String[0]))
                && stone.stream().anyMatch(r -> r.matches(BookRecipe.Match.PRODUCT, "Kinetic_Masonry_Stone_Brick_Half", new String[0])
                    && r.outputs().getFirst().quantity() == 2 && r.matches(BookRecipe.Match.USE, "Rock_Stone", new String[0])),
            "all 266 building cuts accept the pictured stone, including two slabs from one rock · " + stone.size());
        var surfaces = entries.stream().filter(r -> r.group() == BookRecipe.Group.SURFACE).toList();
        test.expect(surfaces.size() == 90 && surfaces.stream().anyMatch(r -> r.inputs().stream()
                .anyMatch(p -> p.liquid() && p.quantity() == 250)
                && r.matches(BookRecipe.Match.PRODUCT, "Kinetic_Copperwork_Dull_Shingle_Stairs", new String[0]))
                && surfaces.stream().anyMatch(r -> r.matches(BookRecipe.Match.USE, "Kinetic_Sealing_Wax", new String[0])
                    && r.matches(BookRecipe.Match.PRODUCT, "Kinetic_Copperwork_WaxedGreen_Tile_Half", new String[0])),
            "seal, polish or wet all copper finishes in the guide, keeping the piece's cut · " + surfaces.size());
        var ores = entries.stream().filter(r -> r.group() == BookRecipe.Group.MINE).toList();
        test.expect(ores.size() == 8 && ores.stream().allMatch(r -> r.outputs().size() == 2 &&
                r.outputs().getFirst().key().equals("Kinetic_Raw_Zinc") && r.outputs().getLast().key().startsWith("Rock_")),
            "the mining index shows raw zinc and a piece of the host rock for all eight seams · " + ores.size());
        var uncovered = new java.util.TreeSet<String>();
        for (var goal : com.hytaleinfinite.kinetic.journal.Milestones.ALL) for (var need : goal.needs())
            if (entries.stream().noneMatch(r -> r.outputs().stream().anyMatch(p -> need.item().equals(p.key()))))
                uncovered.add(need.item());
        test.expect(uncovered.isEmpty(), "every milestone item has a source in the guide · " + uncovered);
        test.expect(book == RecipeIndex.read("en-US"), "readers of the same language share the immutable catalogue");
    }

    private void topics(String key, String... parts) {
        for (var part : parts) {
            var lesson = GuideBook.topic(GuideBook.LESSONS, "Kinetic_" + part);
            test.expect(lesson != null && lesson.key().equals(key), "point at " + part + " for " + key);
        }
    }

    private void catalogue() {
        new MilestoneTests(test).catalogue();
        new GuideSceneTests(test).check();
        recipes();
        Item item = Item.getAssetMap().getAsset(FieldGuide.ITEM);
        test.expect(item != null && FieldGuide.ITEM.equals(item.getId()) && item.getMaxStack() == 1
            && item.getModel() != null && item.getInteractions().containsKey(InteractionType.Secondary)
            && item.getInteractions().containsKey(InteractionType.Primary),
            "field guide has its own model, one bookmark per copy and a read action");
        var keys = new HashSet<String>();
        var scenes = EnumSet.noneOf(GuideBook.Scene.class);
        var problems = new HashSet<String>();
        for (var page : GuideBook.LESSONS) {
            scenes.add(page.scene());
            if (!keys.add(page.key()) || page.steps().size() != 3 || !page.available()
                    || GuideBook.lines(page.tip()).size() > 3) problems.add(page.key());
            for (var step : page.steps()) {
                if (step.text().isBlank() || GuideBook.lines(step.text()).size() > 5
                        || !page.matches(GuideBook.search(step.item()))) problems.add(page.key());
            }
        }
        test.expect(keys.size() >= 67 && problems.isEmpty() && scenes.equals(EnumSet.allOf(GuideBook.Scene.class)),
            "field guide has distinct, illustrated and searchable lessons with readable steps on every scene " + problems);
        var query = GuideBook.search("  ShAfT / GANTRY ");
        test.expect(GuideBook.LESSONS.stream().anyMatch(p -> p.key().equals("gantry") && p.matches(query))
                && !GuideBook.LESSONS.getFirst().matches(query)
                && String.join("", GuideBook.search("a".repeat(200))).length() == 48,
            "field guide accepts words out of order and bounds search input");
        topics("batches", "Filtered_Funnel");
        topics("deposit", "Item_Hatch");
        topics("pinning", "Crafting_Plan");
        topics("shelves", "Drafting_Table");
        topics("fittings", "Fluid_Pipe", "Glass_Fluid_Pipe", "Encased_Fluid_Pipe");
        topics("outlets", "Basin_Sponge", "Soaked_Sponge");
        topics("screens", "Mist_Screen", "Ember_Screen", "Kiln_Screen");
        topics("haunting", "Ember_Cage", "Veil_Brazier", "Veil_Bell");
        topics("junctions", "Curved_Rail", "Switch_Rail", "Crossing_Rail");
        topics("grades", "Ramp_Rail", "Powered_Rail", "Controller_Rail");
        topics("lineside", "Station_Post", "Signal_Post", "Detector_Post");
        topics("wagon", "Rail_Stop");
        topics("cart", "Cart_Assembler");
        topics("sections", "Rail_Signal");
        for (String gauge : List.of("Standard_", "Wide_")) {
            topics("freeform", gauge + "Rail");
            topics("junctions", gauge + "Curved_Rail", gauge + "Switch_Rail", gauge + "Crossing_Rail");
            topics("grades", gauge + "Ramp_Rail", gauge + "Powered_Rail", gauge + "Controller_Rail");
            topics("sections", gauge + "Rail_Signal");
            topics("wagon", gauge + "Rail_Stop");
            topics("cart", gauge + "Cart_Assembler");
            topics("bogies", gauge + "Train_Bogie", gauge + "Long_Bogie");
            topics("freighteye", gauge + "Detector_Rail");
        }
        topics("bogies", "Train_Casing", "Train_Bogie");
        topics("trainkits", "Unfinished_Train_Casing");
        topics("carttypes", "Workshop_Cart", "Chest_Cart", "Furnace_Cart");
        topics("freighteye", "Detector_Rail");
        topics("roofing", "Elevator_Post", "Elevator_Girder", "Elevator_Anchor");
        topics("landings", "Elevator_Contact", "Elevator_Indicator", "Elevator_Gate");
        topics("gripping", "Adhesive_Block", "Sticker", "Contact");
        topics("memory", "Powered_Latch", "Toggle_Latch", "Pulse_Extender");
        topics("operator", "Control_Stand");
        topics("readouts", "Analog_Lever", "Number_Tube", "Workshop_Sign");
        topics("alarms", "Clock", "Surprise_Clock");
        topics("sprocket", "Adjustable_Chain_Drive");
        topics("drivebench", "Creative_Motor", "Flywheel", "Dynamo");
        topics("supplies", "Creative_Supply_Crate", "Creative_Fluid_Tank");
        topics("harvesting", "Harvester", "Tree_Dressing");
        topics("stalls", "Market_Cloth", "Packing_Bale");
        topics("supports", "Wooden_Bracket", "Metal_Bracket", "Riveted_Brace");
        topics("inspection", "Belt_Side_Table", "Inspection_Arch", "Workshop_Rack");
        topics("music", "Music_Box", "Sunrise_Cylinder", "Jungle_Cylinder", "Temple_Cylinder");
        for (String trim : List.of("Riveted_", "Steel_", "Gilt_", "Porcelain_", "Lacquer_", "Verdigris_")) {
            topics("access", trim + "Ladder", trim + "Scaffold", trim + "Bars");
            topics("supports", trim + "Brace");
            topics("wrench", trim + "Casing");
            topics("platforms", trim + "Pillar", trim + "Girder", trim + "Slab", trim + "Stairs");
            topics("edges", trim + "Grate", trim + "Walkway", trim + "Railing", trim + "Corner_Rail");
            topics("shutters", trim + "Service_Shutter", trim + "Floor_Hatch", trim + "Strip_Light");
            topics("infill", trim + "Window", trim + "Pane", trim + "Vent");
        }
        topics("drive_train", "Seat_Orange_Light", "Seat_White");
        topics("toolbox", "Toolbox_Orange", "Toolbox_Light_Gray");
        topics("wardrobe", "Outfit_Stand", "Stockkeeper_Cap", "Conductor_Cap");
        topics("parcelwear", "Cardboard_Helmet", "Cardboard_Chestpiece", "Cardboard_Gloves", "Cardboard_Boots", "Cardboard_Sword");
        topics("reinforced", "Capacity_Rune", "Adamantite_Diving_Helmet", "Adamantite_Backtank", "Adamantite_Diving_Boots", "Adamantite_Diving_Gloves");
        topics("produce", "Potato_Cannon", "Power_Rune", "Punch_Rune", "Recovery_Rune", "Looting_Rune");
        topics("dive", "Diving_Gloves");
        topics("honeycomb", "Honey_Block");
        topics("portions", "Sweet_Roll", "Glazed_Berries", "Builders_Tea");
        topics("hotcakes", "Ember_Base", "Ember_Cake");
        topics("flours", "Rice_Flour", "Potato_Starch", "Corn_Kernels");
        topics("pies", "Cornmeal", "Pie_Crust", "Raw_Apple_Pie", "Raw_Meat_Pie", "Raw_Pumpkin_Pie");
        topics("paperwork", "Paper_Pulp", "Paper");
        topics("wrapping", "Plate_Bronze", "Plate_Brass");
        topics("rugged", "Braced_Plate", "Half_Frame", "Braced_Frame", "Rugged_Frame");
        topics("tempering", "Molten_Blank", "Folded_Blank", "Tempered_Sheet");
        topics("circuits", "Plate_Copper", "Plate_Gold", "Traced_Plate", "Crystal_Board", "Control_Circuit");
        topics("precision", "Unfinished_Drive");
        topics("reading", "Field_Guide");
        topics("reflections", "Symmetry_Compass");
        topics("brushes", "Landscape_Staff");
        topics("restock", "Factory_Gauge");
        topics("vessel", "Fluid_Tank");
        var belt = GuideBook.topic(GuideBook.LESSONS, "Kinetic_Belt");
        test.expect(belt != null && "belt".equals(belt.key())
                && GuideBook.topic(List.of(), "Kinetic_Belt") == null
                && GuideBook.topic(GuideBook.LESSONS, "Rock_Stone") == null,
            "aim prioritizes the conveyor lesson and only opens topics in the installed book");
    }

    private static void search(PretendPlayer reader, String words) {
        var edit = new BsonDocument("Button", new BsonString("Search")).append("@Value", new BsonString(words));
        reader.ref().getPacketHandler().handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
    }

    void use(PretendPlayer reader, Runnable then) {
        var ref = reader.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        if (!test.expect(hotbar != null && head != null && !reader.hasPage(), "field guide reader is ready")) {
            then.run();
            return;
        }
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var oldRotation = new Rotation3f(head.getRotation());
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var bar = hotbar.getInventory();
        var original = bar.getItemStack(slot);
        short next = (short) ((slot + 1) % bar.getCapacity());
        var beside = bar.getItemStack(next);
        Runnable finish = () -> {
            if (reader.hasPage()) reader.dismiss();
            if (ItemStack.isEmpty(original)) bar.removeItemStackFromSlot(slot, false);
            else bar.setItemStackForSlot(slot, original, false);
            if (ItemStack.isEmpty(beside)) bar.removeItemStackFromSlot(next, false);
            else bar.setItemStackForSlot(next, beside, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            reader.stand(before.x, before.y, before.z);
            head.setRotation(oldRotation);
            then.run();
        };
        reader.keepUp(true);
        reader.stand(x + 5.5, y + 2, z + 16.5);
        head.setRotation(new Rotation3f());
        if (active < 0) hotbar.setActiveSlot((byte) slot, ref, store);
        bar.setItemStackForSlot(slot, new ItemStack(SHAFT), false);
        test.expect(!FieldGuide.open(world, reader.ref()), "field guide requires its book in the active slot");
        var book = new ItemStack(FieldGuide.ITEM).withMetadata("Edition", Codec.INTEGER, 73);
        bar.setItemStackForSlot(slot, book, false);
        if (!test.expect(FieldGuide.open(world, reader.ref()), "read a field guide from the hotbar")) {
            finish.run();
            return;
        }
        int[] model = {-1}, backdrop = {-1};
        var sheet = new com.hypixel.hytale.protocol.Position[1];
        float[] width = new float[1];
        var pose = new com.hypixel.hytale.protocol.Position[1];
        sequence(0, () -> {
            test.expect(reader.text("Lesson").equals("Your first drive") && reader.seen().contains("#SceneDRIVE")
                && reader.seen().contains("#Veil1") && reader.slots("Image0").equals(List.of("1 " + SHAFT))
                && !FieldGuide.open(world, reader.ref()), "field guide opens one private illustrated first lesson");
            test.expect(reader.seen().contains("#GuideShort") != reader.seen().contains("#GuideHeading")
                    && reader.seen().contains("#GuideShort") == reader.seen().contains("#Goals")
                    && !reader.seen().contains("#ModelShade"), "one book heading fits beside the active buttons");
            test.expect(reader.seen().contains("#ModelOpen"), "the first drive offers a private 3D demonstration");
            reader.click("ModelOpen");
        }, () -> {
            model[0] = projected(reader, SHAFT);
            pose[0] = reader.position(model[0]);
            backdrop[0] = projected(reader, BACKDROP);
            sheet[0] = reader.position(backdrop[0]);
            var screen = reader.actor(backdrop[0]);
            var sprite = ParticleSpawner.getAssetMap().getAsset(BACKDROP).toPacket();
            var system = ParticleSystem.getAssetMap().getAsset(BACKDROP).toPacket();
            var look = new Vector3d(head.getDirection()).normalize();
            test.expect(screen != null && reader.model(backdrop[0]) == null && screen.model.particles.length == 1
                    && screen.model.particles[0].clearParticlesOnRemove && !screen.model.particles[0].detachedFromModel
                    && BACKDROP.equals(screen.model.particles[0].systemId)
                    && screen.model.particles[0].scale > 3 * reader.model(model[0]).entityScale
                    && sheet[0] != null && pose[0] != null
                    && new Vector3d(sheet[0].x - pose[0].x, sheet[0].y - pose[0].y, sheet[0].z - pose[0].z).dot(look) > .1,
                "one private tint follows the reader behind the shaft");
            test.expect(system.isImportant && system.spawners.length == 1 && BACKDROP.equals(system.spawners[0].spawnerId)
                    && sprite.renderMode == FXRenderMode.BlendLinear && sprite.maxConcurrentParticles == 1
                    && sprite.particleRotationInfluence == ParticleRotationInfluence.Billboard
                    && sprite.particle.initialAnimationFrame.opacity == .2f && sprite.particle.cameraNearFadeStartDistance < .4f,
                "the guide blends one stationary layer at 20% opacity even near a wall");
            test.expect(reader.seen().contains("#ModelPanel") && !reader.seen().contains("#BookPaper")
                    && !reader.seen().contains("#LessonPanel") && !reader.seen().contains("#BookShade")
                    && !reader.seen().contains("#ModelShade") && !reader.seen().contains("#GuideHeading") && !reader.seen().contains("#GuideShort")
                    && reader.text("ModelStep").startsWith("STEP 1") && model[0] >= 0 && pose[0] != null,
                "3D mode sends only the reader a model without a world entity · " + model[0]);
            width[0] = reader.model(model[0]) == null ? 0 : reader.model(model[0]).entityScale;
            test.expect(width[0] > 0 && width[0] < 1 && reader.item(model[0]) == null,
                "a shaft uses the real centred block model at tabletop scale");
            reader.click("ModelPlay");
        }, () -> {
            pose[0] = reader.position(model[0]);
            reader.click("Save");
        }, () -> {
            test.expect(reader.text("ModelPlayLabel").equals("Play") && pose[0] == reader.position(model[0])
                    && bar.getItemStack(slot).getFromMetadataOrNull(MARK, Codec.STRING) == null,
                "a paused model stays put and hidden controls cannot save");
            reader.click("ModelFrame");
        }, () -> {
            test.expect(pose[0] != reader.position(model[0]) && reader.text("ModelPlayLabel").equals("Play"),
                "single stepping updates a private transform and remains paused");
            pose[0] = reader.position(model[0]);
            reader.click("ModelRight");
        }, () -> {
            test.expect(pose[0] != reader.position(model[0]), "orbit the shaft in place while paused");
            reader.click("ModelZoom");
        }, () -> {
            test.expect(reader.text("ModelZoomLabel").contains("130%") && reader.model(model[0]) != null
                    && Math.abs(width[0] * 1.3 - reader.model(model[0]).entityScale) < .0001, "inspect a larger model");
            reader.click("ModelTilt");
        }, () -> {
            test.expect(reader.text("ModelTiltLabel").contains("45"), "tilt down to inspect the top");
            test.expect(backdrop[0] >= 0 && projected(reader, BACKDROP) == backdrop[0] && sheet[0] == reader.position(backdrop[0]),
                "the backdrop stays still as the build turns, zooms and tilts");
            reader.click("ModelSpeed");
        }, () -> {
            test.expect(reader.text("ModelSpeedLabel").startsWith("½"), "half-speed playback is selectable");
            reader.click("ModelNext");
        }, () -> {
            test.expect(reader.text("ModelStep").startsWith("STEP 2") && projected(reader, "Kinetic_Speed_Gauge") >= 0,
                "adding a gauge to the shaft sends the new part");
            reader.click("ModelHome");
        }, () -> {
            test.expect(reader.text("ModelPlayLabel").equals("Pause") && reader.text("ModelZoomLabel").contains("100%")
                    && reader.text("ModelStep").startsWith("STEP 2"), "reset restores camera and time within a step");
            reader.click("ModelBack");
        }, () -> {
            test.expect(projected(reader, "Kinetic_Speed_Gauge") < 0 && projected(reader, SHAFT) == model[0],
                "a backward step removes only the gauge and keeps the shaft");
            reader.click("ModelBook");
        }, () -> {
            test.expect(reader.model(model[0]) == null && reader.item(model[0]) == null && reader.position(model[0]) == null
                    && reader.seen().contains("#BookPaper") && reader.seen().contains("#LessonPanel")
                    && reader.position(backdrop[0]) == null && reader.actor(backdrop[0]) == null && reader.seen().contains("#BookShade"),
                "returning to the book removes all its private models");
            reader.click("ModelOpen");
        }, () -> {
            model[0] = projected(reader, SHAFT);
            backdrop[0] = projected(reader, BACKDROP);
            reader.dismiss();
        }, () -> {
            test.expect(model[0] >= 0 && reader.model(model[0]) == null && reader.item(model[0]) == null && !reader.hasPage()
                    && backdrop[0] >= 0 && reader.actor(backdrop[0]) == null && FieldGuide.open(world, reader.ref()),
                "Escape dismisses the backdrop and projection and releases the reader");
        }, () -> {
            reader.click("ModelOpen");
        }, () -> {
            model[0] = projected(reader, SHAFT);
            backdrop[0] = projected(reader, BACKDROP);
            bar.setItemStackForSlot(slot, new ItemStack(SHAFT), false);
            reader.click("ModelNext");
        }, () -> {
            test.expect(model[0] >= 0 && reader.model(model[0]) == null && reader.item(model[0]) == null && !reader.hasPage()
                    && backdrop[0] >= 0 && reader.actor(backdrop[0]) == null,
                "putting the guide away rejects the click and removes the projection");
            bar.setItemStackForSlot(slot, book, false);
            test.expect(FieldGuide.open(world, reader.ref()), "open the illustrated book again");
        }, () -> {
            reader.click("Next");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 2") && !reader.seen().contains("#Veil1")
                && reader.seen().contains("#Veil2"), "next reveals just the second part of the machine");
            search(reader, "light gray toolbox");
        }, () -> {
            test.expect(reader.text("RowName0").equals("Keep supplies close"), "look up a dyed toolbox by its name");
            search(reader, "GILT Strip Light");
        }, () -> {
            test.expect(reader.text("RowName0").equals("Signal fittings"), "prefer the working lesson for a light finish");
            search(reader, "gantry SHAFT");
            reader.click("Read0");
        }, () -> {
            test.expect(reader.text("RowName0").equals("Build a moving workshop")
                && reader.text("Lesson").equals("Your first drive"), "a search cannot activate a stale result row");
            reader.click("Read0");
        }, () -> {
            test.expect(reader.seen().contains("#SceneTRAVEL") && !reader.seen().contains("#SceneDRIVE")
                && reader.text("Lesson").equals("Build a moving workshop"), "reading a result changes the animated scene");
            reader.click("Choose2");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 3") && !reader.seen().contains("#Veil2")
                && reader.slots("Image2").equals(List.of("1 Kinetic_Mobile_Drill")), "selecting a part reveals the full assembly");
            reader.click("Save");
        }, () -> {
            var marked = bar.getItemStack(slot);
            test.expect(reader.text("MarkText").equals("Saved") && "gantry/2".equals(marked.getFromMetadataOrNull(MARK, Codec.STRING))
                && Integer.valueOf(73).equals(marked.getFromMetadataOrNull("Edition", Codec.INTEGER))
                && book.getFromMetadataOrNull(MARK, Codec.STRING) == null, "bookmark stays on that copy and preserves metadata");
            reader.click("Close");
        }, () -> {
            test.expect(!reader.hasPage() && FieldGuide.open(world, reader.ref()), "reopen the bookmarked copy");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 3") && reader.seen().contains("#SceneTRAVEL"),
                "reopen at the saved step");
            reader.click("Play");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 1") && reader.text("PlayText").equals("Pause"),
                "replay restarts a completed demonstration");
            reader.click("Resume");
        }, () -> {
            test.expect(reader.text("Stage").startsWith("STEP 3") && reader.text("PlayText").equals("Replay"),
                "return to bookmark stops playback");
            reader.click("Close");
        }, () -> {
            reader.stand(x + 10.5, y + 2, z + 16.5);
            head.setRotation(new Rotation3f());
            test.expect(FieldGuide.open(world, reader.ref()), "open the guide while looking at a shaft");
        }, () -> {
            test.expect(reader.text("Lesson").equals("Your first drive") && reader.text("Stage").startsWith("STEP 1")
                && reader.text("Ribbon").contains("moving workshop"), "aim chooses a matching lesson without losing the bookmark");
            reader.click("Recipes");
        }, () -> {
            test.expect(reader.seen().contains("#RecipePanel") && !reader.seen().contains("#LessonPanel")
                    && reader.text("FocusName").contains("Shaft"),
                "the selected step opens the shaft recipe directly · " + reader.text("FocusName"));
            reader.click("Unfocus");
        }, () -> {
            reader.type("RecipeSearch", "KINETIC crushing ore ADAMANTITE");
            reader.click("ResultPick5");
        }, () -> {
            test.expect(reader.text("RecipeGroup").startsWith("Crushing") && reader.text("Give1Qty").contains("75%")
                    && reader.slots("Give1Icon").equals(List.of("1 Kinetic_Crushed_Adamantite"))
                    && reader.text("Give0Qty").equals("1×") && reader.seen().contains("#Chosen0"),
                "search turns up separate guaranteed and chance products and ignores stale input · " + reader.text("RecipeGroup"));
            reader.click("Give0Trace");
        }, () -> {
            test.expect(reader.seen().contains("#RecipeFocus") && reader.text("MatchLabel").equals("Uses"),
                "a product opens its exact uses across processes");
            reader.click("History");
        }, () -> {
            test.expect(reader.text("RecipeGroup").startsWith("Crushing") && !reader.seen().contains("#RecipeFocus"),
                "return restores the searched row and its process");
            reader.click("Take0Trace");
        }, () -> {
            test.expect(reader.text("MatchLabel").equals("Makes") && reader.text("FocusName").contains("Adamantite"),
                "an ingredient opens sources for that exact item");
            reader.click("History");
        }, () -> reader.type("RecipeSearch", "kinetic liquid mixing bucket"), () -> {
            test.expect(reader.text("Take1Qty").equals("1,000 mB") && reader.text("MachineName").contains("Mixer"),
                "a loose bucket of water shows the fluid amount without charging a canister · " + reader.text("Take1Qty"));
            reader.type("RecipeSearch", "splicer strange matter");
        }, () -> {
            var note = reader.text("RecipeNote0") + " " + reader.text("RecipeNote1") + " " + reader.text("RecipeNote2");
            test.expect(reader.text("RecipeGroup").startsWith("Workbench") && reader.text("Take2Name").startsWith("Strange Matter")
                && note.contains("Strange Matter Canister") && reader.slots("Give1Icon").equals(List.of("1 " + FluidContainers.EMPTY)),
                "the visible Splicer recipe names the hand ingredient and returned shell · " + note);
            bar.setItemStackForSlot(next, new ItemStack(ShoppingListUse.ITEM), false);
            reader.click("RecipeList");
        }, () -> {
            var order = CraftOrder.read(bar.getItemStack(next));
            test.expect(order != null && order.lines().contains(FluidContainers.fill(new ItemStack(FluidContainers.EMPTY), "StrangeMatter")),
                "the guide writes the labelled Strange Matter canister to the adjacent Shopping List");
            reader.type("RecipeSearch", "mechanical crafting crushing wheel");
        }, () -> {
            test.expect(reader.seen().contains("#Pattern") && !reader.seen().contains("#ProcessDiagram")
                    && reader.text("Dimensions").contains("5 × 5") && reader.slots("CellIcon1").equals(List.of("1 Rock_Stone_Cobble"))
                    && reader.slots("CellIcon12").equals(List.of("")) && reader.text("PatternAmount").equals("2×"),
                "a five by five crafter layout shows ingredients, covers and true yield · " + reader.text("RecipeTitle"));
            bar.setItemStackForSlot(next, new ItemStack(ShoppingListUse.ITEM), false);
            reader.click("RecipeList");
        }, () -> {
            var order = ShoppingListUse.read(bar.getItemStack(next));
            test.expect(order != null && order.size() == 3 && order.containsAll(List.of(
                new ItemStack("Rock_Stone_Cobble", 8), new ItemStack("Ingredient_Bar_Bronze", 4), new ItemStack(SHAFT, 2)))
                && reader.text("RecipeNote0").startsWith("Listed one craft"),
                "copy exact merged ingredients for one five-by-five craft to a blank shopping list");
            var craft = CraftOrder.read(bar.getItemStack(next));
            var doubled = craft == null ? null : craft.times(2).write(new ItemStack(ShoppingListUse.ITEM), true);
            test.expect(craft != null && craft.count() == 1 && craft.unit().equals(order) && doubled != null
                && CraftOrder.read(doubled).count() == 2 && ShoppingListUse.partial(doubled)
                && ShoppingListUse.read(doubled).contains(new ItemStack(SHAFT, 4))
                && CraftOrder.read(ShoppingListUse.write(doubled, order)) == null,
                "list metadata keeps whole crafts and clears on a plain rewrite");
            reader.click("RecipeList");
        }, () -> {
            test.expect(reader.text("RecipeNote0").startsWith("Put a blank")
                && ShoppingListUse.read(bar.getItemStack(next)).size() == 3,
                "a second copy action cannot overwrite a written order");
            reader.click("ThisMachine");
        }, () -> {
            test.expect(reader.text("FocusName").startsWith("Station") && reader.seen().contains("#Result5"),
                "station scope lists the whole family of patterns");
            reader.click("RecipesNext");
        }, () -> {
            test.expect(reader.text("RecipePage").startsWith("2 /"), "recipe pages advance six at a time");
            reader.click("History");
        }, () -> {
            reader.type("RecipeSearch", "impossible missing part search");
        }, () -> {
            test.expect(reader.seen().contains("#NoRecipes") && !reader.seen().contains("#Take0")
                    && !reader.seen().contains("#Pattern") && !reader.seen().contains("#ProcessDiagram"),
                "empty search removes stale result and input controls");
            reader.click("Lessons");
        }, () -> {
            test.expect(!reader.seen().contains("#RecipePanel") && reader.seen().contains("#LessonPanel")
                    && reader.text("Stage").startsWith("STEP 1") && reader.text("Lesson").equals("Your first drive"),
                "return to the same illustrated lesson and step");
            reader.click("Image0", 0, false);
            reader.click("Choose99");
        }, () -> {
            test.expect("gantry/2".equals(bar.getItemStack(slot).getFromMetadataOrNull(MARK, Codec.STRING))
                && reader.text("Stage").startsWith("STEP 1"), "illustrations and forged indices cannot change the book");
            test.expect(reader.seen().contains("#Goals"), "milestones are available from the lesson page");
            reader.click("Goals");
        }, () -> {
            test.expect(reader.seen().contains("#JournalPanel") && !reader.seen().contains("#LessonPanel")
                && !reader.seen().contains("#RecipePanel") && reader.text("GoalCount").endsWith("/ 102")
                && reader.text("GoalTitle").equals("Open the guide") && reader.text("GoalStatus").equals("Earned")
                && reader.text("GoalNeed0").startsWith("[+]"), "open the journal on this character's earned first goal");
            reader.click("ChapterNext");
        }, () -> {
            test.expect(reader.text("GoalChapter").startsWith("First turns") && reader.text("GoalsPage").endsWith("10 goals"),
                "chapter totals count matching goals");
            reader.click("GoalsNext");
        }, () -> {
            test.expect(reader.text("GoalsPage").startsWith("2 / 2") && reader.text("GoalTitle").equals("In motion")
                    && reader.text("GoalStatus").equals("Earned"), "chapter pagination includes the inspected drive");
            reader.click("GoalsFilter");
        }, () -> {
            test.expect(reader.text("GoalsMode").equals("Unfinished") && !reader.text("GoalStatus").equals("Earned"),
                "filter out completed work");
            reader.click("GoalsFilter");
        }, () -> {
            test.expect(reader.text("GoalsMode").equals("Earned") && reader.text("GoalStatus").equals("Earned")
                && !reader.seen().contains("#GoalNext"), "show only the earned milestones");
            reader.click("GoalsFilter");
        }, () -> reader.click("ChapterPrev"), () -> {
            reader.type("GoalSearch", "kinetic");
            reader.click("GoalPick4");
        }, () -> {
            test.expect(reader.text("GoalTitle").equals("Open the guide"), "ignore a result click during a milestone search");
            reader.type("GoalSearch", "32 rpm");
        }, () -> {
            test.expect(reader.text("GoalTitle").equals("Picking up speed") && reader.text("GoalPartLabel0").equals("16 / 32")
                && reader.text("GoalNeed0").contains("32+ RPM"), "the guide shows the best verified speed below a target");
            reader.click("GoalTrack");
        }, () -> {
            var selected = com.hytaleinfinite.kinetic.journal.MilestoneObjectives.selected(reader.ref());
            test.expect(reader.text("GoalTracking").equals("Untrack") && selected != null && selected.key().equals("quick")
                && MilestoneTests.progress(reader, selected) == 16,
                "Track opens a native objective at the previously measured speed");
            reader.click("GoalTrack");
        }, () -> {
            test.expect(reader.text("GoalTracking").equals("Track") && reader.text("GoalPartLabel0").equals("16 / 32")
                && com.hytaleinfinite.kinetic.journal.MilestoneObjectives.selected(reader.ref()) == null,
                "Untrack keeps all the journal evidence");
            reader.type("GoalSearch", "no matching milestone");
        }, () -> {
            test.expect(reader.seen().contains("#NoGoals") && !reader.seen().contains("#GoalDetail")
                && !reader.seen().contains("#GoalPart0"), "blank searches hide goal parts");
            reader.click("GoalTrace0");
        }, () -> {
            test.expect(!reader.seen().contains("#RecipePanel"), "a missing milestone cannot open a recipe");
            reader.type("GoalSearch", "working in rows");
        }, () -> {
            test.expect(reader.text("GoalTitle").equals("Working in rows") && reader.slots("GoalPartIcon0")
                .equals(List.of("1 Kinetic_Mechanical_Crafter")) && reader.text("GoalNeed0").contains("3 × ")
                && reader.text("GoalNeed1").contains("Place"), "distinguish amounts to carry from blocks to place");
            reader.click("GoalsMute");
        }, () -> {
            test.expect(reader.text("GoalsSound").equals("Unmute")
                    && com.hytaleinfinite.kinetic.journal.MilestoneTracker.journal(reader.ref()).quiet(),
                "muting workshop alerts is a personal choice");
            reader.click("GoalsMute");
        }, () -> {
            reader.click("GoalTrace0");
        }, () -> {
            test.expect(reader.seen().contains("#RecipePanel") && reader.text("RecipeReturn").equals("Goals")
                && reader.text("MatchLabel").equals("Makes") && reader.seen().contains("#Result0")
                && reader.text("FocusName").contains("Crafter"), "a requirement opens its exact crafting recipes");
            reader.click("Lessons");
        }, () -> {
            test.expect(reader.text("GoalTitle").equals("Working in rows") && reader.seen().contains("#JournalPanel"),
                "return from a recipe to the same filtered milestone");
            reader.click("GoalLesson");
        }, () -> {
            test.expect(reader.text("Lesson").equals("An automatic crafting grid") && reader.seen().contains("#LessonPanel")
                && reader.text("Ribbon").contains("moving workshop"), "open a milestone lesson without replacing the bookmark");
            reader.click("Goals");
        }, () -> reader.click("GoalBook"), () -> {
            test.expect(reader.text("Lesson").equals("An automatic crafting grid") && reader.seen().contains("#LessonPanel"),
                "the lessons button returns to the same topic");
            reader.click("Close");
        }, () -> {
            test.expect(FieldGuide.recipes(world, reader.ref()), "primary action opens directly into recipes");
        }, () -> {
            test.expect(reader.seen().contains("#RecipePanel") && reader.text("FocusName").contains("Shaft"),
                "aim selects the exact part on primary action");
            bar.setItemStackForSlot(slot, new ItemStack(SHAFT), false);
            reader.click("Save");
        }, () -> {
            test.expect(!reader.hasPage() && SHAFT.equals(bar.getItemStack(slot).getItemId())
                && bar.getItemStack(slot).getFromMetadataOrNull(MARK, Codec.STRING) == null,
                "replacing a held guide closes the page and rejects a stale save");
            new MilestoneTests(test).trial(world, reader, bar, slot, next,
                new org.joml.Vector3i(x + 8, y + 3, z + 13), finish);
        });
    }

    private int projected(PretendPlayer reader, String item) {
        return reader.displayNumbers(item).stream().filter(n -> world.getEntityStore().getRefFromNetworkId(n) == null)
            .findFirst().orElse(-1);
    }

    private void sequence(int index, Runnable... steps) {
        test.later(4, () -> {
            steps[index].run();
            if (index + 1 < steps.length) sequence(index + 1, steps);
        });
    }
}
