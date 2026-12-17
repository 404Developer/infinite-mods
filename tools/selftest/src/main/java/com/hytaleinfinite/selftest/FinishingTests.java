package com.hytaleinfinite.selftest;

import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.Deployer;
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
        test.step(135, this::clear);
        return 140;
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
                Blocks.place(world, at.x, at.y, at.z, "air", UP);
                if (ItemStack.isEmpty(old)) bar.removeItemStackFromSlot(slot);
                else bar.setItemStackForSlot(slot, old, false);
                if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
                visitor.stand(before.x, before.y, before.z);
                head.setRotation(rotation);
                then.run();
            });
        });
    }
}
