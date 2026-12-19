package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.BlockBreaking;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.assembly.Deployer;
import com.hytaleinfinite.kinetic.assembly.Deployers;
import com.hytaleinfinite.kinetic.mobile.MiningStroke;
import com.hytaleinfinite.kinetic.mobile.WorkshopDrops;
import java.util.List;
import org.joml.Vector3d;

import static com.hytaleinfinite.api.world.Direction.DOWN;
import static com.hytaleinfinite.api.world.Direction.UP;

/** Uses the assembly yard after the canister and lever stations have cleared. */
record DeployerStrikeTests(SelfTest test, World world, int x, int y, int z) {
    private static final String STONE = "Rock_Stone", PICK = "Tool_Pickaxe_Iron";
    private static final String METAL = "Metal_Goblin_Iron";
    private static final String AXE = "Tool_Hatchet_Iron", SWORD = "Weapon_Sword_Iron";

    int schedule(int start) {
        test.step(start, this::build);
        test.step(start + 7, this::load);
        test.step(start + 132, this::check);
        return start + 133;
    }

    private static final int BLADE = 1, BARE = 5, STICK = 9, FILTERED = 13;

    private void build() {
        for (int i : new int[]{BARE, STICK, FILTERED, BLADE}) {
            test.place(x + i, y, z + 6, STONE, UP);
            test.place(x + i, y + 1, z + 6, "Soil_Dirt", UP);
            test.place(x + i, y + 3, z + 6, Deployer.BLOCK, UP);
            test.place(x + i, y + 4, z + 6, "Kinetic_Creative_Motor", DOWN);
        }
        for (int i : new int[]{3, 7, 11, 15, 19}) {
            test.place(x + i, y, z + 6, STONE, UP);
            if (i != 19) test.place(x + i, y + 1, z + 6, STONE, UP);
            test.place(x + i, y + 3, z + 6, Deployer.BLOCK, UP);
            test.place(x + i, y + 4, z + 6, "Kinetic_Creative_Motor", DOWN);
        }
        for (var d : Direction.ALL) if (d.dy == 0) {
            test.place(x + 19 + d.dx, y + 1, z + 6 + d.dz, STONE, UP);
            test.place(x + 19 + d.dx, y + 2, z + 6 + d.dz, STONE, UP);
        }
    }

    private Deployer arm(int i) { return Deployer.at(world, x + i, y + 3, z + 6); }

    private void load() {
        for (int i : new int[]{BARE, STICK, FILTERED, BLADE}) {
            test.expect(Deployers.toggleMode(world, x + i, y + 3, z + 6), "set the hand over soil to strike at " + i);
            KineticSource.set(world, x + i, y + 4, z + 6, 256);
        }
        var plain = new ItemStack("Ingredient_Stick");
        var dirt = Blocks.type(world, x + BARE, y + 1, z + 6);
        test.expect(BlockBreaking.canPunch(dirt, null) && BlockBreaking.canPunch(dirt, plain)
            && BlockBreaking.canPunch(dirt, new ItemStack(SWORD))
            && !BlockBreaking.canPunch(dirt, new ItemStack(SWORD).withMaxDurability(20).withDurability(0)),
            "an improvised tool gets only the bare-hand gathering profile and a broken blade cannot work");
        test.expect(arm(BLADE).insert(new ItemStack(SWORD).withMaxDurability(20).withDurability(20), false) == 1,
            "use a sword as an improvised hand over soil");
        test.expect(arm(STICK).insert(plain, false) == 1
            && Deployers.filter(world, x + FILTERED, y + 3, z + 6, new ItemStack(PICK)),
            "load an improvised hand and leave another waiting for the requested pick");
        for (int i : new int[]{3, 7, 11, 15, 19}) {
            var tool = new ItemStack(i == 7 ? AXE : i == 19 ? SWORD : PICK, 1).withMaxDurability(20)
                .withDurability(i == 11 ? 1 : 20);
            test.expect(Deployers.toggleMode(world, x + i, y + 3, z + 6) && arm(i).punching()
                    && arm(i).insert(new ItemStack("Ingredient_Stick", 3), true) == 1
                    && arm(i).insert(tool, false) == 1, "switch to strike and load " + tool.getItemId() + " at " + i);
            KineticSource.set(world, x + i, y + 4, z + 6, i == 15 ? 48 : 256);
        }
        var saved = Deployer.CODEC.decode(Deployer.CODEC.encode(arm(3), new ExtraInfo()), new ExtraInfo());
        test.expect(saved.punching() && saved.clone().punching() && arm(3).hand().equals(saved.hand()),
            "strike mode saves with the loaded tool");
        var target = Blocks.type(world, x + 3, y + 1, z + 6);
        float pick = MiningStroke.swings(target, arm(3).hand());
        float axe = MiningStroke.swings(target, arm(7).hand());
        float bare = MiningStroke.swings(dirt, null);
        test.expect(Math.abs(pick - 3.2f) < .01 && Math.abs(axe - 3.2f) < .01
                && bare > 0 && MiningStroke.swings(dirt, new ItemStack(SWORD)) == bare,
            "sixteen mining ticks use each native swing time · " + pick + " pick, " + axe + " axe, " + bare + " bare");
        test.expect(BlockBreaking.effective(target, arm(3).hand()) && BlockBreaking.effective(target, arm(7).hand())
                && !BlockBreaking.effective(com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType.getAssetMap()
                    .getAsset(METAL), arm(3).hand()), "both tools can chip stone and the pick rejects an incorrect metal spec");
        test.when(() -> arm(7).hand().getDurability() < 20, 35, () -> {
            KineticSource.set(world, x + 7, y + 4, z + 6, 0);
            long partial = BlockPos.pack(x + 7, y + 1, z + 6);
            test.expect(!BlockMotion.intact(world, partial) && BlockMotion.movable(world, partial) && BlockMotion.cuttable(world, partial),
                "a cracked block can move with its damage or take another blow");
        });
        var full = new SimpleItemContainer((short) 10);
        for (short i = 0; i < 10; i++) full.setItemStackForSlot(i, new ItemStack("Ingredient_Stick", 1), false);
        test.expect(!WorkshopDrops.strike(world, BlockPos.pack(x + 3, y + 1, z + 6), DOWN,
            arm(3).hand(), ContainerPort.of(full), true), "ten occupied slots leave no room for stone drops");
        // Load the real arm with ten saved output stacks, including room to merge this exact drop.
        full.setItemStackForSlot((short) 0, new ItemStack("Rock_Stone_Cobble", 1), false);
        var loaded = Deployer.CODEC.encode(arm(3), new ExtraInfo()).asDocument();
        loaded.put("Returns", SimpleItemContainer.CODEC.encode(full, new ExtraInfo()));
        Deployer.CODEC.decode(loaded, arm(3), new ExtraInfo());
        test.later(18, () -> {
            var arm = arm(3);
            test.expect(arm.products().size() == 10 && arm.hand().getDurability() == 20
                    && KineticNetworks.of(world).stroke(x + 3, y + 3, z + 6) < 0,
                "ten saved outputs pause the actual hand even when its next drop could stack");
            var supply = arm.hand();
            test.expect(Deployers.filter(world, x + 3, y + 3, z + 6, arm(7).hand())
                    && supply.equals(arm.extract(1, s -> PICK.equals(s.getItemId()), true))
                    && arm.hand().equals(supply), "a changed sample exposes only the excluded tool in a simulated pull");
            var port = ItemLookup.find(world, x + 3, y + 3, z + 6, UP);
            test.expect(port.extract(1, s -> "Rock_Stone_Cobble".equals(s.getItemId()), false) != null
                    && arm.products().size() == 9, "one extracted return opens one output slot");
            test.later(16, () -> {
                test.expect(supply.equals(arm.hand()) && supply.equals(port.extract(1, s -> PICK.equals(s.getItemId()), false))
                        && arm.hand() == null, "an excluded pick stays intact until a machine retrieves it");
                for (int i = 0; i < 9; i++) port.extract(64, s -> "Ingredient_Stick".equals(s.getItemId()), false);
                test.expect(Deployers.filter(world, x + 3, y + 3, z + 6, supply) && arm.insert(supply, false) == 1
                        && port.extract(1, s -> true, false) == null,
                    "a matching replacement stays in the hand and the cleared machine can resume");
            });
        });
        DroppedItems.drop(world, x + 3.5, y + 2.1, z + 6.5, new ItemStack("Ingredient_Bar_Iron", 1));
        test.when(() -> KineticNetworks.of(world).stroke(x + 15, y + 3, z + 6) >= 0, 20, () -> {
            test.expect(KineticNetworks.of(world).stroke(x + 15, y + 3, z + 6) >= 0, "first pick stroke in flight");
            Blocks.place(world, x + 15, y + 1, z + 6, METAL, UP);
        });
        var store = world.getEntityStore().getStore();
        var result = NPCPlugin.get().spawnNPC(store, "Chicken", null, new Vector3d(x + 19.5, y + 1.01, z + 6.5), new Rotation3f());
        if (!test.expect(result != null && result.first().isValid(), "spawn a native melee target")) return;
        var npc = result.first();
        var stats = store.getComponent(npc, EntityStatMap.getComponentType());
        int hp = DefaultEntityStatTypes.getHealth();
        float before = stats.get(hp).get();
        test.when(() -> arm(19).hand().getDurability() < 20, 65, () -> {
            test.later(2, () -> {
                test.expect(arm(19).hand().getDurability() == 19 && (!npc.isValid() || stats.get(hp).get() < before),
                    "one sword stroke damages the creature and costs one use");
                if (npc.isValid()) store.removeEntity(npc, RemoveReason.REMOVE);
            });
        });
    }

    private void check() {
        for (int i : new int[]{BARE, STICK, BLADE}) {
            var type = Blocks.type(world, x + i, y + 1, z + 6);
            boolean cleared = Blocks.isClear(type);
            test.expect(cleared ? !arm(i).products().isEmpty()
                    : !BlockMotion.intact(world, BlockPos.pack(x + i, y + 1, z + 6)),
                "unarmed gathering changes the real soil at " + i + " · " + type.getId() + " · " + arm(i).products());
        }
        test.expect(arm(BLADE).hand().getDurability() < 20, "using the blade on dirt spends durability");
        test.expect(new ItemStack("Ingredient_Stick").equals(arm(STICK).hand()) && arm(BARE).hand() == null
                && "Soil_Dirt".equals(Blocks.type(world, x + FILTERED, y + 1, z + 6).getId())
                && BlockMotion.intact(world, BlockPos.pack(x + FILTERED, y + 1, z + 6)),
            "striking leaves the stick intact and a missing filtered tool holds the other hand");
        test.expect(Blocks.isClear(Blocks.type(world, x + 3, y + 1, z + 6)) && arm(3).hand().getDurability() == 19
                && arm(3).products().equals(List.of(new ItemStack("Rock_Stone_Cobble", 1))),
            "the pick returns the actual drop and leaves unrelated iron alone, found " + arm(3).products()
                + " over " + Blocks.type(world, x + 3, y + 1, z + 6).getId() + " with " + arm(3).hand().getDurability());
        test.expect(STONE.equals(Blocks.type(world, x + 7, y + 1, z + 6).getId())
                && arm(7).hand().getDurability() < 20, "the axe chips stone at its lower power");
        var spentPort = ItemLookup.find(world, x + 11, y + 3, z + 6, UP);
        var broken = spentPort.extract(1, s -> PICK.equals(s.getItemId()), false);
        test.expect(new ItemStack("Rock_Stone_Cobble").equals(spentPort.extract(1, s -> true, false))
                && !spentPort.canExtract(), "the last use yields its drop even after routing out the spent pick");
        test.expect(broken != null && broken.isBroken() && arm(11).hand() == null,
            "an extractor takes a spent pick without a second strike");
        test.expect(METAL.equals(Blocks.type(world, x + 15, y + 1, z + 6).getId())
                && arm(15).hand().getDurability() == 20, "a replacement block cancels a pending blow, found "
                + Blocks.type(world, x + 15, y + 1, z + 6).getId() + " with " + arm(15).hand().getDurability());
        test.expect(Deployers.toggleMode(world, x + 3, y + 3, z + 6) && !arm(3).punching()
                && arm(3).extract(1, s -> PICK.equals(s.getItemId()), false) != null,
            "changing modes lets the line retrieve an incompatible tool");
        var spare = new ItemStack(PICK);
        test.expect(arm(3).insert(spare, false) == 1 && spare.equals(arm(3).extract(1, s -> PICK.equals(s.getItemId()), false)),
            "a bare pick can enter a Use hand for a station and leave through its return port");
    }
}
