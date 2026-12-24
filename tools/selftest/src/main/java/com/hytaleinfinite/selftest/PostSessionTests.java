package com.hytaleinfinite.selftest;

import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.rail.Rail;
import com.hytaleinfinite.kinetic.rail.RailPost;
import com.hytaleinfinite.kinetic.rail.Trackside;
import com.hytaleinfinite.selftest.ConstructionCatalogueTests.Rig;
import java.util.List;
import java.util.function.Consumer;
import org.joml.Vector3d;
import org.joml.Vector3i;

/** A fresh connection with the same builder UUID cannot reuse a previous session's choice. */
final class PostSessionTests {
    private final SelfTest test;
    private final World world;
    private final Rig r;
    private final long line;
    private final ItemStack item = new ItemStack(RailPost.LIGHT);

    PostSessionTests(ConstructionCatalogueTests plot) {
        test = plot.test();
        world = plot.world();
        r = plot.new Rig(11, item.getItemId(), 166);
        line = BlockPos.pack(r.px + 8, r.py, r.pz);
    }

    void run(PretendPlayer visitor, Runnable done) {
        var loaded = PeerWorld.prepare(world, r.px, r.py, r.pz, () -> true);
        test.when(loaded::isDone, 20 * world.getTps(), () -> {
            if (!test.expect(loaded.getNow(false), "load the post session lane")) {
                done.run();
                return;
            }
            join(builder -> {
                r.build(builder);
                test.place(r.px + 8, r.py - 1, r.pz, "Rock_Stone", Direction.UP);
                test.expect(builder.place(new ItemStack("Kinetic_Rail"),
                    new Vector3i(r.px + 8, r.py, r.pz), RotationTuple.NONE), "builder pays for a session rail");
                test.later(6, r::frame);
                test.when(r::ready, 15 * world.getTps(), () -> choose(visitor, builder, done));
            });
        });
    }

    private void join(Consumer<PretendPlayer> next) {
        var builder = new PretendPlayer(246);
        builder.join();
        test.when(builder::hasJoined, 900, () -> {
            builder.keepUp(true);
            var ref = builder.ref().getReference();
            Player.setGameMode(ref, GameMode.Adventure, ref.getStore());
            test.later(12, () -> {
                hold(builder);
                next.accept(builder);
            });
        });
    }

    private void hold(PretendPlayer user) {
        user.stand(r.px + 8.5, r.py + 2, r.pz + 2.5);
        var ref = user.ref().getReference();
        var bar = ref.getStore().getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        bar.getInventory().setItemStackForSlot(bar.getActiveSlot(), item, false);
    }

    private void choose(PretendPlayer visitor, PretendPlayer builder, Runnable done) {
        hold(visitor);
        test.expect(Trackside.select(world, visitor.ref(), line, false) && !r.placer().takes(item),
            "no borrowing a different user's F selection");
        test.expect(Trackside.select(world, builder.ref(), line, false) && !r.placer().takes(item),
            "two competing selections protect the same rail");
        test.expect(Trackside.select(world, visitor.ref(), line, true) && r.placer().takes(item),
            "clearing another choice retains the rail owner's selection");
        var inlet = ItemLookup.find(world, r.px, r.py, r.pz - r.reach, Direction.UP);
        test.expect(inlet != null && inlet.insert(item, false) == 1, "charge the session lane once");
        var session = builder.ref();
        Universe.get().removePlayer(session);
        test.when(() -> builder.ref() == null, 10 * world.getTps(), () -> {
            test.expect(!r.placer().takes(item), "a logged-out builder cannot supply permission");
            test.later(12, () -> join(returning -> {
                test.expect(returning.ref() != session && returning.ref().getUuid().equals(session.getUuid())
                    && !r.placer().takes(item), "a fresh session must choose its own rail");
                r.placer().setEnergy(400);
                test.later(2 * world.getTps(), () -> expire(returning, done));
            }));
        });
    }

    private boolean intact() {
        return Blocks.type(world, r.px, r.py, r.pz) == BlockType.EMPTY && Rail.at(world, r.px + 8, r.py, r.pz) != null
            && r.placer().getAmount() == 400 && Containers.stacks(r.placer().input()).equals(List.of(item))
            && DroppedItems.within(world, new Vector3d(r.px - 2, r.py - 2, r.pz - 4),
                new Vector3d(r.px + 3, r.py + 4, r.pz + 3)).isEmpty();
    }

    private void expire(PretendPlayer builder, Runnable done) {
        test.expect(intact(), "reconnecting leaves stock and rail untouched");
        var ref = builder.ref().getReference();
        var store = ref.getStore();
        hold(builder);
        test.expect(Trackside.select(world, builder.ref(), line, false) && r.placer().takes(item),
            "new explicit choice is usable in this session");
        int[] charged = {0};
        var listener = r.placer().input().registerChangeEvent(event -> {
            if (!r.placer().input().isEmpty() || charged[0]++ != 0) return;
            DeathComponent.tryAddComponent(store, ref, new Damage(Damage.NULL_SOURCE, DamageCause.getAssetMap().getAsset("Fall"), 200));
        });
        test.later(2 * world.getTps(), () -> {
            listener.unregister();
            test.expect(charged[0] == 1 && store.getComponent(ref, DeathComponent.getComponentType()) != null
                && intact() && !r.placer().takes(item), "death during debit cancels the post and restores payment");
            hold(builder);
            test.expect(!Trackside.select(world, builder.ref(), line, false), "dead builder cannot renew an attended selection");
            r.placer().setEnergy(0);
            Universe.get().removePlayer(builder.ref());
            test.when(() -> builder.ref() == null, 10 * world.getTps(), done);
        });
    }
}
