package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.signal.SignalReadings;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.workshop.Backtank;
import com.hytaleinfinite.kinetic.workshop.Headgear;
import com.hytaleinfinite.kinetic.workshop.WorkshopUse;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import org.joml.Vector3d;
import org.joml.Vector3i;

record BacktankTests(SelfTest test, World world, int x, int y, int z) {
    private Backtank stand() { return Backtank.at(world, x, y, z); }
    private int air() { return stand() == null ? -1 : Headgear.air(stand().item()); }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.keepUp(true);
        // Isolate the one recovered tank from any earlier work.
        DroppedItems.collect(world, new Vector3d(x - 4, y - 6, z - 4), new Vector3d(x + 5, y + 5, z + 5),
            ContainerPort.of(new SimpleItemContainer((short) 32)));
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var stats = store.getComponent(ref, EntityStatMap.getComponentType());
        int oxygen = DefaultEntityStatTypes.getOxygen();
        var mode = store.getComponent(ref, Player.getComponentType()).getGameMode();
        float oldOxygen = stats.get(oxygen).get();
        if (mode != GameMode.Adventure) Player.setGameMode(ref, GameMode.Adventure, store);
        var armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType()).getInventory();
        var hat = armor.getItemStack(Headgear.HEAD);
        var chest = armor.getItemStack(Backtank.CHEST);
        var eye = new Vector3i();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var home = new Vector3d(store.getComponent(ref, TransformComponent.getComponentType()).getPosition());
        var look = new Rotation3f(head.getRotation());
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var before = bar.getItemStack(slot);
        if (active < 0) hotbar.setActiveSlot((byte) slot, ref, store);
        test.expect(Math.abs(900 / Backtank.rate(-256) - 9) < .1 && 900 / Backtank.rate(100) == 45
            && Backtank.rate(0) == 0, "shaft compressor follows speed in both directions");
        var display = new ItemDisplayMetadata(Message.raw("Pelican"), Message.raw("Workshop"));
        var copper = new ItemStack(Backtank.COPPER).withDurability(41).withMetadata("OwnerMark", Codec.INTEGER, 73)
            .withMetadata(ItemDisplayMetadata.KEYED_CODEC, display);
        var steel = new ItemStack(Backtank.ADAMANTITE);
        test.expect(Backtank.valid(steel) && Backtank.valid(copper) && steel.getMaxDurability() > copper.getMaxDurability()
            && Headgear.air(Headgear.charged(steel, 1000)) == 900, "two wearable tank grades with portable air");
        var first = Headgear.charged(copper, 877);
        for (int i = 0; i <= 4; i++) Blocks.place(world, x, y, z + i, "air", Direction.UP);
        Blocks.place(world, x, y - 1, z, "Rock_Stone", Direction.UP);
        Blocks.place(world, x, y, z - 1, "Rock_Stone", Direction.UP);
        Blocks.place(world, x, y + 1, z, "air", Direction.UP);
        int delay = world.getTps() + 3;
        bar.setItemStackForSlot(slot, first, false);
        test.later(delay, () -> {
            test.expect("14m 37s".equals(visitor.tools.get("AirValue")), "a backtank in hand shows its real air reserve · " + visitor.tools);
            double height = BlockHit.eye(store, ref).y - store.getComponent(ref, TransformComponent.getComponentType()).getPosition().y;
            visitor.stand(x + .5, y + .5 - height, z + 4.5);
            head.setRotation(Rotation3f.lookAt(.001, 0, -1));
            boolean placed = WorkshopUse.activate(world, visitor.ref());
            test.expect(placed && stand() != null && first.equals(stand().item()) && ItemStack.isEmpty(bar.getItemStack(slot)),
                "mount exactly one named tank by hand");
        });
        test.later(delay + 10, () -> {
            var meter = SignalReadings.read(world, x, y, z, SignalReadings.Kind.AUTO);
            test.expect(air() == 877 && meter != null && meter.level() == 14,
                "a stationary tank holds its fill and drives a comparator · " + air() + " " + meter);
            Blocks.place(world, x, y + 1, z, "Kinetic_Creative_Motor", Direction.DOWN);
            KineticSource.set(world, x, y + 1, z, -256);
            test.expect(Fluids.set(world, x, y, z, "Water_Source", 1), "submerge the mounted compressor");
        });
        int dry = delay + 10 + world.getTps();
        test.later(dry, () -> {
            var rpm = Headgear.read(world, new Vector3i(x, y, z));
            test.expect(rpm != null && Math.abs(rpm.rpm()) == 256 && air() == 877,
                "a submerged compressor retains its air without charging on a live shaft " + air());
            Fluids.set(world, x, y, z, null, 0);
        });
        int full = dry + world.getTps() + 6;
        test.later(full, () -> {
            var rpm = Headgear.read(world, new Vector3i(x, y, z));
            var meter = SignalReadings.read(world, x, y, z, SignalReadings.Kind.AUTO);
            test.expect(air() == 900 && rpm != null && Math.abs(rpm.rpm()) == 256 && rpm.used() == 1024
                && meter != null && meter.level() == 15, "4 SU per RPM fills from above without overflow · " + air() + " " + rpm);
            if (stand() != null) {
                var data = Backtank.CODEC.encode(stand(), new ExtraInfo());
                var restored = Backtank.CODEC.decode(data, new ExtraInfo());
                test.expect(restored != null && Headgear.charged(copper, 900).equals(restored.item())
                    && data.equals(Backtank.CODEC.encode(stand().clone(), new ExtraInfo())), "tank save keeps air, name, wear and custom metadata");
            }
            Blocks.place(world, x, y + 1, z, "air", Direction.UP);
            bar.setItemStackForSlot(slot, new ItemStack(Backtank.RUNE, 4), false);
            var at = new Vector3i(x, y, z);
            for (int rank = 1; rank <= 4; rank++) {
                int n = Math.min(3, rank);
                test.expect(Backtank.use(world, visitor.ref(), at) && Backtank.rank(stand().item()) == n
                    && Headgear.capacity(stand().item()) == 900 + 300 * n && bar.getItemStack(slot).getQuantity() == 4 - n
                    && air() == 900, "add 300 seconds per Capacity Rune up to three · " + rank);
            }
            var enlarged = SignalReadings.read(world, x, y, z, SignalReadings.Kind.AUTO);
            test.expect(enlarged != null && enlarged.level() == 8, "the comparator now reads a half-full tank");
            Blocks.place(world, x, y, z, "air", Direction.UP);
        });
        test.later(full + 7, () -> {
            var out = ContainerPort.of(new SimpleItemContainer((short) 3));
            int count = DroppedItems.collect(world, new Vector3d(x - 3, y - 5, z - 3), new Vector3d(x + 4, y + 4, z + 4), out);
            var item = out.extract(1, stack -> true, false);
            test.expect(count == 1 && Backtank.rank(item) == 3 && Headgear.air(item) == 900 && item.getDurability() == 41
                && Integer.valueOf(73).equals(item.getFromMetadataOrNull("OwnerMark", Codec.INTEGER))
                && "Pelican".equals(item.getFromMetadataOrNull(ItemDisplayMetadata.KEYED_CODEC).getName().getRawText()),
                "breaking the stand returns one charged chest piece · " + count);
            Blocks.place(world, x, y, z - 1, "air", Direction.UP);
            Blocks.place(world, x, y - 1, z, "air", Direction.UP);
            if (Backtank.valid(item)) {
                var charged = Headgear.charged(item, 1900);
                test.expect(Headgear.air(charged) == 1800, "rune III clamps at thirty minutes");
                armor.setItemStackForSlot(Backtank.CHEST, charged, false);
            }
            armor.setItemStackForSlot(Headgear.HEAD, Headgear.charged(new ItemStack(WorkshopKit.HELMET), 73), false);
            visitor.stand(x + .5, y, z + .5);
            var p = BlockHit.eye(store, ref);
            eye.set((int) Math.floor(p.x), (int) Math.floor(p.y), (int) Math.floor(p.z));
            test.expect(Fluids.set(world, eye.x, eye.y, eye.z, "Water_Source", 1), "submerge the tank wearer");
            stats.setStatValue(oxygen, stats.get(oxygen).getMax() / 3);
        });
        test.later(full + 10 + world.getTps(), () -> {
            var worn = armor.getItemStack(Backtank.CHEST);
            test.expect(Headgear.air(worn) >= 1798 && Headgear.air(worn) < 1800
                && Backtank.rank(worn) == 3 && Headgear.air(armor.getItemStack(Headgear.HEAD)) == 73
                && stats.get(oxygen).get() > stats.get(oxygen).getMax() / 2, "a diver breathes tank air before helmet reserves · " + Headgear.air(worn));
            Fluids.set(world, eye.x, eye.y, eye.z, null, 0);
            if (ItemStack.isEmpty(hat)) armor.removeItemStackFromSlot(Headgear.HEAD, false);
            else armor.setItemStackForSlot(Headgear.HEAD, hat, false);
            if (ItemStack.isEmpty(chest)) armor.removeItemStackFromSlot(Backtank.CHEST, false);
            else armor.setItemStackForSlot(Backtank.CHEST, chest, false);
            if (mode != GameMode.Adventure) Player.setGameMode(ref, mode, store);
            stats.setStatValue(oxygen, oldOxygen);
            if (ItemStack.isEmpty(before)) bar.removeItemStackFromSlot(slot, false);
            else bar.setItemStackForSlot(slot, before, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            head.setRotation(look);
            visitor.stand(home.x, home.y, home.z);
            new DivingSuitTests(test, world, x, y + 5, z).use(visitor, then);
        });
    }
}
