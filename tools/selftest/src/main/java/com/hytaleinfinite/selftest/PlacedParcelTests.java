package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.ChargingInteraction;
import com.hypixel.hytale.protocol.InteractionItemChangeBehavior;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.ExplosionConfig;
import com.hypixel.hytale.server.core.entity.ExplosionUtils;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.DamageBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.projectile.ProjectileModule;
import com.hypixel.hytale.server.core.modules.projectile.config.ProjectileConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.item.ContainerPort;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ScatterOnBreak;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.api.world.Fluids;
import com.hytaleinfinite.kinetic.freight.Parcel;
import com.hytaleinfinite.kinetic.freight.ParcelUse;
import com.hytaleinfinite.kinetic.workshop.ParcelFlight;
import com.hytaleinfinite.kinetic.workshop.PlacedParcel;
import java.util.List;
import org.bson.BsonDocument;
import org.joml.Vector3d;
import org.joml.Vector3i;

record PlacedParcelTests(SelfTest test, World world, int x, int y, int z) {
    private List<ItemStack> collect() {
        var bin = new SimpleItemContainer((short) 32);
        DroppedItems.collect(world, new Vector3d(x - 4, y - 6, z - 4), new Vector3d(x + 5, y + 6, z + 5),
            ContainerPort.of(bin));
        return Containers.stacks(bin);
    }

    private void floor(String id) {
        for (int dz = -1; dz <= 0; dz++) Blocks.place(world, x, y, z + dz, id, Direction.UP);
    }

    @SuppressWarnings("unchecked")
    private void unreadable(ItemStack box) {
        var opaque = box.withMetadata("KineticFreightItems", Codec.STRING, "unknown format");
        var saved = new BsonDocument("Shipment", ItemStack.CODEC.encode(opaque, new ExtraInfo()));
        var cached = PlacedParcel.CODEC.decode(saved, new ExtraInfo());
        var restored = PlacedParcel.CODEC.decode(PlacedParcel.CODEC.encode(cached.clone(), new ExtraInfo()), new ExtraInfo());
        test.expect(Parcel.contents(opaque).isEmpty() && opaque.equals(restored.item()),
            "an unreadable shipment stays sealed across loading and saving");
        String shell = "Kinetic_Placed_" + box.getItemId().substring("Kinetic_".length());
        test.expect(Blocks.place(world, x, y + 1, z, shell, Direction.UP), "restore a set-down parcel");
        var ref = BlockModule.getBlockEntity(world, x, y + 1, z);
        var type = (ComponentType<ChunkStore, PlacedParcel>) ChunkStore.REGISTRY.getData().getComponentType("KineticPlacedParcel");
        ref.getStore().putComponent(ref, type, restored);
        var drops = new java.util.ArrayList<ItemStack>();
        test.expect(ScatterOnBreak.collect(world, BlockPos.pack(x, y + 1, z),
            () -> Blocks.place(world, x, y + 1, z, "air", Direction.UP), drops::add)
            && drops.equals(List.of(opaque)), "break an unreadable parcel and recover the exact sealed original once");
    }

    void use(PretendPlayer visitor, Runnable then) {
        visitor.keepUp(true);
        collect();
        floor("Rock_Stone");
        var ref = visitor.ref().getReference();
        var store = ref.getStore();
        var head = store.getComponent(ref, HeadRotation.getComponentType());
        var pose = store.getComponent(ref, TransformComponent.getComponentType());
        var home = new Vector3d(pose.getPosition());
        var look = new Rotation3f(head.getRotation());
        var motion = store.getComponent(ref, MovementStatesComponent.getComponentType());
        var stance = motion.getMovementStates();
        var hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        var bar = hotbar.getInventory();
        byte active = hotbar.getActiveSlot();
        short slot = (short) Math.max(0, active);
        var before = bar.getItemStack(slot);
        if (active < 0) hotbar.setActiveSlot((byte) slot, ref, store);
        var contents = List.of(new ItemStack("Ingredient_Bar_Copper", 5).withMetadata("Lot", Codec.INTEGER, 6),
            new ItemStack("Ingredient_Bar_Iron", 2));
        var box = Parcel.seal(contents, "Beacon", new ItemStack("Kinetic_Moon_Package"))
            .withMetadata("Stamp", Codec.INTEGER, 983);
        var upper = Parcel.seal(List.of(contents.getFirst()), "Roof", new ItemStack("Kinetic_Tall_Package"));
        var at = new Vector3i(x, y + 1, z);
        var top = new Vector3i(x, y + 2, z);
        var moved = new Vector3i(x, y + 1, z - 1);
        var sneak = new MovementStates();
        sneak.crouching = true;
        double height = BlockHit.eye(store, ref).y - pose.getPosition().y;
        visitor.stand(x + .5, y + 5.75 - height, z + .5);
        head.setRotation(Rotation3f.lookAt(.001, -1, 0));
        motion.setMovementStates(new MovementStates());
        test.later(4, () -> {
            bar.setItemStackForSlot(slot, box, false);
            test.expect(!PlacedParcel.place(world, visitor.ref(), slot, upper)
                && PlacedParcel.place(world, visitor.ref(), slot, box)
                && !PlacedParcel.place(world, visitor.ref(), slot, box) && ItemStack.isEmpty(bar.getItemStack(slot)),
                "only the exact selected shipment can be set down once");
            var p = PlacedParcel.at(world, at.x, at.y, at.z);
            test.expect(p != null && box.equals(p.item()) && box.equals(PlacedParcel.CODEC.decode(
                PlacedParcel.CODEC.encode(p, new ExtraInfo()), new ExtraInfo()).item()), "floor parcel saves address, stamp and manifest");
            bar.setItemStackForSlot(slot, upper, false);
            test.expect(!PlacedParcel.handle(world, visitor.ref(), at, false) && PlacedParcel.place(world, visitor.ref(), slot, upper)
                && PlacedParcel.at(world, top.x, top.y, top.z) != null, "a second parcel stacks on the first");
            test.expect(PlacedParcel.handle(world, visitor.ref(), top, false) && upper.equals(bar.getItemStack(slot)),
                "pick up just the upper shipment with an empty hand");
            bar.removeItemStackFromSlot(slot, false);
            visitor.stand(x + .5, y + 1.4 - height, z + 3.5);
            head.setRotation(Rotation3f.lookAt(0, 0, -1));
            motion.setMovementStates(sneak);
        });
        test.later(9, () -> {
            Blocks.place(world, moved.x, moved.y, moved.z, "Rock_Stone", Direction.UP);
            test.expect(!PlacedParcel.handle(world, visitor.ref(), at, true), "a wall prevents pushing the box");
            Blocks.place(world, moved.x, moved.y, moved.z, "air", Direction.UP);
            boolean pushed = PlacedParcel.handle(world, visitor.ref(), at, true);
            var p = PlacedParcel.at(world, moved.x, moved.y, moved.z);
            test.expect(pushed && p != null && box.equals(p.item()) && PlacedParcel.at(world, at.x, at.y, at.z) == null,
                "crouch and push one space without opening the parcel");
        });
        test.later(14, () -> {
            test.expect(collect().isEmpty(), "picking up and pushing spill no duplicate items");
            Blocks.place(world, moved.x, moved.y, moved.z, "air", Direction.UP);
        });
        test.later(22, () -> {
            var dropped = collect();
            test.expect(dropped.size() == 2 && dropped.containsAll(contents) && collect().isEmpty(),
                "destroying the parcel releases the two marked stacks exactly once · " + dropped);
            unreadable(box);
            for (int i = 0; i <= 16; i++) Blocks.place(world, x + i, y, z, "Rock_Stone", Direction.UP);
            visitor.stand(x + .5, y + 2.8 - height, z + .5);
            head.setRotation(Rotation3f.lookAt(1, -.1, 0));
            motion.setMovementStates(new MovementStates());
            var root = HeldToolAssetTests.binding(box, InteractionType.Primary);
            var use = root == null ? null : Interaction.getAssetMap().getAsset(root.getInteractionIds()[0]);
            test.expect(use != null && use.toPacket() instanceof ChargingInteraction hold && hold.chargedNext != null
                && hold.chargedNext.size() == 4 && hold.displayProgress && hold.allowIndefiniteHold && hold.cancelOnOtherClick
                && hold.onItemChangeBehavior == InteractionItemChangeBehavior.Cancel
                && Interaction.getAssetMap().getAsset(hold.chargedNext.get(1f)) instanceof ParcelUse,
                "a parcel charges in four stages and cancels on item change");
        });
        var travel = new double[2];
        for (int i = 0; i < 2; i++) {
            int strength = i == 0 ? 1 : 4;
            int index = i;
            test.later(25 + i * 15, () -> {
                bar.setItemStackForSlot(slot, box, false);
                var thrown = ParcelFlight.launch(world, visitor.ref(), slot, box, strength);
                test.expect(thrown != null && thrown.isValid() && ItemStack.isEmpty(bar.getItemStack(slot))
                    && ParcelFlight.launch(world, visitor.ref(), slot, box, strength) == null, "one release spends one shipment · " + strength);
                test.later(4, () -> {
                    if (!test.expect(thrown != null && thrown.isValid(), "the parcel is a physical item in flight")) return;
                    var point = store.getComponent(thrown, TransformComponent.getComponentType()).getPosition();
                    travel[index] = point.x - (x + .5);
                    if (index == 0) {
                        var net = new SimpleItemContainer((short) 1);
                        test.expect(DroppedItems.collect(world, thrown, ContainerPort.of(net)) == 1 && box.equals(net.getItemStack((short) 0)),
                            "catching mid-flight recovers the original sealed wrapper");
                    } else {
                        test.expect(travel[0] > 0 && travel[1] > travel[0] * 2,
                            "full charge flies farther in four ticks · " + travel[0] + " / " + travel[1]);
                    }
                });
            });
        }
        test.later(40 + 3 * world.getTps(), () -> {
            int landed = 0;
            for (int i = 0; i <= 16; i++) {
                var parcel = PlacedParcel.at(world, x + i, y + 1, z);
                if (parcel != null && box.equals(parcel.item())) landed++;
                Blocks.place(world, x + i, y + 1, z, "air", Direction.UP);
                Blocks.place(world, x + i, y, z, "air", Direction.UP);
            }
            test.expect(landed == 1, "only the uncaught shipment settles on the receiving floor · " + landed);
            floor("air");
            visitor.stand(x + .5, y + 5.75 - height, z + .5);
            head.setRotation(Rotation3f.lookAt(.001, -1, 0));
        });
        int start = 50 + 3 * world.getTps();
        for (var cause : List.of("arrow", "fire", "water", "blast")) {
            int step = start;
            var load = contents.stream().map(item -> item.withMetadata("Fixture", Codec.STRING, cause)).toList();
            var shipment = Parcel.seal(load, "Break", new ItemStack("Kinetic_Moon_Package"));
            test.later(step, () -> {
                DroppedItems.collect(world, new Vector3d(x - 4, y - 8, z - 4), new Vector3d(x + 17, y + 6, z + 5),
                    ContainerPort.of(new SimpleItemContainer((short) 32)));
                floor("Rock_Stone");
                bar.setItemStackForSlot(slot, shipment, false);
                boolean placed = PlacedParcel.place(world, visitor.ref(), slot, shipment);
                test.expect(placed && PlacedParcel.health(world, x, y + 1, z) == 5, "five points of intact paper · " + cause);
                if (!placed) return;
                if ("arrow".equals(cause)) {
                    var hit = new DamageBlockEvent(world.getChunkStore(), ItemStack.EMPTY, new Vector3i(at),
                        Blocks.type(world, x, y + 1, z), 0, .1f);
                    store.invoke(ref, hit);
                    test.expect(!hit.isCancelled() && hit.getDamage() == 1, "a hand strike tears the entire wrapper");
                    store.forEachChunk(PlayerRef.getComponentType(), (chunk, buffer) -> {
                        for (int i = 0; i < chunk.size(); i++) if (ref.equals(chunk.getReferenceTo(i))) {
                            var config = ProjectileConfig.getAssetMap().getAsset("Projectile_Config_Arrow_Shortbow");
                            var arrow = config == null ? null : ProjectileModule.get().spawnProjectile(ref, buffer, config,
                                new Vector3d(x + .5, y + 1.42, z + 4), new Vector3d(0, 0, -1));
                            test.expect(arrow != null, "shoot a native arrow at the parcel");
                        }
                    });
                } else if ("fire".equals(cause)) {
                    Blocks.place(world, x, y + 2, z, "Deco_Fire", Direction.UP);
                } else if ("water".equals(cause)) {
                    for (var d : Direction.ALL) if (d.dy == 0) Blocks.place(world, x + d.dx, y + 2, z + d.dz, "Rock_Stone", Direction.UP);
                    Fluids.set(world, x, y + 2, z, "Water_Source", 8);
                } else {
                    var config = ExplosionConfig.CODEC.decode(BsonDocument.parse("""
                        {"DamageEntities":false,"DamageBlocks":true,"BlockDamageRadius":3,"BlockDropChance":1.0,
                         "DetonateExplosiveBlocks":false}
                        """));
                    ExplosionUtils.performExplosion(Damage.NULL_SOURCE, new Vector3d(x + .5, y + 1.5, z + 1.5),
                        new Rotation3f(), config, null, store, world.getChunkStore().getStore());
                }
            });
            test.later(step + 16, () -> {
                var drops = collect();
                float hp = PlacedParcel.health(world, x, y + 1, z);
                test.expect(PlacedParcel.at(world, x, y + 1, z) == null && drops.containsAll(load)
                    && drops.stream().noneMatch(Parcel::box) && drops.stream().filter(s ->
                        cause.equals(s.getFromMetadataOrNull("Fixture", Codec.STRING))).count() == 2,
                    "one torn wrapper releases its cargo after " + cause + " · health " + hp + " · " + drops);
                Fluids.set(world, x, y + 2, z, null, 0);
                for (var d : Direction.ALL) if (d.dy == 0) Blocks.place(world, x + d.dx, y + 2, z + d.dz, "air", Direction.UP);
                Blocks.place(world, x, y + 2, z, "air", Direction.UP);
                Blocks.place(world, x, y + 1, z, "air", Direction.UP);
            });
            start += 25;
        }
        test.later(start, () -> {
            collect();
            floor("air");
            if (ItemStack.isEmpty(before)) bar.removeItemStackFromSlot(slot, false);
            else bar.setItemStackForSlot(slot, before, false);
            if (active < 0) hotbar.setActiveSlot(active, ref, store);
            visitor.stand(home.x, home.y, home.z);
            motion.setMovementStates(stance);
            head.setRotation(look);
            visitor.keepUp(false);
            then.run();
        });
    }
}
