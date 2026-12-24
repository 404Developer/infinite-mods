package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.circuitry.machine.BiomassMeal;
import com.hytaleinfinite.circuitry.machine.CompostBin;
import com.hytaleinfinite.circuitry.machine.HarvestLoot;
import com.hytaleinfinite.circuitry.machine.JungleFruit;
import java.util.List;
import org.joml.Vector3i;

record CompostBinTests(SelfTest test, World world, int x, int y, int z) {
    private static final ItemStack BUNDLE = new ItemStack("Circuitry_Packed_Wheat");
    private static final ItemStack BLOCK = new ItemStack("Circuitry_Biomass_Block");
    private static final ItemStack MANGO = new ItemStack("Plant_Fruit_Mango");
    private static final ItemStack BIOMASS = new ItemStack("Circuitry_Biomass");

    private CompostBin bin() { return CompostBin.at(world, x, y, z); }

    int schedule() {
        int second = world.getTps();
        test.step(2, () -> test.place(x, y, z, CompostBin.ID, Direction.UP));
        test.step(7, this::feed);
        test.step(7 + second / 2, this::reload);
        test.step(5 + second, () -> test.expect(bin().stage() == 7, "the restored compost is still ripening before one second"));
        test.step(10 + second, this::collect);
        test.step(14 + second, () -> {
            test.expect(Blocks.DEFAULT_STATE.equals(Blocks.state(world, x, y, z)), "harvesting resets the compost bed and gauge");
            test.place(x, y, z, "air", Direction.UP);
        });
        return 16 + second;
    }

    private void feed() {
        harvest();
        var up = ItemLookup.find(world, x, y, z, Direction.UP);
        var down = ItemLookup.find(world, x, y, z, Direction.DOWN);
        if (!test.expect(bin() != null && up != null && down != null && up.canInsert() && !up.canExtract()
                && !down.canInsert() && down.canExtract() && ItemLookup.find(world, x, y, z, Direction.SOUTH) == null,
            "the bin takes ingredients above and gives one dose below")) return;
        test.expect(CompostBin.chance(BUNDLE) == 100 && CompostBin.chance(BLOCK) == 100
                && CompostBin.chance(MANGO) == 65 && CompostBin.chance(BIOMASS) == 30, "compost rates cover four production materials");
        for (String crop : List.of("Aubergine", "Carrot", "Cauliflower", "Chilli", "Corn", "Cotton", "Lettuce",
                "Onion", "Potato", "Pumpkin", "Rice", "Tomato", "Turnip", "Wheat")) {
            var produce = new ItemStack("Plant_Crop_" + crop + "_Item");
            var seed = new ItemStack("Plant_Seeds_" + crop);
            test.expect(CompostBin.chance(produce) == 65 && CompostBin.chance(seed) == 30
                    && up.insert(produce, true) == 1 && up.insert(seed, true) == 1, "both harvested " + crop + " and its seed can compost");
        }
        test.expect(up.insert(new ItemStack("Plant_Seeds_Wheat_Eternal"), false) == 0
                && up.insert(new ItemStack("Ingredient_Bar_Iron"), false) == 0
                && up.insert(BLOCK.withMetadata("Label", Codec.STRING, "Saved"), false) == 0
                && up.insert(MANGO, true) == 1 && bin().empty() && down.extract(1, s -> true, false) == null,
            "previews, marked ingredients, eternal seeds and non-crops never consume a layer");
        test.expect(up.insert(BIOMASS.withQuantity(5), false) == 1 && bin().stage() == 1,
            "one low-odds ingredient always starts an empty bed");
        for (int i = 2; i <= 7; i++) {
            test.expect(up.insert(i % 2 == 0 ? BUNDLE : BLOCK, false) == 1 && bin().stage() == i
                && SignalReadings.read(world, x, y, z, SignalReadings.Kind.AUTO).level() == i,
                "bundles and packed biomass reliably fill layer " + i);
        }
        test.expect(up.insert(BUNDLE, false) == 0 && down.extract(1, s -> true, false) == null, "a full bin needs time before harvest");
    }

    private void harvest() {
        var jungle = BlockType.getAssetMap().getAsset("Plant_Leaves_Jungle");
        var oak = BlockType.getAssetMap().getAsset("Plant_Leaves_Oak");
        var leaves = HarvestLoot.inspect(jungle, false, 3);
        var plain = HarvestLoot.inspect(oak, false, 3);
        var intact = HarvestLoot.single(jungle.getId(), 0);
        test.expect(leaves != null && leaves.jungle() && plain != null && !plain.jungle() && !intact.jungle()
            && intact.roll().equals(List.of(new ItemStack(jungle.getId()))) && leaves.maximum().contains(MANGO)
            && leaves.maximum().stream().anyMatch(s -> "Ingredient_Fibre".equals(s.getItemId())),
            "only broken jungle leaves can give a mango alongside fibre, never an intact specimen");
        test.expect(leaves != null && !leaves.reserve(ContainerPort.of(new SimpleItemContainer((short) 1)), id -> false)
            && leaves.reserve(ContainerPort.of(new SimpleItemContainer((short) 2)), id -> false)
            && leaves.reserve(ContainerPort.of(new SimpleItemContainer((short) 1)), MANGO.getItemId()::equals),
            "a blocked machine reserves both possible outputs before rolling, respecting a mango void");
        test.expect(JungleFruit.oneIn(0) == 200 && JungleFruit.oneIn(1) == 180 && JungleFruit.oneIn(2) == 160
            && JungleFruit.oneIn(3) == 120 && JungleFruit.oneIn(4) == 40 && JungleFruit.oneIn(255) == 40,
            "the jungle fruit rate improves at four ranks and remains capped");
        var food = BIOMASS.getItem();
        test.expect("Root_Secondary_Consume_Food_T1".equals(food.getInteractions().get(InteractionType.Secondary))
            && food.getInteractionVars().containsKey("Effect"), "raw biomass uses the timed food interaction and its own effects");
    }

    @SuppressWarnings("unchecked")
    private void reload() {
        var block = BlockModule.getBlockEntity(world, x, y, z);
        var type = (ComponentType<ChunkStore, CompostBin>) ChunkStore.REGISTRY.getData().getComponentType("CircuitryCompostBin");
        var stale = ItemLookup.find(world, x, y, z, Direction.DOWN);
        var encoded = CompostBin.CODEC.encode(bin(), new ExtraInfo()).asDocument();
        double remaining = encoded.getNumber("Seconds").doubleValue();
        var restored = CompostBin.CODEC.decode(encoded, new ExtraInfo()).clone();
        block.getStore().putComponent(block, type, restored);
        test.expect(bin() == restored && restored.stage() == 7 && Math.abs(remaining - .5) < .1
                && "Stage7".equals(Blocks.state(world, x, y, z)) && stale.extract(1, s -> true, false) == null,
            "half-ripe compost keeps its fractional timer and display through save, load and clone · " + remaining);
    }

    private void collect() {
        var down = ItemLookup.find(world, x, y, z, Direction.DOWN);
        var dose = down.extract(1, s -> true, true);
        test.expect(bin().stage() == 8 && "Stage8".equals(Blocks.state(world, x, y, z))
                && SignalReadings.read(world, x, y, z, SignalReadings.Kind.PROGRESS).level() == 8
                && !ItemStack.isEmpty(dose) && "Tool_Fertilizer".equals(dose.getItemId()) && dose.getDurability() == 1,
            "a ripe bed signals eight and previews a single native dose");
        test.expect(down.extract(0, s -> true, false) == null && down.extract(1, s -> false, false) == null
            && bin().stage() == 8 && bin().port(Direction.UP).insert(MANGO, false) == 0,
            "filters, empty withdrawals and extra feeds cannot spoil ready fertilizer");
        var got = down.extract(20, s -> down.extract(1, t -> true, false) == null, false);
        test.expect(got != null && got.equals(dose) && bin().empty() && down.extract(1, s -> true, false) == null,
            "a recursive filter and a second pipe cannot take the same dose twice");
    }

    void hand(PretendPlayer visitor, InventoryComponent.Hotbar bar, short slot, Runnable done) {
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var user = store.getComponent(ref, Player.getComponentType());
        var previous = user.getGameMode();
        if (previous != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        var hand = bar.getInventory();
        var pos = new Vector3i(x, y, z);
        test.place(x, y, z, CompostBin.ID, Direction.UP);
        test.later(4, () -> {
            hand.setItemStackForSlot(slot, MANGO.withQuantity(2), false);
            visitor.stand(x + 13, y, z);
            test.expect(!CompostBin.use(world, store, ref, pos), "composting refuses a distant hand");
            visitor.stand(x + .5, y, z + 2.5);
            var guard = MachinePermissions.register(c -> c.kind() == MachinePermissions.Kind.USE && CompostBin.ID.equals(c.action())
                ? MachinePermissions.Decision.DENY : MachinePermissions.Decision.PASS);
            try {
                test.expect(!CompostBin.use(world, store, ref, pos) && bin().empty() && hand.getItemStack(slot).getQuantity() == 2,
                    "a protected compost bin refuses the fruit without spending");
            } finally {
                guard.close();
            }
            test.expect(CompostBin.use(world, store, ref, pos) && hand.getItemStack(slot).equals(MANGO) && bin().stage() == 1,
                "a nearby visitor spends one mango to start the compost bed");
            for (int i = 0; i < 6; i++) bin().port(Direction.UP).insert(BUNDLE, false);
        });
        test.later(8 + world.getTps(), () -> {
            test.expect(!CompostBin.use(world, store, ref, pos) && hand.getItemStack(slot).equals(MANGO), "harvest needs an empty hand");
            hand.removeItemStackFromSlot(slot, false);
            int[] during = { -1 };
            var listener = hand.registerChangeEvent(event -> during[0] = bin().clone().stage());
            try {
                test.expect(CompostBin.use(world, store, ref, pos) && bin().empty() && hand.getItemStack(slot).getDurability() == 1
                        && "Tool_Fertilizer".equals(hand.getItemStack(slot).getItemId()), "one dose goes into the empty hand");
                test.expect(during[0] == 0, "a snapshot during the hotbar change cannot copy a second ripe dose");
            } finally {
                listener.unregister();
            }
            var effects = store.getComponent(ref, EffectControllerComponent.getComponentType());
            int poison = EntityEffect.getAssetMap().getIndex("Poison_T1");
            boolean clear = !effects.hasEffect(poison);
            test.expect(clear && !BiomassMeal.apply(ref, store, 60) && !effects.hasEffect(poison)
                    && BiomassMeal.apply(ref, store, 59) && effects.hasEffect(poison)
                    && effects.getActiveEffects().get(poison).getRemainingDuration() == 5,
                "raw biomass has a sixty percent risk of five timed seconds of poison");
            if (clear && effects.hasEffect(poison)) effects.removeEffect(ref, poison, store);
            if (previous != GameMode.Adventure) Player.setGameMode(ref, previous, store);
            test.place(x, y, z, "air", Direction.UP);
            done.run();
        });
    }
}
