package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEvent;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageEventType;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.circuitry.machine.FieldMachine;
import com.hytaleinfinite.circuitry.machine.FieldMachines;
import com.hytaleinfinite.circuitry.machine.HarvestCrops;
import com.hytaleinfinite.circuitry.machine.HarvestCrops.Crop;
import com.hytaleinfinite.circuitry.machine.InventoryModule;
import com.hytaleinfinite.circuitry.machine.MachineModule;
import com.hytaleinfinite.circuitry.machine.ModulePlacement;
import com.hytaleinfinite.circuitry.ui.CropPickerPage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.*;
import static com.hytaleinfinite.circuitry.machine.HarvestCrops.ALL;
import static com.hytaleinfinite.circuitry.ui.CropPickerPage.PAGE_SIZE;

/** A fitted filter, a crop supplied by a separate pack and the picker that a player actually uses. */
final class CropPickerTests {
    private static final String WHEAT = "Plant_Crop_Wheat_Block";
    private static final String ONION = "Plant_Crop_Onion_Block";
    private static final String CUSTOM = "Plant_Crop_SelfTest_Block";
    private static final List<String> LEGACY = List.of(ALL, WHEAT, "Plant_Crop_Corn_Block", "Plant_Crop_Carrot_Block",
        "Plant_Crop_Tomato_Block", "Plant_Crop_Potato_Block", "Plant_Crop_Cotton_Block");
    private static final int CHARGE = 20_000;

    private final SelfTest test;
    private final World world;
    private final int x, y, z; // West module coordinates. The controller is two blocks east.

    CropPickerTests(SelfTest test, World world, int x, int y, int z) {
        this.test = test;
        this.world = world;
        this.x = x + 7;
        this.y = y + 1;
        this.z = z + 8;
    }

    int schedule() {
        int tps = world.getTps();
        int ready = 3 * tps + 45;
        test.step(0, this::clear);
        test.step(1, this::catalogue);
        test.step(2, this::legacy);
        test.step(5, this::build);
        test.step(12, this::assemble);
        test.step(ready, this::fit);
        test.step(ready + 6, this::configure);
        test.step(ready + 23, this::match);
        test.step(ready + 40, this::interrupt);
        test.step(ready + 3 * tps + 55, this::resume);
        int done = ready + 6 * tps + 75;
        test.step(done, this::harvested);
        test.step(done + 6, this::probeFilters);
        // Keep the module in place for the visitor, who arrives once the other machines are done.
        return done + 7;
    }

    private void catalogue() {
        var crops = HarvestCrops.choices();
        var ids = crops.stream().map(Crop::id).toList();
        var order = Comparator.comparing(Crop::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Crop::id);
        test.expect(crops.equals(crops.stream().sorted(order).toList()) && ids.stream().distinct().count() == ids.size()
                && !ids.contains(ALL) && !ids.contains(WHEAT + "_Eternal") && ids.size() > PAGE_SIZE
                && ids.containsAll(LEGACY.subList(1, LEGACY.size()))
                && ids.containsAll(List.of(ONION, "Plant_Crop_Rice_Block", "Plant_Crop_Lettuce_Block", CUSTOM)),
            "the harvest list has stable distinct entries for native and added crops, got " + ids.size());
        test.expect(crops.stream().allMatch(c -> !c.name().isBlank() && Item.getAssetMap().getAsset(c.icon()) != null
                && HarvestCrops.matches(c.id(), BlockType.getAssetMap().getAsset(c.id()))),
            "every card has a name, a real item icon and a selectable base crop");
        var wheat = BlockType.getAssetMap().getAsset(WHEAT + "_Eternal");
        var ripe = wheat.getBlockForState("StageFinal");
        test.expect(HarvestCrops.matches(WHEAT, wheat) && HarvestCrops.matches(WHEAT, ripe)
                && HarvestCrops.matches(ALL, ripe) && !HarvestCrops.matches("Plant_Crop_Wheat", ripe)
                && !HarvestCrops.matches(WHEAT, new BlockType(WHEAT + "_Red"))
                && !HarvestCrops.matches(ONION, ripe),
            "wheat includes perennial growth states without accepting name prefixes or unrelated variants");
        test.expect(CropPickerPage.search(crops, "OnIoN").stream().anyMatch(c -> ONION.equals(c.id()))
                && CropPickerPage.search(crops, CUSTOM).stream().map(Crop::id).toList().equals(List.of(CUSTOM)),
            "search accepts mixed case display names and exact pack IDs");

        var many = new ArrayList<Crop>();
        for (int i = 0; i < PAGE_SIZE * 100 + 1; i++) {
            many.add(new Crop("Pack_" + i, "Row " + (i % 10), "Plant_Seeds_Wheat"));
        }
        var visited = new ArrayList<Crop>();
        for (int i = 0; i <= 100; i++) visited.addAll(CropPickerPage.page(many, i));
        test.expect(visited.equals(many) && CropPickerPage.page(many, 100).size() == 1
                && CropPickerPage.page(many, 101).isEmpty() && CropPickerPage.page(many, -1).isEmpty()
                && CropPickerPage.page(many, Integer.MAX_VALUE).isEmpty(),
            "101 picker pages visit each crop once with no wraparound or out-of-range row");
        test.expect(CropPickerPage.search(many, " Row 4 ").equals(many.stream().filter(c -> c.name().equals("Row 4")).toList()),
            "equally named crops in separate packs retain their individual IDs and order");
        test.expect(CropPickerPage.search(many, "P").isEmpty()
                && CropPickerPage.search(many, "Pack_").equals(many),
            "a short name search ignores the shared pack prefix until an identifier is requested");
    }

    private void legacy() {
        for (int i = 0; i < LEGACY.size(); i++) {
            var old = new BsonDocument("Slot", new BsonInt32(i));
            var module = MachineModule.CODEC.decode(old, new ExtraInfo());
            test.expect(LEGACY.get(i).equals(HarvestCrops.selected(module))
                    && LEGACY.get(i).equals(HarvestCrops.selected(reload(module))),
                "legacy harvest slot " + i + " retains " + LEGACY.get(i) + " regardless of picker order");
        }
        String missing = "Plant_Crop_SelfTest_Missing_Block";
        var data = new BsonDocument("Slot", new BsonInt32(1)).append("Crop", new BsonString(missing));
        var saved = reload(MachineModule.CODEC.decode(data, new ExtraInfo()));
        test.expect(missing.equals(HarvestCrops.selected(saved))
                && !HarvestCrops.matches(HarvestCrops.selected(saved), BlockType.getAssetMap().getAsset(WHEAT)),
            "an unavailable pack keeps its saved key instead of harvesting everything or a stale slot");
        var damaged = MachineModule.CODEC.decode(new BsonDocument("Slot", new BsonInt32(LEGACY.size())), new ExtraInfo());
        test.expect(!HarvestCrops.matches(HarvestCrops.selected(damaged), BlockType.getAssetMap().getAsset(WHEAT)),
            "an invalid legacy slot cannot wrap back to All");
    }

    private static MachineModule reload(MachineModule module) {
        var saved = MachineModule.CODEC.encode(module.clone(), new ExtraInfo());
        return MachineModule.CODEC.decode(saved, new ExtraInfo());
    }

    private void clear() {
        for (int h = 2; h >= -1; h--) {
            for (int i = -2; i <= 4; i++) {
                for (int k = -1; k <= 2; k++) {
                    if (Blocks.type(world, x + i, y + h, z + k) != BlockType.EMPTY) {
                        Blocks.place(world, x + i, y + h, z + k, "air", UP);
                    }
                }
            }
        }
        Blocks.place(world, x + 13, y - 1, z, "air", UP);
    }

    private void build() {
        test.place(x - 2, y - 1, z, "Rock_Stone", UP);
        test.place(x + 13, y - 1, z, "Rock_Stone", UP);
        test.place(x + 2, y, z, FieldMachines.BREAKER, UP);
        test.place(x + 2, y - 1, z + 1, "Soil_Dirt_Tilled", UP);
        test.place(x + 2, y, z + 1, CUSTOM, UP);
    }

    private void assemble() {
        for (var part : Assemblies.of(world).missing(x + 2, y, z)) {
            long p = part.pos();
            test.place(BlockPos.x(p), BlockPos.y(p), BlockPos.z(p), part.part(), UP);
        }
        test.expect(Blocks.setState(world, x + 2, y, z + 1, "StageFinal"), "ripen the added crop");
    }

    private void fit() {
        test.expect(ModulePlacement.support(world, x, y, z, CropPickerPage.ID, EAST) == EAST
                && Blocks.place(world, x, y, z, CropPickerPage.ID, ModulePlacement.rotation(EAST)),
            "fit the Harvest Module to the west of the assembled breaker");
    }

    private FieldMachine breaker() { return FieldMachines.at(world, x + 2, y, z); }
    private String selected() { return HarvestCrops.selected(world, x, y, z); }

    private void pick(String id) {
        test.expect(HarvestCrops.select(world, x, y, z, id) && id.equals(selected()), "choose harvest filter " + id);
    }

    private void configure() {
        var block = Blocks.type(world, x, y, z);
        test.expect(opensPicker(block) && opensPicker(block.getBlockForState("On")),
            "both idle and working Harvest Modules advertise a crop picker on Use");
        test.expect(ALL.equals(selected()) && HarvestCrops.at(world, x + 2, y, z) == null
                && !HarvestCrops.select(world, x + 2, y, z, ONION),
            "a new head accepts all crops and the controller itself rejects filter edits");
        pick(WHEAT);
        test.expect(filterLine().contains(HarvestCrops.name(WHEAT)),
            "the controller probe sees a single filter beyond the west frame");
        var hint = InventoryModule.wrench(world, x, y, z);
        test.expect(hint != null && "circuitry.module.harvest".equals(hint.getMessageId()) && WHEAT.equals(selected())
                && Inspector.inspect(world, x, y, z).stream().anyMatch(line -> line.contains("Wheat") && line.contains("F")),
            "the wrench leaves the selection intact and the Probe names the crop and F control");
        test.expect(!HarvestCrops.select(world, x, y, z, "Plant_Crop_Wheat")
                && !HarvestCrops.select(world, x, y, z, "Wheat")
                && !HarvestCrops.select(world, x, y, z, WHEAT + "_Eternal")
                && !HarvestCrops.select(world, x, y, z, "Rock_Stone")
                && MachineModule.cycle(world, x, y, z) == null && WHEAT.equals(selected()),
            "a prefix, display label, non-canonical ID, unrelated block or old cycle cannot edit the filter");
        breaker().setEnergy(CHARGE);
    }

    private static boolean opensPicker(BlockType block) {
        return block != null && block.getInteractions() != null && block.getInteractions().get(InteractionType.Use) != null
            && "circuitry.interactionHints.harvestFilter".equals(block.getInteractionHint());
    }

    private boolean untouched() {
        return !breaker().working() && breaker().output().isEmpty() && breaker().getAmount() == CHARGE
            && "StageFinal".equals(Blocks.state(world, x + 2, y, z + 1));
    }

    private void match() {
        var crop = Blocks.type(world, x + 2, y, z + 1);
        test.expect(untouched() && !HarvestCrops.matches(WHEAT, crop) && HarvestCrops.matches(CUSTOM, crop),
            "the added wheat-derived crop is distinct from wheat, even when ripe");
        pick(CUSTOM);
    }

    private void interrupt() {
        var saved = reload(HarvestCrops.at(world, x, y, z));
        test.expect(breaker().working() && CUSTOM.equals(HarvestCrops.selected(saved)),
            "the added crop begins a harvest and its exact filter survives cloning and saving");
        pick(ONION);
        test.expect(CUSTOM.equals(HarvestCrops.selected(saved)), "a later edit cannot change the saved snapshot");
    }

    private void resume() {
        test.expect(untouched(), "changing the filter before contact cancels the stroke without cost or drops");
        pick(ALL);
    }

    private void harvested() {
        var drops = Containers.stacks(breaker().output());
        test.expect(breaker().getAmount() == CHARGE - 5240 && drops.size() == 3
                && drops.stream().anyMatch(s -> s.getItemId().equals("Plant_Seeds_SelfTest") && s.getQuantity() == 3)
                && drops.stream().mapToInt(s -> s.getQuantity()).sum() == 5,
            "All harvests one whole pack crop and spends exactly one charge, got " + drops);
        breaker().setEnergy(0);
        test.expect(ModulePlacement.support(world, x + 4, y, z, CropPickerPage.ID, WEST) == WEST
                && Blocks.place(world, x + 4, y, z, CropPickerPage.ID, ModulePlacement.rotation(WEST))
                && ModulePlacement.support(world, x + 2, y, z - 1, CropPickerPage.ID, SOUTH) == SOUTH
                && Blocks.place(world, x + 2, y, z - 1, CropPickerPage.ID, ModulePlacement.rotation(SOUTH)),
            "fit filters to the east frame and directly behind the controller");
    }

    private String filterLine() {
        return Inspector.inspect(world, x + 2, y, z).stream()
            .filter(line -> line.startsWith("Harvest filter")).findFirst().orElse("");
    }

    private void probeFilters() {
        pick(WHEAT);
        test.expect(HarvestCrops.select(world, x + 4, y, z, ONION)
                && HarvestCrops.select(world, x + 2, y, z - 1, CUSTOM),
            "choose distinct crops on the east frame and rear socket");
        String line = filterLine();
        test.expect(line.contains(HarvestCrops.name(WHEAT)) && line.contains(HarvestCrops.name(ONION))
                && line.contains(HarvestCrops.name(CUSTOM)),
            "the controller probe reports both frame filters and the rear filter together, got " + line);
        pick(ALL);
        line = filterLine();
        test.expect(line.contains(ALL) && !line.contains(HarvestCrops.name(ONION)) && !line.contains(HarvestCrops.name(CUSTOM)),
            "All on a frame overrides the individual filters in the controller probe");
        test.place(x + 4, y, z, "air", UP);
        test.place(x + 2, y, z - 1, "air", UP);
    }

    private CropPickerPage page(PretendPlayer player) {
        return CropPickerPage.placed(player.ref(), BlockModule.getBlockEntity(world, x, y, z));
    }

    void use(PretendPlayer player, Runnable then) {
        var ref = player.ref().getReference();
        var start = new Vector3d(ref.getStore().getComponent(ref, TransformComponent.getComponentType()).getPosition());
        Runnable finish = () -> {
            if (player.hasPage()) player.dismiss();
            player.stand(start.x, start.y, start.z);
            clear();
            then.run();
        };
        player.keepUp(true);
        player.stand(x - 1.5, y, z + .5);
        var picker = page(player);
        var crops = HarvestCrops.choices();
        if (!test.expect(picker != null && crops.size() > PAGE_SIZE, "open the fitted module through its F page")) {
            finish.run();
            return;
        }
        test.expect(CropPickerPage.placed(player.ref(), BlockModule.getBlockEntity(world, x + 2, y, z)) == null,
            "the breaker cannot open a side module's picker");
        bindings(player, picker);
        player.open(picker);
        Crop next = crops.get(PAGE_SIZE);
        test.later(3, () -> {
            test.expect(player.hasPage() && player.seen().contains("#ChosenAll") && ALL.equals(player.text("Selected"))
                    && Integer.toString(crops.size()).equals(player.text("Count"))
                    && player.text("Page").equals("1 / " + Math.ceilDiv(crops.size(), PAGE_SIZE))
                    && player.seen().contains("#Next") && !player.seen().contains("#Previous"),
                "the player starts on the first page with All selected");
            player.click("Next");
        });
        test.later(7, () -> {
            test.expect(picker.pageIndex() == 1 && player.seen().contains("#Previous") && shows(player, next),
                "the second page shows the next crop and matching item icon");
            player.click("Previous");
        });
        test.later(11, () -> {
            test.expect(picker.pageIndex() == 0 && shows(player, crops.getFirst()) && ALL.equals(selected()),
                "paging back restores the first card without changing the filter");
            player.click("Next");
        });
        test.later(15, () -> player.click("Pick0"));
        test.later(19, () -> {
            test.expect(next.id().equals(selected()) && next.name().equals(player.text("Selected"))
                    && player.seen().contains("#Chosen0"), "the first card on page two selects its exact crop");
            search(player, picker, next, finish);
        });
    }

    /** Check the events the client receives before sending any of those events back. */
    private void bindings(PretendPlayer player, CropPickerPage picker) {
        var ref = player.ref().getReference();
        var events = new UIEventBuilder();
        picker.build(ref, new UICommandBuilder(), events, ref.getStore());
        var missing = new HashSet<>(List.of("Previous", "Next", "All", BlockScreen.CLOSE));
        for (int i = 0; i < PAGE_SIZE; i++) missing.add("Pick" + i);
        boolean search = false;
        for (var event : events.getEvents()) {
            var data = BsonDocument.parse(event.data);
            if (!data.isString("Button")) continue;
            String action = data.getString("Button").getValue();
            if (!("#" + action).equals(event.selector)) continue;
            if (event.type == CustomUIEventBindingType.Activating) {
                missing.remove(action);
            } else if (event.type == CustomUIEventBindingType.ValueChanged && action.equals("Search")) {
                search = !event.locksInterface && new BsonString("#Search.Value").equals(data.get("@Value"));
            }
        }
        test.expect(search && missing.isEmpty(),
            "the picker binds live search, navigation, All, close and every crop card, missing " + missing);
    }

    private static boolean shows(PretendPlayer player, Crop crop) {
        return player.seen().contains("#Card0") && crop.name().equals(player.text("Name0"))
            && player.slots("Icon0").equals(List.of("1 " + crop.icon()));
    }

    private static void type(PretendPlayer player, String query) {
        var edit = new BsonDocument("Button", new BsonString("Search")).append("@Value", new BsonString(query));
        player.ref().getPacketHandler().handle(new CustomPageEvent(CustomPageEventType.Data, edit.toJson()));
    }

    private void search(PretendPlayer player, CropPickerPage picker, Crop previous, Runnable finish) {
        String id = previous.id().equals(ONION) ? WHEAT : ONION;
        String query = id.equals(ONION) ? "oNIon" : "wHEat";
        player.keepUp(false);
        type(player, query);
        player.click("Pick0"); // Still a click on the old page, before any new cards have been drawn.
        test.later(2, () -> {
            test.expect(picker.visibleCrops().size() == 1 && previous.id().equals(selected()),
                "the server has filtered while the previous page is still visible to the visitor");
            player.click("Pick0"); // Now in flight while the result update is still unconfirmed.
            player.keepUp(true);
        });
        test.later(4, () -> {
            var shown = picker.visibleCrops();
            test.expect(picker.pageIndex() == 0 && picker.query().equals(query) && shown.size() == 1
                    && shown.getFirst().id().equals(id) && shows(player, shown.getFirst())
                    && !player.seen().contains("#Card1") && previous.id().equals(selected()),
                "typing filters the visible cards, discards an old click and preserves the selected crop");
            player.click("Pick0");
        });
        test.later(8, () -> {
            test.expect(id.equals(selected()) && HarvestCrops.name(id).equals(player.text("Selected"))
                    && player.seen().contains("#Chosen0"), "picking a search result immediately updates the fitted module");
            type(player, "missing".repeat(20));
        });
        test.later(12, () -> {
            test.expect(picker.query().length() == 64 && picker.visibleCrops().isEmpty()
                    && player.seen().contains("#NoResults") && !player.seen().contains("#Card0"),
                "long queries are bounded and empty results hide every previous card");
            player.click("Pick0");
            player.click("Pick-1");
        });
        test.later(16, () -> {
            test.expect(id.equals(selected()), "hidden and invalid cards cannot change the crop");
            player.click("All");
        });
        test.later(20, () -> {
            test.expect(ALL.equals(selected()) && player.seen().contains("#ChosenAll"),
                "All is available even when the search has no results");
            type(player, "");
        });
        test.later(24, () -> {
            test.expect(picker.visibleCrops().size() == PAGE_SIZE && !player.seen().contains("#NoResults"),
                "clearing search restores the first page");
            type(player, "Corn");
        });
        test.later(28, () -> pick(CUSTOM)); // Another operator edits the module while this viewer is searching.
        test.later(32, () -> {
            test.expect(HarvestCrops.name(CUSTOM).equals(player.text("Selected")) && !player.seen().contains("#ChosenAll")
                    && picker.query().equals("Corn") && "Corn".equals(player.text("Name0")),
                "another operator's filter change reaches the open page without resetting the search");
            player.click(BlockScreen.CLOSE);
        });
        test.later(36, () -> invalidation(player, finish));
    }

    private void invalidation(PretendPlayer player, Runnable finish) {
        var reopened = page(player);
        if (!test.expect(!player.hasPage() && reopened != null, "the custom close button allows a fresh visit")) {
            finish.run();
            return;
        }
        player.open(reopened);
        test.later(4, () -> {
            int card = reopened.visibleCrops().stream().map(Crop::id).toList().indexOf(CUSTOM);
            test.expect(HarvestCrops.name(CUSTOM).equals(player.text("Selected")) && reopened.query().isEmpty()
                    && card >= 0 && player.seen().contains("#Chosen" + card),
                "the module remembers the choice and reveals its marked card with a fresh search");
            player.stand(x + 13.5, y, z + .5);
            player.click("All");
        });
        test.later(9, () -> {
            test.expect(!player.hasPage() && CUSTOM.equals(selected()) && page(player) == null,
                "walking out of reach closes the picker and rejects late edits and reopening");
            player.stand(x - 1.5, y, z + .5);
            var old = page(player);
            if (!test.expect(old != null, "coming back into reach reopens the picker")) {
                finish.run();
                return;
            }
            player.open(old);
            replace(player, finish);
        });
    }

    private void replace(PretendPlayer player, Runnable finish) {
        var original = HarvestCrops.at(world, x, y, z);
        test.later(4, () -> {
            player.click("Pick0");
            test.place(x, y, z, "air", UP);
            fit();
        });
        test.later(12, () -> {
            test.expect(!player.hasPage() && HarvestCrops.at(world, x, y, z) != original && ALL.equals(selected()),
                "a replacement head rejects the previous page's click and starts with its own filter");
            finish.run();
        });
    }
}
