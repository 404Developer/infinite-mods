package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hytaleinfinite.api.interaction.BlockHit;
import com.hytaleinfinite.api.world.Direction;
import java.util.UUID;
import org.bson.BsonDocument;
import org.bson.BsonString;

import static com.hytaleinfinite.stowage.InventoryChecks.check;

final class FrontChecks {
    @SuppressWarnings("deprecation")
    private static Cabinet create(String id) {
        var cabinet = Cabinet.CODEC.decode(new BsonDocument("Kind", new BsonString(id)));
        cabinet.id = UUID.randomUUID();
        return cabinet;
    }

    private static boolean oriented(Fronts.Piece piece, Direction face, Direction up) {
        var transform = new org.joml.Quaterniond().rotationYXZ(piece.yaw(), piece.pitch(), piece.roll());
        return transform.transform(new org.joml.Vector3d(0, 0, piece.item() ? -1 : 1))
                .distanceSquared(face.dx, face.dy, face.dz) < 1e-8
            && transform.transform(new org.joml.Vector3d(0, 1, 0)).distanceSquared(up.dx, up.dy, up.dz) < 1e-8;
    }

    static void run(String ore) {
        var unit = new ItemStack(ore);
        for (String id : StoreKind.blocks()) {
            var spec = StoreKind.of(id);
            if (!spec.divided() || spec.compact()) continue;
            var store = create(id);
            int n = spec.compartments();
            for (int i = 0; i < n; i++) check(store.toggleLock(i, unit), id + " lock empty cell");
            long version = store.revision();
            for (var pose : RotationTuple.VALUES) {
                var up = Direction.UP.toWorld(pose);
                var face = Direction.SOUTH.toWorld(pose);
                var pieces = Fronts.draw(0, pose, store, store);
                check(pieces.size() == n * 4 && store.revision() == version, id + " drawing is read only");
                check(Fronts.target(new BlockHit(face, 0, 0, 0), pose, n) == null, id + " ignore a missed ray");
                for (int i = 0; i < n; i++) {
                    var icon = pieces.get(i * 10);
                    var at = icon.at();
                    check(oriented(icon, face, up) && oriented(pieces.get(i * 10 + 1), face, up),
                        id + " models follow " + pose);
                    var aim = new BlockHit(face, at.x - .5 - face.dx * .05 + up.dx * .0625,
                        at.y - .5 - face.dy * .05 + up.dy * .0625, at.z - .5 - face.dz * .05 + up.dz * .0625);
                    var hit = Fronts.target(aim, pose, n);
                    check(hit != null && hit.part() == i && !hit.pull() && icon.item() && ore.equals(icon.key())
                        && pieces.get(i * 10 + 1).key().equals("ReadLock") && pieces.get(i * 10 + 2).key().equals("ReadLevel0")
                        && pieces.get(i * 10 + 3).key().equals("ReadDigit0"), id + " zero lock targets icon " + i + " facing " + face);
                    double shift = ((n <= 2 ? 6 : 2.5) + 2) / 32d;
                    var low = new BlockHit(face, aim.x() - up.dx * shift, aim.y() - up.dy * shift, aim.z() - up.dz * shift);
                    check(Fronts.target(low, pose, n).equals(new Fronts.Target(i, true)), id + " pull " + i + " facing " + face);
                }
            }
        }
        var drawer = create(Cabinet.DRAWER);
        check(drawer.fit(drawer.fittings().install("Stowage_Capacity_Max", 4))
            && drawer.receive(0, unit, Integer.MAX_VALUE) == Integer.MAX_VALUE && drawer.toggleLock(unit), "Maximum counter");
        var view = Fronts.draw(0, RotationTuple.NONE, drawer, drawer);
        String[] pairs = {"21", "47", "48", "36", "47"};
        for (int i = 0; i < pairs.length; i++) check(view.get(i + 3).key().equals("ReadPair" + pairs[i]),
            "Maximum exact count " + i);
        check(view.size() == 9 && view.get(2).key().equals("ReadLevel8") && view.get(40).key().equals("ReadFitted1"),
            "Full with one fitting");
        for (int mask = 0; mask <= 63; mask++) {
            drawer.links(StoreLinks.EMPTY.visibility(mask));
            var image = Fronts.draw(0, RotationTuple.NONE, drawer, drawer);
            check(image.containsKey(0) == ((mask & 2) == 0) && image.containsKey(1) == ((mask & 4) == 0)
                && image.containsKey(2) == ((mask & 32) == 0) && image.containsKey(3) == ((mask & 1) == 0)
                && image.containsKey(40) == ((mask & 16) == 0), "Independent layers " + mask);
        }
        check(Fronts.level(0, Integer.MAX_VALUE) == 0 && Fronts.level(1, Integer.MAX_VALUE) == 1
            && Fronts.level(Integer.MAX_VALUE - 1, Integer.MAX_VALUE) == 7 && drawer.count(0) == Integer.MAX_VALUE,
            "Only a genuinely full meter uses the last step");
        compact();
        shared(unit);
        exhibition(unit);
    }

    private static void compact() {
        var store = create(StoreKind.COMPACT + 3);
        var crate = new ItemStack("Stowage_Copper_Crate");
        check(store.put(crate, false) == 1 && store.toggleLock(2, null), "Compacting sample");
        var read = Fronts.draw(0, RotationTuple.NONE, store, store);
        check(read.size() == 12 && read.get(3).key().equals("ReadPair81")
            && read.get(13).key().equals("ReadDigit9") && read.get(23).key().equals("ReadDigit1")
            && read.get(20).key().equals(crate.getItemId()), "Each form shows its own withdrawal quantity");
        check(store.withdrawAmount(new ItemStack("Ingredient_Bar_Copper"), 81, false) == 81,
            "Drawing the three forms did not change their one canonical stock");
        read = Fronts.draw(0, RotationTuple.NONE, store, store);
        check(read.size() == 12 && read.values().stream().filter(p -> p.key().equals("ReadDigit0")).count() == 3
            && read.values().stream().filter(p -> p.key().equals("ReadLock")).count() == 3, "Three-form lock at zero");
    }

    private static void shared(ItemStack sample) {
        var shell = create(StoreKind.ECHO);
        var stock = create(StoreKind.ECHO);
        var blank = create(StoreKind.ECHO);
        check(stock.receive(0, sample, 1002) == 1002 && stock.toggleLock(sample), "Shared stock");
        shell.links(StoreLinks.EMPTY.visibility(2 | 32));
        var face = Fronts.draw(0, RotationTuple.NONE, shell, stock);
        var other = Fronts.draw(0, RotationTuple.NONE, blank, stock);
        check(face.size() == 3 && face.get(1).key().equals("ReadLock") && face.get(3).key().equals("ReadPair10")
            && face.get(4).key().equals("ReadPair2") && face.get(3).at().x < face.get(4).at().x,
            "One view hides its own sample and level. The second pair keeps its leading zero");
        check(other.size() == 5 && other.get(0).item() && other.get(0).key().equals(sample.getItemId())
            && shell.count(0) == 0 && blank.count(0) == 0 && stock.count(0) == 1002,
            "Only the shared balance holds items");
    }

    private static void exhibition(ItemStack sample) {
        var chest = create(Cabinet.CHEST);
        chest.plan("Remember", 2, sample);
        chest.plan("Exhibit", 2, null);
        var original = Fronts.draw(0, RotationTuple.NONE, chest, chest).get(0);
        chest.plan("TurnIcon", 2, null);
        var turned = Fronts.draw(0, RotationTuple.NONE, chest, chest).get(0);
        check(original.key().equals(sample.getItemId()) && turned.key().equals(original.key())
            && Math.abs(turned.yaw() - original.yaw() - Math.PI / 2) < .0001 && chest.count(0) == 0,
            "A turned remembered display stays a sample when empty");
        chest.links(StoreLinks.EMPTY.visibility(2));
        check(Fronts.draw(0, RotationTuple.NONE, chest, chest).isEmpty(), "Conceal a remembered exhibition");
    }
}
