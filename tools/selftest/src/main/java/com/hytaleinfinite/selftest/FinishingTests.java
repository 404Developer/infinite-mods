package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.logistics.Depots;
import com.hytaleinfinite.kinetic.workshop.CasingWork;
import com.hytaleinfinite.kinetic.workshop.WorkshopAim;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import java.util.List;
import org.joml.Vector3d;
import org.joml.Vector3i;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

record FinishingTests(SelfTest test, World world, int x, int y, int z) {
    private static final String OAK = "Wood_Oak_Trunk";
    private static final String PLATE = "Kinetic_Plate_Iron";
    private static final List<String> TOOLS = CasingWork.FINISHES.keySet().stream().sorted().toList();

    int schedule() {
        test.step(1, this::clear);
        test.step(6, this::build);
        test.step(10, this::load);
        test.step(130, this::check);
        var returned = new SimpleItemContainer((short) 64);
        test.step(131, () -> {
            // Dismantle the deployers but leave a floor under the drops while the item index catches up.
            for (int i = 0; i <= TOOLS.size(); i++) {
                Blocks.place(world, x + i * 3, y + 3, z, "air", UP);
            }
        });
        for (int at = 132; at <= 142; at++) test.step(at, () -> recoverTools(returned));
        test.step(142, () -> {
            checkTools(returned);
            clear();
        });
        test.step(143, this::tables);
        test.step(148, this::feed);
        test.step(273, this::cases);
        test.step(280, this::clear);
        var copper = new CopperTests(test, world, x, y, z);
        test.step(285, copper::build);
        test.step(290, copper::start);
        test.step(439, copper::check);
        test.step(444, this::clear);
        return 449;
    }

    private void clear() {
        for (int i = 0; i <= TOOLS.size(); i++) for (int h = 5; h >= 0; h--) {
            Blocks.place(world, x + i * 3, y + h, z, "air", UP);
        }
    }

    private void build() {
        for (int i = 0; i <= TOOLS.size(); i++) {
            int u = x + i * 3;
            test.place(u, y, z, "Soil_Dirt", UP);
            test.place(u, y + 1, z, i == 1 ? "Wood_Stripped_Deco" : OAK, UP);
            if (i != 1 && i < TOOLS.size()) test.expect(Blocks.setState(world, u, y + 1, z, "Stripped"),
                "set the stripped log state in lane " + i);
            test.place(u, y + 3, z, Deployer.BLOCK, UP);
            test.place(u, y + 4, z, "Kinetic_Creative_Motor", DOWN);
            KineticSource.set(world, u, y + 4, z, 0);
        }
    }

    private void load() {
        for (int i = 0; i <= TOOLS.size(); i++) {
            int u = x + i * 3;
            String tool = i == TOOLS.size() ? PLATE : TOOLS.get(i);
            var inlet = ItemLookup.find(world, u, y + 3, z, UP);
            test.expect(inlet != null && inlet.insert(new ItemStack(tool, 2), false) == 2
                && CasingWork.ready(world, u, y + 1, z) == (i < TOOLS.size()), "check casing target for " + tool);
            KineticSource.set(world, u, y + 4, z, 128);
        }
    }

    private void check() {
        for (int i = 0; i <= TOOLS.size(); i++) {
            int u = x + i * 3;
            boolean bare = i == TOOLS.size();
            String tool = bare ? PLATE : TOOLS.get(i);
            String product = bare ? OAK : CasingWork.FINISHES.get(tool);
            var block = Blocks.type(world, u, y + 1, z);
            var arm = Deployer.at(world, u, y + 3, z);
            test.expect(block != null && product.equals(block.getId()) && arm != null
                && new ItemStack(tool, bare ? 2 : 1).equals(arm.hand()),
                "Deployer casing cost for " + product + " · " + (block == null ? "missing" : block.getId()));
        }
    }

    private void recoverTools(SimpleItemContainer bag) {
        DroppedItems.collect(world, new Vector3d(x - 2, y - 1, z - 2),
            new Vector3d(x + 3 * TOOLS.size() + 3, y + 7, z + 3), ContainerPort.of(bag));
    }

    private void checkTools(SimpleItemContainer bag) {
        var saved = Containers.stacks(bag);
        for (String tool : TOOLS) {
            int count = saved.stream().filter(stack -> tool.equals(stack.getItemId())).mapToInt(ItemStack::getQuantity).sum();
            test.expect(count == (PLATE.equals(tool) ? 3 : 1), "recover all spare casing supplies · " + tool + " · " + count);
        }
    }

    private static final String WOOD = "Kinetic_Stripped_Hardwood";

    private void tables() {
        var jobs = MachineRecipes.of(Deployer.BLOCK).stream()
            .filter(r -> r.getId().startsWith("Kinetic_Wrapping_")).toList();
        test.expect(jobs.size() == 66 && jobs.stream().allMatch(r ->
            r.getOutputs()[0].getItemId().equals(CasingWork.FINISHES.get(r.getInput()[1].getItemId()))),
            "all eleven saw stocks use the same six finishes as stripped logs");
        for (int i = 0; i < TOOLS.size(); i++) {
            int u = x + i * 3;
            test.place(u, y + 1, z, "Kinetic_Depot", UP);
            test.place(u, y + 3, z, Deployer.BLOCK, UP);
            test.place(u, y + 4, z, "Kinetic_Creative_Motor", DOWN);
            KineticSource.set(world, u, y + 4, z, 0);
        }
    }

    private void feed() {
        for (int i = 0; i < TOOLS.size(); i++) {
            int u = x + i * 3;
            var inlet = ItemLookup.find(world, u, y + 3, z, UP);
            var depot = ItemLookup.find(world, u, y + 1, z, UP);
            test.expect(inlet != null && inlet.insert(new ItemStack(TOOLS.get(i)), false) == 1 && depot != null
                && depot.insert(new ItemStack(WOOD, 2), false) == 2, "line up two saw blanks with one " + TOOLS.get(i));
            KineticSource.set(world, u, y + 4, z, 128);
        }
    }

    private void cases() {
        for (int i = 0; i < TOOLS.size(); i++) {
            int u = x + i * 3;
            var depot = Depots.at(world, u, y + 1, z);
            var product = new ItemStack(CasingWork.FINISHES.get(TOOLS.get(i)));
            test.expect(depot != null && new ItemStack(WOOD).equals(depot.held()) && depot.contents().contains(product),
                "one finished casing leaves one spare blank · " + product.getItemId());
        }
    }

    void use(PretendPlayer visitor, Runnable then) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var player = store.getComponent(ref, Player.getComponentType());
        var before = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var rotation = new Rotation3f(head.getRotation());
        var mode = player.getGameMode();
        var bar = hotbar.getInventory();
        short slot = hotbar.getActiveSlot();
        var old = bar.getItemStack(slot);
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        visitor.stand(x + 9.5, y + 1, z + .5);
        head.setRotation(new Rotation3f());
        test.later(world.getTps() + 2, () -> {
            var ray = new Vector3d(BlockHit.eye(store, ref)).fma(3.2, new Vector3d(head.getDirection()).normalize());
            var at = new Vector3i((int) Math.floor(ray.x), (int) Math.floor(ray.y), (int) Math.floor(ray.z));
            test.place(at.x, at.y, at.z, OAK, UP);
            bar.setItemStackForSlot(slot, new ItemStack(PLATE, 3), false);
            test.expect(at.equals(WorkshopAim.find(world, ref, 6)) && !WorkshopUse.activate(world, visitor.ref())
                && new ItemStack(PLATE, 3).equals(bar.getItemStack(slot)), "a hand leaves the bark and plate alone");
            test.expect(Blocks.setState(world, at.x, at.y, at.z, "Stripped"), "strip the hand target");
            test.later(world.getTps() / 2 + 2, () -> {
                test.expect(WorkshopUse.activate(world, visitor.ref()) && new ItemStack(PLATE, 2).equals(bar.getItemStack(slot))
                    && "Kinetic_Steel_Casing".equals(Blocks.type(world, at.x, at.y, at.z).getId()),
                    "hand casing transforms only the targeted log and consumes one of three plates");
                test.place(at.x, at.y, at.z, "Kinetic_Depot", UP);
                test.later(world.getTps() / 2 + 2, () -> {
                    var depot = Depots.at(world, at.x, at.y, at.z);
                    test.expect(depot != null && depot.port(UP).insert(new ItemStack(WOOD, 2), false) == 2
                        && WorkshopUse.activate(world, visitor.ref()) && new ItemStack(PLATE).equals(bar.getItemStack(slot))
                        && new ItemStack(WOOD).equals(depot.held()) && depot.contents().contains(new ItemStack("Kinetic_Steel_Casing")),
                        "a hand also wraps one of two saw blanks on the depot");
                    Blocks.place(world, at.x, at.y, at.z, "air", UP);
                    new FireboxTests(test, world, at.x, at.y, at.z).use(visitor);
                    if (ItemStack.isEmpty(old)) bar.removeItemStackFromSlot(slot);
                    else bar.setItemStackForSlot(slot, old, false);
                    if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
                    visitor.stand(before.x, before.y, before.z);
                    head.setRotation(rotation);
                    new PolishingTests(test, world, x, y, z).use(visitor,
                        () -> new BacktankTests(test, world, x + 9, y + 2, z + 4).use(visitor, then));
                });
            });
        });
    }
}
