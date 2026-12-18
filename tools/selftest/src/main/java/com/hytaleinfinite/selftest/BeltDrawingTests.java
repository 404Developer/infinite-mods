package com.hytaleinfinite.selftest;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.belt.Belt;
import com.hytaleinfinite.kinetic.belt.BeltBuilder;
import com.hytaleinfinite.kinetic.belt.Belts;
import com.hytaleinfinite.kinetic.blueprint.BlueprintStation;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.*;

record BeltDrawingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String SHAFT = "Kinetic_Shaft";
    private static Vector3i forbidden;
    private static boolean blocked;

    static final class Protection extends EntityEventSystem<EntityStore, PlaceBlockEvent> {
        Protection() { super(PlaceBlockEvent.class); }
        @Override public Query<EntityStore> getQuery() { return PlayerRef.getComponentType(); }
        @Override public void handle(int i, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                                     @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull PlaceBlockEvent event) {
            if (forbidden != null && forbidden.equals(event.getTargetBlock()) && event.getItemInHand() != null
                    && BeltBuilder.ITEM.equals(event.getItemInHand().getItemId())) {
                event.setCancelled(true);
                blocked = true;
            }
        }
    }

    void run(PretendPlayer visitor, Runnable then) {
        var actor = visitor.ref().getReference();
        var store = actor.getStore();
        var mode = store.getComponent(actor, Player.getComponentType()).getGameMode();
        if (mode == GameMode.Creative) Player.setGameMode(actor, GameMode.Adventure, store);
        visitor.stand(x + .5, y + 1, z + 2.5);
        for (int i : new int[]{0, 2, 4}) test.place(x - 2, y, z + i, SHAFT, EAST);
        var start = new Vector3i(x - 2, y, z);
        var end = new Vector3i(start).add(0, 0, 4);
        BeltBuilder.build(world, BeltBuilder.plan(world, start, end));
        var cargo = new ItemStack("Ingredient_Bar_Iron", 7);
        test.place(x, y, z, "Kinetic_Blueprint_Printer", UP);
        var at = new Vector3i(x, y, z);
        test.later(4, () -> {
            test.expect(Belts.use(world, x - 2, y, z + 2, cargo, new ArrayList<>()) == 7, "load seven bars on the source belt");
            test.expect(BlueprintStation.survey(world, start, new Vector3i(end).add(0, 0, -1)) == null
                && BlueprintStation.survey(world, new Vector3i(start).add(0, 0, 1), end) == null,
                "the survey must include both ends of a belt");
            var sheet = BlueprintStation.survey(world, start, end);
            var printer = BlueprintStation.at(world, x, y, z);
            if (!test.expect(sheet != null && printer != null && printer.accepts(0, sheet), "save a five-block belt with an intermediate pulley")) {
                Player.setGameMode(actor, mode, store);
                then.run();
                return;
            }
            var supply = printer.inventory();
            supply.setItemStackForSlot((short) 0, sheet);
            supply.setItemStackForSlot((short) 1, new ItemStack(SHAFT, 3));
            supply.setItemStackForSlot((short) 2, new ItemStack(BeltBuilder.ITEM));
            supply.setItemStackForSlot((short) 3, new ItemStack(BlueprintStation.POWDER));
            printer.configure(world, at, new int[]{1, 1, 3, 0, 5});
            test.expect(printer.total() == 4 && printer.materials().size() == 2
                && printer.materials().stream().allMatch(row -> row.needed() == row.available()),
                "three shafts and one connector cover all five segments including the pulley · " + printer.materials());
            java.util.function.Consumer<String> click = key -> printer.click(world, x, y, z, visitor.ref(), key);
            click.accept("Preview");
            test.later(4, () -> {
                var ghost = visitor.blueprint;
                test.expect(ghost != null && ghost.blocksChange.length == 5, "project the entire turned belt, including both spans");
                Blocks.place(world, x + 4, y, z + 5, "Rock_Stone", UP);
                click.accept("Print");
                test.expect(!printer.running() && printer.status().contains("Blocked belt") && printer.shots() == 0,
                    "a blocked middle segment cancels the job before any shafts are spent · " + printer.status());
                Blocks.place(world, x + 4, y, z + 5, "air", UP);
            });
            test.later(10, () -> {
                blocked = false;
                forbidden = new Vector3i(x + 4, y, z + 5);
                click.accept("Preview");
                click.accept("Print");
            });
            test.later(82, () -> {
                forbidden = null;
                test.expect(blocked && !printer.running() && printer.progress() == 3 && printer.shots() == 397
                    && new ItemStack(BeltBuilder.ITEM).equals(supply.getItemStack((short) 2))
                    && Belts.at(world, x + 7, y, z + 5) == null && Belts.at(world, x + 5, y, z + 5) == null,
                    "a denied belt segment leaves all paid shafts in place and refunds the connector · " + printer.status());
                click.accept("Preview");
                test.expect(printer.materials().stream().allMatch(row -> row.needed() == (row.item().equals(SHAFT) ? 0 : 1)),
                    "the retry reuses the three existing shafts");
                click.accept("Print");
            });
            test.later(108, () -> {
                boolean complete = true;
                for (int i = 0; i < 5; i++) {
                    var belt = Belts.at(world, x + 7 - i, y, z + 5);
                    complete &= belt != null && belt.index() == i && belt.length() == 5
                        && (belt.kind() == Belt.Kind.PULLEY) == (i == 2);
                }
                test.expect(complete && printer.shots() == 396 && printer.contents().size() == 1 && !printer.running(),
                    "the turned and mirrored line runs west through its single pulley for one more shot · " + printer.status());
                test.expect(Belts.things(world, x - 2, y, z).equals(List.of(cargo))
                    && Belts.things(world, x + 7, y, z + 5).isEmpty(), "cargo stays on the original belt only");
                click.accept("Preview");
                test.expect(printer.materials().stream().allMatch(row -> row.needed() == 0), "a finished belt costs nothing on a repeat preview");
                click.accept("Stop");
                Player.setGameMode(actor, mode, store);
                then.run();
            });
        });
    }
}
