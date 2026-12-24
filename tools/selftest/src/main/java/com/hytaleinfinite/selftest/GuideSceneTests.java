package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.tutorial.GuideBook;
import com.hytaleinfinite.kinetic.tutorial.GuideIndex;
import com.hytaleinfinite.kinetic.tutorial.GuideScene;
import java.util.HashSet;
import java.util.List;
import org.bson.BsonDocument;
import org.joml.Quaterniond;
import org.joml.Vector3d;

record GuideSceneTests(SelfTest test) {
    void standalone() {
        new MilestoneTests(test).catalogue();
        var book = coverage();
        long core = GuideBook.LESSONS.stream().filter(l -> l.steps().stream()
            .allMatch(s -> s.item().startsWith("Kinetic_") || s.item().equals("Infinite_Wrench"))).count();
        test.expect(core >= 62 && book.size() == core && book.stream().allMatch(l -> GuideScene.supports(l.key())
                && l.steps().stream().allMatch(s -> s.item().startsWith("Kinetic_") || s.item().equals("Infinite_Wrench"))),
            "standalone lessons exclude only the absent Circuitry and Signals chapters · " + book.size());
        for (var lesson : book) for (int i = 0; i < 3; i++) sample(lesson, i);
    }

    private List<GuideBook.Lesson> coverage() {
        var index = GuideIndex.read("en-US");
        var book = index.lessons();
        test.expect(GuideIndex.read("en-US") == index && index.exact(GuideBook.search("")) == null
            && GuideBook.search("  ÉTUI  铜 ").length == 2, "index available lessons once and preserve translated names");
        var problems = new java.util.TreeSet<String>();
        var alarm = GuideBook.topic(book, "Kinetic_Surprise_Clock");
        test.expect(alarm != null && alarm.steps().getLast().text().contains("damage nearby blocks on this server"),
            "a fresh installation warns about terrain damage from a powered Fire Essence clock");
        int total = 0;
        for (var entry : Item.getAssetMap().getAssetMap().entrySet()) {
            String id = entry.getKey();
            Item item = entry.getValue();
            if (!id.startsWith("Kinetic_") || !id.equals(item.getId()) || item.isState()
                || item.getCategories() == null || item.getCategories().length == 0) continue;
            total++;
            var page = GuideBook.topic(book, id);
            String[] name = GuideBook.search(Format.name(item, "en-US"));
            if (page == null || !page.matches(GuideBook.search(id)) || !page.matches(name) || index.exact(name) != page) {
                problems.add(id);
            }
        }
        test.expect(total >= 848 && problems.isEmpty(), "all " + total + " visible Kinetic items have a working lesson"
            + " by ID and inventory name · " + problems.size() + " misses " + problems.stream().limit(10).toList());
        return book;
    }

    void configured() {
        var book = GuideIndex.read("en-US").lessons();
        var tips = new java.util.HashMap<String, String>();
        for (var page : book) {
            String text = page.tip();
            for (var step : page.steps()) text += " " + step.text();
            tips.put(page.key(), text);
        }
        test.expect(book.stream().allMatch(l -> GuideBook.lines(l.tip()).size() <= 3
                && l.steps().stream().allMatch(s -> GuideBook.lines(s.text()).size() <= 5)),
            "configured instructions stay inside the guide");
        test.expect(tips.get("wind").contains("12") && tips.get("wind").contains("22 RPM")
                && tips.get("wind").contains("per RPM · 4") && tips.get("chain").contains("27"),
            "show the configured sail requirements, RPM cap and chain load count");
        test.expect(tips.get("pump").endsWith("within 1 block.") && tips.get("post").contains("41 blocks")
                && tips.get("remote").contains("40 blocks") && tips.get("display").contains("4 blocks."),
            "the pump, delivery, radio and display ranges come from this world");
        test.expect(tips.get("carttypes").contains("4096 blocks") && tips.get("grades").contains("4 blocks."),
            "the fuel and controller distances reflect train settings");
        test.expect(tips.get("alarms").contains("leaves nearby blocks intact"),
            "the clock lesson distinguishes block protection from player damage");
        test.expect(tips.get("piston").contains("17 blocks."),
            "the piston lesson shows the configured pole limit");
        test.expect(tips.get("bond").contains("9 blocks.") && tips.get("rope").contains("82 blocks.")
                && tips.get("lift").contains("93 blocks below") && tips.get("carttypes").contains("15 blocks apart."),
            "the workshop guide uses actual chassis, rope, elevator and cart limits");
        test.expect(tips.get("wrench").contains("extension is off") && tips.get("zinc").contains("deposits are disabled"),
            "recommend hand placement and an alternate ore supply when features are disabled");
        test.expect(tips.get("precision").contains("single pass") && tips.get("precision").contains("always gives")
                && !tips.get("precision").contains("Unfinished"),
            "a guaranteed single pass needs no return loop");
        var tank = GuideBook.topic(book, "Kinetic_Fluid_Tank");
        test.expect(tips.get("vessel").contains("64000 mB") && tips.get("vessel").contains("single layer")
                && GuideScene.frame(tank, 0, 3).pieces().size() == 4 && tips.get("replenish").contains("Every boiler"),
            "the single-layer tank and server-wide water requirement have matching instructions and geometry");
    }

    void check() {
        coverage();
        var options = KineticSettings.CODEC.decode(BsonDocument.parse("""
            {"GuideFrameRate":-1,"GuideStepSeconds":200}
            """), new ExtraInfo());
        test.expect(options.guideFrameRate() == 0 && options.guideStepSeconds() == 45, "cap the lesson rate or disable the model");
        int count = 0;
        for (var lesson : GuideBook.LESSONS) {
            if (!GuideScene.supports(lesson.key())) continue;
            count++;
            for (int i = 0; i < 3; i++) sample(lesson, i);
            switch (lesson.key()) {
                case "batches" -> {
                    var one = GuideScene.frame(lesson, 2, .9).pieces();
                    var two = GuideScene.frame(lesson, 2, 2.75).pieces();
                    var sent = GuideScene.frame(lesson, 2, 4.5).pieces();
                    test.expect(one.stream().filter(p -> p.item().equals("Kinetic_Zinc_Bar")).count() == 1
                            && two.stream().filter(p -> p.item().equals("Kinetic_Zinc_Bar")).count() == 2
                            && sent.stream().noneMatch(p -> p.item().equals("Kinetic_Zinc_Bar")),
                        "the pair leaves the depot together after the second bar arrives");
                }
                case "deposit" -> {
                    var end = GuideScene.frame(lesson, 2, 3.8).pieces();
                    test.expect(end.stream().anyMatch(p -> p.item().equals("Infinite_Wrench"))
                            && end.stream().noneMatch(p -> p.item().equals("Kinetic_Zinc_Bar")),
                        "deposit the pack and keep the hotbar tool");
                }
                case "pinning" -> {
                    test.expect(GuideScene.frame(lesson, 1, 4).pieces().stream()
                            .filter(p -> p.item().equals("Kinetic_Riveted_Casing")).count() == 3
                            && GuideScene.frame(lesson, 2, 4).pieces().stream()
                            .filter(p -> p.item().equals("Kinetic_Riveted_Stairs")).count() == 4,
                        "the plan illustrates one batch of four stairs from three casings");
                }
                case "shelves" -> {
                    test.expect(GuideScene.frame(lesson, 1, 4).pieces().stream()
                            .filter(p -> p.item().equals("Kinetic_Blueprint")).count() == 2
                            && GuideScene.frame(lesson, 2, 4.5).pieces().getLast().center().x == 1.5,
                        "export keeps the drawing and import brings a scroll to the printer");
                }
                case "outlets" -> {
                    var end = GuideScene.frame(lesson, 2, 4).pieces();
                    test.expect(GuideScene.frame(lesson, 0, 4.5).pieces().getLast().center().y < 0
                            && end.stream().anyMatch(p -> p.item().equals("Kinetic_Zinc_Bar"))
                            && end.getLast().item().equals("Kinetic_Soaked_Sponge"),
                        "a working outlet drops one block and a soaked sponge leaves solid items");
                }
                case "fittings" -> {
                    var before = GuideScene.frame(lesson, 2, .5).pieces();
                    var after = GuideScene.frame(lesson, 2, 3).pieces();
                    test.expect(before.stream().anyMatch(p -> p.state().equals("Pipe50"))
                            && after.stream().anyMatch(p -> p.state().equals("Pipe48")),
                        "closing the upper pipe leaves the two horizontal sockets");
                }
                case "screens" -> {
                    test.expect(GuideScene.frame(lesson, 0, 4).pieces().getLast().item().equals("Ingredient_Dough")
                            && GuideScene.frame(lesson, 1, 4).pieces().getLast().item().equals("Kinetic_Grain_Roll")
                            && GuideScene.frame(lesson, 2, 4).pieces().getLast().item().equals("Kinetic_Zinc_Bar"),
                        "one depot shows the washed, baked and smelted products");
                }
                case "haunting" -> {
                    test.expect(GuideScene.frame(lesson, 0, 1.8).pieces().getFirst().state().equals("Coals")
                            && GuideScene.frame(lesson, 0, 4).pieces().getFirst().state().equals("Veil")
                            && GuideScene.frame(lesson, 1, 4).pieces().getLast().item().equals("Kinetic_Veil_Bell"),
                        "the blue flame changes the bell after switching fuels");
                }
                case "junctions" -> {
                    var forward = GuideScene.frame(lesson, 1, 3.75).pieces().getLast().center();
                    var left = GuideScene.frame(lesson, 1, 7.75).pieces().getLast().center();
                    var right = GuideScene.frame(lesson, 2, 7.75).pieces().getLast().center();
                    test.expect(forward.x > 1.9 && left.z < -1.9 && right.z > 1.9,
                        "the points change from straight to left while the open crossing permits a right turn");
                }
                case "grades" -> {
                    var bottom = GuideScene.frame(lesson, 0, 0).pieces().getLast().center();
                    var top = GuideScene.frame(lesson, 0, 5.5).pieces().getLast().center();
                    test.expect(Math.abs(top.y - bottom.y - 1) < 1e-6
                            && GuideScene.frame(lesson, 1, 2.9).pieces().getLast().center().x == 0,
                        "a one-block ramp and a powered rail waiting for a signal");
                }
                case "lineside" -> {
                    test.expect(GuideScene.frame(lesson, 2, 3).pieces().stream().anyMatch(p -> p.state().equals("Active"))
                            && GuideScene.frame(lesson, 2, 4.5).pieces().stream().noneMatch(p -> p.state().equals("Active")),
                        "the detector post follows the load across its linked rail");
                }
                case "sections" -> {
                    var held = GuideScene.frame(lesson, 1, 3).pieces();
                    var released = GuideScene.frame(lesson, 1, 6.75).pieces();
                    test.expect(held.stream().noneMatch(p -> p.state().equals("Clear")) && held.getLast().center().x == -2
                            && released.stream().filter(p -> p.state().equals("Clear")).count() == 2
                            && released.getLast().center().x > 2,
                        "a chain signal holds before the switch until the selected exit clears");
                }
                case "bogies" -> {
                    test.expect(GuideScene.frame(lesson, 0, 3).pieces().getLast().item().equals("Kinetic_Train_Bogie")
                            && GuideScene.frame(lesson, 2, 3).pieces().stream()
                            .allMatch(p -> p.item().startsWith("Kinetic_Wide_")),
                        "a casing fits a short bogie and a wide bogie sits on matching track");
                }
                case "trainkits" -> {
                    test.expect(GuideScene.frame(lesson, 1, 4).pieces().stream().anyMatch(p -> p.state().equals("FillingWater"))
                            && GuideScene.frame(lesson, 2, 4).pieces().getLast().item().equals("Kinetic_Train_Casing"),
                        "cool the unfinished train casing before the final cut");
                }
                case "carttypes" -> {
                    var end = GuideScene.frame(lesson, 0, 5.75).pieces();
                    test.expect(end.getLast().center().x == 2 && end.get(end.size() - 2).center().x == 2,
                        "the cart and its deck both reach the far assembler");
                }
                case "freighteye" -> {
                    var cars = GuideScene.frame(lesson, 1, 2.6).pieces();
                    test.expect(cars.getLast().center().x < -.9 && cars.stream().anyMatch(p -> p.state().equals("Active")),
                        "the train trips the detector before its load reaches the sensor");
                }
                case "lift" -> {
                    var stages = GuideScene.frame(lesson, 2, 0).pieces();
                    var panel = stages.stream().filter(p -> p.name().equals("board")).findFirst().orElseThrow();
                    var call = stages.stream().filter(p -> p.name().equals("stop0")).findFirst().orElseThrow();
                    test.expect(Math.abs(call.center().y - panel.center().y - panel.size()) < 1e-6,
                        "the call contact sits a block above the bottom floor panels");
                }
                case "roofing" -> {
                    var roof = GuideScene.frame(lesson, 2, 1).pieces();
                    var anchor = roof.stream().filter(p -> p.name().equals("anchor")).findFirst().orElseThrow().center();
                    test.expect(anchor.y == roof.getFirst().center().y + 3
                            && roof.stream().noneMatch(p -> p.center().x == 0 && p.center().z == 0 && Math.abs(p.center().y) < 1.5),
                        "leave two clear spaces between the anchor and the controls");
                }
                case "landings" -> {
                    var moving = GuideScene.frame(lesson, 2, 1).pieces();
                    var arrived = GuideScene.frame(lesson, 2, 5).pieces();
                    test.expect(moving.getLast().center().equals(arrived.getLast().center())
                            && moving.stream().noneMatch(p -> p.state().equals("Open"))
                            && arrived.stream().filter(p -> p.state().equals("Open")).count() == 2,
                        "both gates open at arrival and the landing gate never travels");
                }
                case "gripping" -> {
                    pointsAt(lesson, 2, "light", new Vector3d(0, 0, -1), "fixed");
                    var back = GuideScene.frame(lesson, 1, 5.75).pieces();
                    test.expect(back.getFirst().center().x < -1.9 && back.getLast().center().x == 2
                            && GuideScene.frame(lesson, 2, 3).pieces().getLast().state().equals("Green"),
                        "a sticker releases the load and facing contacts light the lamp");
                }
                case "memory" -> {
                    pointsAt(lesson, 0, "light", new Vector3d(0, 0, -1), "memory");
                    test.expect(GuideScene.frame(lesson, 0, 3).pieces().getLast().state().equals("Green")
                            && GuideScene.frame(lesson, 1, 4.25).pieces().getLast().state().isEmpty()
                            && GuideScene.frame(lesson, 2, 3.99).pieces().getLast().state().equals("Green")
                            && GuideScene.frame(lesson, 2, 4).pieces().getLast().state().isEmpty(),
                        "reset and toggle on a second pulse or let a two-second tail expire");
                }
                case "operator" -> {
                    for (int i = 0; i < 2; i++) pointsAt(lesson, 2, "lamp" + i, new Vector3d(0, 0, -1), "link" + i);
                    test.expect(GuideScene.frame(lesson, 2, 3).pieces().stream()
                            .filter(p -> p.state().equals("ReceiveOn")).count() == 2
                            && GuideScene.frame(lesson, 2, 4.5).pieces().stream()
                            .filter(p -> p.state().equals("ReceiveOn")).count() == 1,
                        "two held remote keys overlap before one releases");
                }
                case "readouts" -> {
                    var pair = GuideScene.frame(lesson, 1, 5.9).pieces();
                    test.expect(pair.getFirst().state().equals("Level_15") && pair.getLast().state().equals("Value15"),
                        "a single number tube shows both digits of a full-strength signal");
                }
                case "alarms" -> {
                    test.expect(GuideScene.frame(lesson, 0, 3).pieces().getLast().state().equals("Value15")
                            && GuideScene.frame(lesson, 2, 4).pieces().stream().noneMatch(p -> p.name().equals("case")),
                        "the alarm powers the tube below and the surprise clock is spent at noon");
                }
                case "remote" -> pointsAt(lesson, 2, "lamp", new Vector3d(0, 0, -1), "receive");
                case "placard" -> pointsAt(lesson, 2, "lamp", new Vector3d(0, 0, -1), "wall");
                case "sprocket" -> {
                    for (int i = 0; i < 3; i++) {
                        var a = GuideScene.frame(lesson, i, 1).pieces();
                        var b = GuideScene.frame(lesson, i, 1.125).pieces();
                        test.expect(Math.abs(spin(a, b, 0) - (i == 2 ? 8 : 16) * Math.PI / 240) < 1e-6
                                && Math.abs(spin(a, b, 1) - (i == 1 ? 32 : 16) * Math.PI / 240) < 1e-6,
                            "adjustable and ordinary shaft rates in step " + (i + 1));
                    }
                }
                case "drivebench" -> {
                    pointsAt(lesson, 2, "motor", new Vector3d(0, 1, 0), "shaft");
                    pointsAt(lesson, 2, "generator", new Vector3d(0, 1, 0), "output");
                }
                case "supplies" -> {
                    test.expect(GuideScene.frame(lesson, 2, 3).pieces().getLast().state().equals("Fill8")
                            && GuideScene.frame(lesson, 2, 5.9).pieces().getLast().state().isEmpty(),
                        "the receiver fills, then drains back into a creative sink");
                }
                case "harvesting" -> {
                    test.expect(GuideScene.frame(lesson, 1, 4).pieces().stream()
                            .filter(p -> p.item().equals("Plant_Crop_Wheat_Item")).count() == 3,
                        "three reels harvest a row of three ripe plants");
                }
                case "stalls" -> {
                    var joined = GuideScene.frame(lesson, 0, 4).pieces();
                    test.expect(joined.getFirst().state().equals("ClothCopperJoin2")
                            && joined.getLast().state().equals("ClothCopperJoin8"),
                        "matching stalls meet on opposite edges");
                }
                case "supports" -> {
                    test.expect(GuideScene.frame(lesson, 0, 4).pieces().getFirst().state().equals("FittedBracket_Wooden")
                            && GuideScene.frame(lesson, 1, 4).pieces().getFirst().state().equals("FittedBracket_Metal")
                            && GuideScene.frame(lesson, 2, 4).pieces().getFirst().state().equals("Brace0"),
                        "choose actual fitted models for both supports and the pipe");
                }
                case "inspection" -> pointsAt(lesson, 1, "light", new Vector3d(0, -1, 0), "belt0");
                case "music" -> pointsAt(lesson, 2, "drive", new Vector3d(0, 1, 0), "arm");
                case "platforms" -> pointsAt(lesson, 1, "beam-1", new Vector3d(0, 0, 1), "beam1");
                case "edges" -> {
                    pointsAt(lesson, 2, "corner", new Vector3d(-1, 0, 0), "front0");
                    pointsAt(lesson, 2, "corner", new Vector3d(0, 0, -1), "end0");
                }
                case "shutters" -> {
                    test.expect(GuideScene.frame(lesson, 0, 2).pieces().getFirst().state().equals("Open")
                            && GuideScene.frame(lesson, 1, 5).pieces().getFirst().state().equals("Closed")
                            && GuideScene.frame(lesson, 2, 5).pieces().getFirst().state().equals("Manual"),
                        "the cover follows power and the strip can be manually latched");
                }
                case "infill" -> {
                    var row = GuideScene.frame(lesson, 1, 2).pieces();
                    test.expect(row.stream().filter(p -> p.item().equals("Kinetic_Gilt_Pane") && p.center().y == .5).count() == 3,
                        "three thin framed panes sit at one height");
                }
                case "wardrobe" -> {
                    var first = GuideScene.frame(lesson, 2, 0).pieces().getLast();
                    var caps = GuideScene.frame(lesson, 2, 4.5).pieces();
                    test.expect(first.item().equals("Kinetic_Stockkeeper_Cap")
                            && caps.getLast().item().equals("Kinetic_Conductor_Cap")
                            && first.center().distanceSquared(caps.getLast().center()) < 1e-8
                            && caps.stream().noneMatch(p -> p.item().equals("Kinetic_Stockkeeper_Cap")),
                        "a second helmet occupies the same hook after retrieving the first one");
                }
                case "parcelwear" -> {
                    test.expect(GuideScene.frame(lesson, 1, 2).pieces().getFirst().item().equals("Kinetic_Package")
                            && GuideScene.frame(lesson, 1, 4.5).pieces().size() == 4,
                        "the parcel clears when its wearer stands");
                }
                case "reinforced" -> {
                    var suit = GuideScene.frame(lesson, 2, 1).pieces();
                    test.expect(suit.size() == 4 && suit.stream().allMatch(p -> p.item().startsWith("Kinetic_Adamantite_")),
                        "the reinforced outfit shows the four matching pieces");
                }
                case "produce" -> {
                    test.expect(GuideScene.frame(lesson, 0, 2.25).pieces().size() == 1
                            && GuideScene.frame(lesson, 0, 3).pieces().getLast().name().equals("shot"),
                        "the next-slot potato is loaded before the shot appears");
                }
                case "honeycomb" -> test.expect(GuideScene.frame(lesson, 2, 4).pieces().getLast().state().equals("Fill1"),
                    "the melted honey reaches the tank");
                case "portions" -> {
                    for (int i = 0; i < 3; i++) {
                        test.expect(GuideScene.frame(lesson, i, 2).pieces().stream().anyMatch(p -> p.state().startsWith("Filling"))
                                && GuideScene.frame(lesson, i, 4).pieces().getLast().item().equals(lesson.steps().get(i).item()),
                            "the measured pour finishes the displayed item " + i);
                    }
                }
                case "hotcakes" -> test.expect(GuideScene.frame(lesson, 2, 3).pieces().getFirst().state().equals("Hot"),
                    "the cake reaches the fierce stage");
                case "flours" -> test.expect(GuideScene.frame(lesson, 2, 1).pieces().stream()
                        .filter(p -> p.item().equals("Kinetic_Corn_Kernels")).count() == 2
                        && GuideScene.frame(lesson, 2, 4).pieces().getLast().item().equals("Food_Popcorn"),
                    "one portion of popcorn uses two kernels");
                case "pies" -> test.expect(GuideScene.frame(lesson, 1, 1).pieces().stream()
                        .filter(p -> p.item().equals("Plant_Fruit_Apple")).count() == 3,
                    "the filling uses three apples");
                case "paperwork" -> test.expect(GuideScene.frame(lesson, 1, 4).pieces().stream()
                        .filter(p -> p.item().equals("Kinetic_Paper")).count() == 2
                        && GuideScene.frame(lesson, 1, 4).pieces().getLast().name().equals("water"),
                    "a pair of wet sheets gives water back");
                case "ores" -> {
                    int bonus = 0;
                    for (int i = 0; i < 4; i++) {
                        var frame = GuideScene.frame(lesson, 0, 4 * i + 3);
                        bonus += frame.pieces().stream().anyMatch(p -> p.name().equals("extra")) ? 1 : 0;
                    }
                    test.expect(bonus == 3, "show a single drop as well as a double from copper ore");
                }
                case "wrapping" -> test.expect(GuideScene.frame(lesson, 1, 4).pieces().getLast().item().equals("Kinetic_Riveted_Casing")
                        && GuideScene.frame(lesson, 2, 4).pieces().getLast().item().equals("Kinetic_Lacquer_Casing"),
                    "bronze and brass wrap the same blank in different finishes");
                case "tempering", "rugged", "circuits" -> {
                    var last = GuideScene.frame(lesson, 2, 4).pieces();
                    test.expect(last.getLast().item().equals(lesson.steps().get(2).item()),
                        "the last press makes the named part · " + lesson.key());
                }
                case "reading" -> test.expect(GuideScene.frame(lesson, 2, 4).pieces().getLast().center().x == .5,
                    "the iron bar is listed in the slot beside the guide");
                case "reflections" -> test.expect(GuideScene.frame(lesson, 1, 3).pieces().size()
                        == GuideScene.frame(lesson, 2, 3).pieces().size() + 1,
                    "switch off matching breaks to remove just one block");
                case "brushes" -> test.expect(GuideScene.frame(lesson, 2, 4).pieces().stream()
                        .filter(p -> p.item().equals("Kinetic_Steel_Casing")).count() == 3,
                    "a narrow brush replaces exactly three of the nine blocks");
                case "cab" -> test.expect(GuideScene.frame(lesson, 2, 6).pieces().stream()
                        .anyMatch(p -> p.name().equals("wagon") && p.center().x == 2),
                    "queued docking rests on the stop");
                case "crew" -> {
                    var train = GuideScene.frame(lesson, 1, 2).pieces();
                    var burner = train.getLast();
                    var cab = train.get(train.size() - 2);
                    test.expect(burner.item().equals("Kinetic_Burner") && cab.center().x - burner.center().x == 1
                            && cab.center().y == burner.center().y,
                        "mount the conductor on the deck directly behind the controls");
                }
                case "mailtrain" -> test.expect(GuideScene.frame(lesson, 2, 7.75).pieces().stream()
                        .anyMatch(p -> p.name().equals("east") && p.state().equals("Loaded")),
                    "the address at the second station receives the mail");
                case "platform" -> {
                    var down = GuideScene.frame(lesson, 2, 0).pieces();
                    var up = GuideScene.frame(lesson, 2, 3).pieces();
                    test.expect(up.stream().filter(p -> p.item().equals("Kinetic_Train_Bogie")).count() == 3
                        && up.stream().filter(p -> p.name().startsWith("deck") && p.center().y > .9).count() == 3
                        && down.stream().filter(p -> p.name().startsWith("deck") && p.center().y < .7).count() == 3,
                        "the station lifts the two decks on three paid frames together");
                }
                case "gates" -> {
                    var left = GuideScene.frame(lesson, 2, 3).pieces();
                    var right = GuideScene.frame(lesson, 2, 3.75).pieces();
                    test.expect(left.size() == 8 && right.size() == 8 && left.getLast().center().z == -1
                            && right.getLast().center().z == 1,
                        "the same seat arrives at the opposite station");
                }
                case "pairing" -> test.expect(GuideScene.frame(lesson, 2, 5).pieces().getLast().center().x == 1.5,
                    "copy the requester at the existing link before placing it");
                case "programs" -> test.expect(GuideScene.frame(lesson, 2, 1).pieces().stream()
                        .filter(p -> p.item().equals("Kinetic_Shaft")).count() == 4
                        && GuideScene.frame(lesson, 2, 7).pieces().getLast().item().equals("Kinetic_Package"),
                    "the example stock program seals its four shafts in one parcel");
                case "restock" -> test.expect(GuideScene.frame(lesson, 2, 7.5).pieces().stream()
                        .filter(p -> p.item().equals("Kinetic_Shaft")).count() == 8,
                    "two ingredient sets make eight shafts");
                case "sources" -> test.expect(GuideScene.frame(lesson, 2, 5).pieces().getLast().item().equals("Kinetic_Cogwheel"),
                    "the two ingredient routes terminate at the cogwheel gauge");
                case "wallmail" -> {
                    var waiting = GuideScene.frame(lesson, 2, 3).pieces();
                    var delivered = GuideScene.frame(lesson, 2, 6.75).pieces();
                    test.expect(waiting.getFirst().state().equals("Loaded")
                            && waiting.stream().noneMatch(p -> p.name().equals("result"))
                            && delivered.stream().anyMatch(p -> p.name().equals("result")),
                        "the repackager waits for both shipments before the wall gives a result");
                }
                case "routing" -> test.expect(GuideScene.frame(lesson, 2, 7.5).pieces().stream()
                        .filter(p -> p.state().equals("Loaded") && p.center().z >= 0).count() == 2,
                    "send Dock 2 to the group and Yard to the fallback");
                case "vessel" -> {
                    int height = Math.min(2, KineticSettings.current().tankHeight());
                    test.expect(GuideScene.frame(lesson, 0, 2).pieces().size() == height * 4
                            && GuideScene.frame(lesson, 1, 4).pieces().getFirst().state().equals("Covered"),
                        "a square end adds a layer if height permits and can hide the glass");
                }
                case "passive" -> test.expect(GuideScene.frame(lesson, 2, 2).pieces().getFirst().state().isEmpty()
                        && GuideScene.frame(lesson, 2, 4).pieces().getFirst().state().equals("Lit"),
                    "warm the boiler with an unlit burner before adding fuel");
                case "replenish" -> {
                    var empty = GuideScene.frame(lesson, 2, 4).pieces();
                    var fresh = GuideScene.frame(lesson, 2, 7).pieces();
                    test.expect(empty.getLast().state().isEmpty() && empty.getFirst().state().equals("Fill4")
                            && fresh.getLast().state().equals("Level8"),
                        "the fresh feed needs new water even with water left in the tank");
                }
                case "tandem" -> {
                    var shafts = GuideScene.frame(lesson, 2, 1).pieces().stream().filter(p -> p.name().endsWith("Shaft")).toList();
                    test.expect(shafts.size() == 2 && shafts.getFirst().rotation().equals(shafts.getLast().rotation())
                            && shafts.getFirst().center().distance(shafts.getLast().center()) == 1,
                        "the two engines drive one aligned crankshaft");
                }
                case "admission" -> {
                    var stopped = GuideScene.frame(lesson, 2, 3).pieces().getLast();
                    test.expect(stopped.rotation().equals(GuideScene.frame(lesson, 2, 5).pieces().getLast().rotation())
                            && !stopped.rotation().equals(GuideScene.frame(lesson, 2, 7).pieces().getLast().rotation()),
                        "signal 15 stops the shaft until the lever returns to zero");
                }
                case "splice" -> test.expect(GuideScene.frame(lesson, 1, 5).pieces().stream()
                        .filter(p -> p.item().equals("Kinetic_Belt_Pulley")).count() == 2
                        && GuideScene.frame(lesson, 2, 5).pieces().stream().filter(p -> p.item().equals("Kinetic_Belt_End")).count() == 2,
                    "the join retains two pulleys and a cut creates a second run");
                case "sync" -> {
                    var earlier = GuideScene.frame(lesson, 2, 3.25).pieces().stream()
                        .filter(p -> p.name().startsWith("plate")).toList();
                    var later = GuideScene.frame(lesson, 2, 7).pieces().stream()
                        .filter(p -> p.name().startsWith("plate")).toList();
                    test.expect(earlier.size() == 2 && earlier.getFirst().center().x == 0 && earlier.getLast().center().x < 0
                            && later.size() == 2 && later.getFirst().center().x > 0 && later.getFirst().center().x == later.getLast().center().x,
                        "the first plate waits for the second before synchronised release");
                }
                case "marking" -> {
                    var high = GuideScene.frame(lesson, 1, 1).pieces();
                    var low = GuideScene.frame(lesson, 1, 5).pieces();
                    test.expect(high.getFirst().center().distanceSquared(high.getLast().center()) == 25
                            && low.getFirst().center().distanceSquared(low.getLast().center()) == 18,
                        "count the vertical distance in the arm route");
                }
                case "updraft" -> test.expect(GuideScene.frame(lesson, 2, 5.9).pieces().stream()
                        .anyMatch(p -> p.name().equals("cargo") && p.center().x == .5 && p.center().y == .5),
                    "a drawing fan sends the load to side storage");
                case "direct" -> {
                    var a = GuideScene.frame(lesson, 2, 2).pieces();
                    var b = GuideScene.frame(lesson, 2, 3).pieces();
                    test.expect(a.getLast().state().equals("ReceiveOn") && !a.getFirst().rotation().equals(b.getFirst().rotation())
                            && a.get(2).rotation().equals(b.get(2).rotation()),
                        "the wireless clutch keeps its input turning while the output holds");
                }
                case "spring" -> {
                    var path = GuideScene.frame(lesson, 2, 1.28 + .365).pieces().getLast().center();
                    var finish = GuideScene.frame(lesson, 2, 2.1).pieces().getLast().center();
                    test.expect(Math.abs(path.x) < .001 && path.y > 1.5 && finish.x == 2 && finish.y < .2,
                        "the cargo lands four blocks away after the real 0.73 second flight");
                }
                case "sensing" -> {
                    test.expect(GuideScene.frame(lesson, 2, 2.99).pieces().getLast().state().isEmpty()
                            && GuideScene.frame(lesson, 2, 3).pieces().getLast().state().equals("Green")
                            && GuideScene.frame(lesson, 2, 6.99).pieces().getLast().state().equals("Green")
                            && GuideScene.frame(lesson, 2, 7).pieces().getLast().state().isEmpty(),
                        "the lamp stays on from 75 percent on the way up to 25 on the way down");
                }
                case "precision" -> {
                    test.expect(GuideScene.frame(lesson, 2, 2.5).pieces().stream()
                        .anyMatch(p -> p.item().equals("Kinetic_Unfinished_Drive"))
                        && GuideScene.frame(lesson, 2, 22.5).pieces().stream()
                        .anyMatch(p -> p.item().equals("Kinetic_Precision_Drive")), "show the first and fifth press in the sequence");
                }
                case "nozzle" -> {
                    var start = GuideScene.frame(lesson, 2, 0).pieces().getLast().center();
                    var end = GuideScene.frame(lesson, 2, 3.75).pieces().getLast().center();
                    test.expect(end.length() < start.length() / 2, "the nozzle gathers under reverse power");
                }
                case "valves" -> {
                    var shut = GuideScene.frame(lesson, 0, .999).pieces();
                    var open = GuideScene.frame(lesson, 0, 1).pieces();
                    var closing = GuideScene.frame(lesson, 0, 2.999).pieces();
                    var end = GuideScene.frame(lesson, 0, 3).pieces();
                    test.expect(shut.stream().anyMatch(p -> p.state().equals("Shut7"))
                            && open.stream().anyMatch(p -> p.state().equals("Open"))
                            && closing.stream().anyMatch(p -> p.state().equals("ReversePassing1"))
                            && end.stream().noneMatch(p -> p.name().equals("flow")),
                        "a 16 RPM valve takes one second each way and passes liquid until fully shut");
                }
                case "pour" -> {
                    for (int i = 1; i <= 4; i++) {
                        var stage = "Honey" + i;
                        test.expect(GuideScene.frame(lesson, 1, i * 1.2 + .01).pieces().stream()
                            .anyMatch(p -> p.state().equals(stage)), "quarter bucket reaches " + stage);
                    }
                }
                case "roof" -> {
                    var wax = GuideScene.frame(lesson, 1, 7.5).pieces();
                    var clean = GuideScene.frame(lesson, 2, 7.5).pieces();
                    test.expect(wax.getFirst().item().equals("Kinetic_Copperwork_WaxedBright_Shingle")
                            && wax.get(1).item().equals("Kinetic_Copperwork_Green_Shingle")
                            && clean.getFirst().item().equals(lesson.steps().getFirst().item()),
                        "the copper lesson shields one tile and polishes a second one back to bright");
                }
                case "glazing" -> {
                    var joined = GuideScene.frame(lesson, 1, 4).pieces();
                    test.expect(joined.size() == 8 && joined.getFirst().state().equals("JoinUE")
                            && joined.getLast().state().equals("JoinDW"), "the glass lesson frames eight connected blocks");
                }
                case "tools" -> {
                    pointsAt(lesson, 0, "tool", new Vector3d(0, 1, 0), "target");
                    pointsAt(lesson, 1, "tool", new Vector3d(0, 1, 0), "target");
                    pointsAt(lesson, 2, "hand", new Vector3d(0, -1, 0), "target");
                    pointsAt(lesson, 2, "hand", new Vector3d(0, 1, 0), "drive");
                }
                case "saw" -> {
                    pointsAt(lesson, 1, "entry", new Vector3d(0, 0, 1), "saw");
                    pointsAt(lesson, 1, "saw", new Vector3d(0, 0, 1), "exit");
                    pointsAt(lesson, 1, "saw", new Vector3d(1, 0, 0), "drive");
                }
                case "controls" -> pointsAt(lesson, 2, "control", new Vector3d(0, 1, 0), "output");
                case "timing" -> {
                    var early = GuideScene.frame(lesson, 1, .399).pieces();
                    var due = GuideScene.frame(lesson, 1, .4).pieces();
                    test.expect(early.stream().anyMatch(p -> p.name().equals("trigger") && p.state().equals("On"))
                            && early.stream().anyMatch(p -> p.name().equals("lamp") && p.state().isEmpty())
                            && due.stream().anyMatch(p -> p.name().equals("lamp") && p.state().equals("On")),
                        "delay four holds the lamp dark until 0.4 seconds after the button");
                }
                case "field", "laps" -> {
                    loop(lesson);
                    if (lesson.key().equals("laps")) {
                        var before = GuideScene.frame(lesson, 2, 10.499).pieces();
                        var after = GuideScene.frame(lesson, 2, 10.5).pieces();
                        test.expect(before.stream().anyMatch(p -> p.item().equals("Circuitry_Exotic_Matter"))
                                && after.stream().anyMatch(p -> p.item().equals("Circuitry_Phase_Crystal"))
                                && after.stream().noneMatch(p -> p.state().equals("Pulse")),
                            "a phase crystal appears after three complete circuits");
                    }
                }
                case "quarry" -> {
                    var layers = GuideScene.frame(lesson, 0, 5).pieces();
                    test.expect(layers.stream().filter(p -> p.item().equals("Circuitry_Machine_Frame")).count() == 26
                            && layers.stream().map(GuideScene.Piece::center).distinct().count() == 28,
                        "the installed drill assembly occupies 27 distinct sites above the deposit");
                    var bounds = GuideScene.frame(lesson, 2, 5).pieces();
                    test.expect(bounds.size() == 14 && bounds.stream().map(GuideScene.Piece::center).distinct().count() == 14
                            && bounds.stream().anyMatch(p -> p.item().equals("Circuitry_Machine_Frame") && p.center().z == -1)
                            && bounds.stream().filter(p -> p.item().equals("Circuitry_Area_Marker")).count() == 12,
                        "the laser's front frame touches a continuous five by three marker border");
                }
                case "quantum" -> {
                    var station = GuideScene.frame(lesson, 0, 5).pieces();
                    test.expect(station.size() == 4 && station.stream().map(GuideScene.Piece::center).distinct().count() == 4
                            && station.stream().allMatch(p -> p.center().z == 0 && Math.abs(p.center().x) == .5
                                && Math.abs(p.center().y) == .5),
                        "quantum research uses the four cells of a vertical square");
                }
                case "reclaim" -> {
                    var spent = GuideScene.frame(lesson, 1, 1).pieces();
                    var product = GuideScene.frame(lesson, 1, 4).pieces();
                    test.expect(spent.stream().filter(p -> p.item().equals("Circuitry_Faded_Cell")).count() == 9
                            && product.stream().filter(p -> p.item().equals("Circuitry_Star_Flakes")).count() == 1,
                        "the guide shows the full cost of stripping nine faded cells");
                }
                case "ring" -> {
                    var parts = GuideScene.frame(lesson, 2, 5).pieces();
                    test.expect(parts.size() == 18 && parts.stream().map(GuideScene.Piece::center).distinct().count() == 18
                            && parts.stream().filter(p -> p.item().equals("Circuitry_Prism_Rod")
                                && p.center().x == 0 && p.center().z == 0).count() == 2,
                        "installed reactor and ring have two centred prism rods");
                }
                case "arm" -> {
                    var parts = GuideScene.frame(lesson, 2, 4.95).pieces();
                    test.expect(parts.stream().anyMatch(p -> p.name().equals("cargo") && p.center().x == 2)
                            && parts.stream().anyMatch(p -> p.name().equals("rejected") && p.center().x == -2),
                        "the arm leaves copper on the output and filtered iron on the input as it returns");
                }
                case "gantry" -> pointsAt(lesson, 2, "chest", new Vector3d(1, 0, 0), "drill");
                case "dock" -> {
                    pointsAt(lesson, 1, "moving", new Vector3d(0, 1, 0), "fixed", 3);
                    pointsAt(lesson, 2, "fixed", new Vector3d(0, 1, 0), "moving", 3);
                    var near = GuideScene.frame(lesson, 1, 3).pieces();
                    test.expect(near.stream().filter(p -> p.state().equals("Linked")).count() == 2,
                        "each item socket covers half of a one-block gap");
                    var far = GuideScene.frame(lesson, 2, 3).pieces();
                    test.expect(far.get(1).center().distance(far.get(2).center()) == 3
                            && far.stream().filter(p -> p.state().equals("LinkedFar")).count() == 2
                            && GuideScene.frame(lesson, 2, 5.75).pieces().stream().noneMatch(p -> p.state().startsWith("Linked")),
                        "the two-block fluid dock opens both sleeves only while aligned");
                }
                case "piston" -> {
                    pointsAt(lesson, 1, "body", new Vector3d(0, 1, 0), "head");
                    var normal = GuideScene.frame(lesson, 1, 5.999).pieces();
                    var sticky = GuideScene.frame(lesson, 2, 5.999).pieces();
                    test.expect(normal.stream().anyMatch(p -> p.name().equals("cargo") && p.center().x == 2.5)
                            && sticky.stream().anyMatch(p -> p.name().equals("cargo") && p.center().x < 1.51),
                        "only the sticky piston brings the load back");
                }
                case "train_dock" -> {
                    pointsAt(lesson, 1, "car", new Vector3d(0, 1, 0), "station", 4);
                    pointsAt(lesson, 2, "station", new Vector3d(0, 1, 0), "car", 4);
                    var parts = GuideScene.frame(lesson, 1, 4).pieces();
                    var a = parts.stream().filter(p -> p.name().equals("car")).findFirst().orElseThrow();
                    var b = parts.stream().filter(p -> p.name().equals("station")).findFirst().orElseThrow();
                    test.expect(a.center().distance(b.center()) == 2 && a.state().equals("Linked") && b.state().equals("Linked"),
                        "train dock covers one free block with the short sleeves");
                    var liquid = GuideScene.frame(lesson, 2, 4).pieces().stream().filter(p -> p.state().equals("LinkedFar")).toList();
                    test.expect(liquid.size() == 2 && liquid.getFirst().center().distance(liquid.getLast().center()) == 3,
                        "round train sockets reach across two air blocks");
                    for (int step = 1; step <= 2; step++) {
                        var before = GuideScene.frame(lesson, step, 2.25).pieces().getLast();
                        var after = GuideScene.frame(lesson, step, 5.75).pieces().getLast();
                        test.expect(before.name().equals("goods") && after.name().equals("goods")
                                && (step == 1 ? before.center().x < 0 && after.center().x > 0
                                    : before.center().x > 0 && after.center().x < 0),
                            "iron unloads from the train and water loads from the platform · " + step);
                    }
                }
                case "freeform" -> {
                    for (int i = 0; i < 3; i++) {
                        var parts = GuideScene.frame(lesson, i, 4).pieces();
                        var first = parts.getFirst();
                        var last = parts.getLast();
                        test.expect(Math.abs(first.rotation().dot(last.rotation())) > .999
                                && new Vector3d(last.center()).sub(first.center()).equals(8, 0, 3)
                                && parts.stream().allMatch(p -> p.item().equals(first.item())),
                            "a parallel pair eight ahead and three aside keeps its gauge · " + first.item());
                    }
                }
                case "belt" -> {
                    pointsAt(lesson, 1, "belt0", new Vector3d(0, 0, 1), "belt3");
                    pointsAt(lesson, 1, "belt0", new Vector3d(1, 0, 0), "drive");
                }
                case "pump" -> pointsAt(lesson, 2, "pump", new Vector3d(0, 1, 0), "tank");
                case "post" -> {
                    pointsAt(lesson, 2, "filter", new Vector3d(0, 0, -1), "port");
                    pointsAt(lesson, 2, "post", new Vector3d(0, 0, -1), "catch");
                }
                case "hose" -> pointsAt(lesson, 2, "pulley", new Vector3d(0, 0, 1), "pipe");
                case "steam" -> pointsAt(lesson, 2, "motor", new Vector3d(0, 0, 1), "crank");
                default -> {}
            }
            if (lesson.key().equals("ratio")) {
                var a = GuideScene.frame(lesson, 1, 1).pieces();
                var b = GuideScene.frame(lesson, 1, 1.125).pieces();
                double large = spin(a, b, 0);
                double small = spin(a, b, 1);
                test.expect(Math.abs(large - Math.PI / 20) < 1e-6 && Math.abs(small + 2 * large) < 1e-6
                        && Math.abs(a.get(0).center().distanceSquared(a.get(1).center()) - 2) < 1e-6,
                    "the two wheels mesh on a diagonal and turn at +12 and -24 RPM");
            }
        }
        test.expect(count == GuideBook.LESSONS.size(), "interactive topics in the Field Guide · " + count);
    }

    private void pointsAt(GuideBook.Lesson page, int step, String from, Vector3d local, String to) {
        pointsAt(page, step, from, local, to, 1);
    }

    private void pointsAt(GuideBook.Lesson page, int step, String from, Vector3d local, String to, double time) {
        var pieces = GuideScene.frame(page, step, time).pieces();
        var source = pieces.stream().filter(p -> p.name().equals(from)).findFirst().orElseThrow();
        var target = pieces.stream().filter(p -> p.name().equals(to)).findFirst().orElseThrow();
        var direction = new Vector3d(target.center()).sub(source.center()).normalize();
        test.expect(local.rotate(source.rotation()).distanceSquared(direction) < 1e-8,
            "model connection · " + page.key() + " · " + from + " toward " + to);
    }

    private static double spin(List<GuideScene.Piece> a, List<GuideScene.Piece> b, int i) {
        var q = new Quaterniond(a.get(i).rotation()).invert().mul(b.get(i).rotation());
        return 2 * Math.atan2(q.y, q.w);
    }

    private void loop(GuideBook.Lesson lesson) {
        var parts = GuideScene.frame(lesson, 2, 3).pieces().stream().filter(p -> p.name().startsWith("path")).toList();
        boolean connected = parts.size() == 14 && parts.stream().map(GuideScene.Piece::center).distinct().count() == 14;
        for (int i = 0; i < parts.size(); i++) {
            var cell = parts.get(i);
            var prior = new Vector3d(parts.get(Math.floorMod(i - 1, parts.size())).center()).sub(cell.center());
            var next = new Vector3d(parts.get((i + 1) % parts.size()).center()).sub(cell.center());
            var left = new Vector3d(-1, 0, 0).rotate(cell.rotation());
            var right = cell.item().equals("Circuitry_Field_Bend") ? new Vector3d(0, 0, -1) : new Vector3d(1, 0, 0);
            right.rotate(cell.rotation());
            connected &= left.equals(prior, 1e-6) && right.equals(next, 1e-6)
                || right.equals(prior, 1e-6) && left.equals(next, 1e-6);
        }
        test.expect(connected, "the 14-piece diagram closes every straight and corner socket · " + lesson.key());
    }

    private void sample(GuideBook.Lesson lesson, int step) {
        boolean focus = false, changed = false;
        var problems = new HashSet<String>();
        var first = GuideScene.frame(lesson, step, 0);
        for (double time : new double[]{0, .25, .5, .8, 1, 1.25, 1.5, 2, 2.5, 3.25, 4, 4.625, 5, 6, 8, 12.5, 22.5, 59.75}) {
            var scene = GuideScene.frame(lesson, step, time);
            if (scene.cue() == null || scene.cue().isBlank() || scene.cue().length() > 94) problems.add("cue");
            var parts = scene.pieces();
            changed |= !parts.equals(first.pieces());
            if (parts.isEmpty() || parts.size() > 30) problems.add("size");
            var names = new HashSet<String>();
            for (var part : parts) {
                var item = Item.getAssetMap().getAsset(part.item());
                if (!part.state().isEmpty() && part.block() <= 0) problems.add(part.item() + "@" + part.state());
                focus |= part.item().equals(lesson.steps().get(step).item());
                if (item == null || !part.item().equals(item.getId()) || !names.add(part.name())) problems.add(part.item());
                if (!part.center().isFinite() || part.center().length() > 4.5 || !part.rotation().isFinite()
                        || Math.abs(part.rotation().lengthSquared() - 1) > 1e-6
                        || !(part.size() > 0 && part.size() <= 2)) problems.add("pose " + part.name());
            }
        }
        test.expect(focus && changed && problems.isEmpty(), "staged 3D lesson · " + lesson.key() + "/" + (step + 1)
            + " · focus " + focus + " · motion " + changed + " · " + problems);
    }
}
