package com.hytaleinfinite.kinetic.rail;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.metadata.ItemDisplayMetadata;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.item.DroppedItems;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.kinetic.KineticSettings;
import com.hytaleinfinite.kinetic.mobile.TrainJobs;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.annotation.Nullable;
import org.bson.RawBsonDocument;
import org.bson.codecs.BsonDocumentCodec;

import static com.hytaleinfinite.api.world.BlockPos.*;
import static com.hytaleinfinite.kinetic.rail.RailOrders.Result.*;

/** One detached car per item. Keep the same codec as a saved train and omit route-local claims. */
public final class PackedCart {
    public static final String ID = "Kinetic_Packed_Cart";
    private static final String DATA = "KineticCartV1";
    private static final int DECODED_LIMIT = 4 * 1024 * 1024;
    private static final int ENCODED_LIMIT = 256 * 1024;

    private PackedCart() {}

    private static boolean valid(Wagon car) {
        if (car == null || car.spacer || car.buddy != 0 || car.link != 0 || car.length != 1 || car.index != 0
            || !car.parked || car.phase != 0 || ItemStack.isEmpty(car.frame) || !car.frame.isValid()
            || car.frame.getQuantity() != 1 || !CartWorks.frame(car.frame.getItemId())) return false;
        if (car.fitting != null && (car.body != null || !RailRiders.isSeat(car.fitting.getItemId()))) return false;
        if (CartWorks.CHEST.equals(car.frame.getItemId()) != (car.chest != null) || car.chest != null && car.chest.tank()) return false;
        if (car.body == null) return car.workshop == null;
        if (car.body.standing != 0 || !car.body.complete()) return false;
        for (var part : car.body.parts()) {
            var type = BlockType.getAssetMap().getAsset(part.id());
            var item = WagonAssembly.material(type);
            if (!part.item().isValid() || item == null || !item.getId().equals(part.item().getItemId())
                || part.item().getQuantity() != WagonAssembly.quantity(type)) return false;
        }
        return true;
    }

    @Nullable
    private static ItemStack seal(Wagon car) {
        if (!valid(car)) return null;
        // A truly empty frame needs no wrapper and can go straight back into a recipe.
        if (car.body == null && car.fitting == null && car.cargo == null && car.mail.isEmpty()
            && (car.chest == null || !car.chest.filled()) && car.trainName.isBlank() && car.schedule == null
            && car.line == 1) return car.frameItem();
        try {
            var copy = car.copy();
            copy.reservation = copy.pendingRoute = null;
            copy.nextExit = copy.previousEntry = null;
            copy.dwell = Wagon.SERVED;
            copy.boost = copy.grade = 0;
            var doc = Wagon.CODEC.encode(copy, new ExtraInfo()).asDocument();
            var raw = new RawBsonDocument(doc, new BsonDocumentCodec()).getByteBuffer();
            if (raw.remaining() > DECODED_LIMIT) return null;
            byte[] bytes = new byte[raw.remaining()];
            raw.get(bytes);
            var buffer = new ByteArrayOutputStream();
            try (var stream = new GZIPOutputStream(buffer)) { stream.write(bytes); }
            String encoded = Base64.getEncoder().encodeToString(buffer.toByteArray());
            if (encoded.length() > ENCODED_LIMIT) return null;
            var item = new ItemStack(ID).withMetadata(DATA, Codec.STRING, encoded);
            if (read(item) == null) return null;
            String label = car.trainName.isBlank() ? "Packed Cart" : car.trainName;
            int parts = car.body == null ? 0 : car.body.parts().size();
            return item.withMetadata(ItemDisplayMetadata.KEYED_CODEC, new ItemDisplayMetadata(Message.raw(label),
                Message.raw(parts + " blocks · Line " + car.line + "\nUse on a clear straight rail to restore the parked cart.")));
        } catch (RuntimeException | IOException invalid) {
            return null;
        }
    }

    @Nullable
    private static Wagon read(ItemStack item) {
        try {
            if (ItemStack.isEmpty(item) || !ID.equals(item.getItemId()) || item.getQuantity() != 1) return null;
            String encoded = item.getFromMetadataOrNull(DATA, Codec.STRING);
            if (encoded == null || encoded.length() > ENCODED_LIMIT) return null;
            byte[] bytes = Base64.getDecoder().decode(encoded);
            try (var stream = new GZIPInputStream(new ByteArrayInputStream(bytes))) {
                byte[] raw = stream.readNBytes(DECODED_LIMIT + 1);
                if (raw.length > DECODED_LIMIT) return null;
                var car = Wagon.CODEC.decode(new RawBsonDocument(raw), new ExtraInfo());
                return valid(car) ? car : null;
            }
        } catch (RuntimeException | IOException invalid) {
            return null;
        }
    }

    /** Never remove a partial deck, a seat in use, a coupling or a moving car. */
    public static RailOrders.Result pickup(World world, long pos, ItemContainer inventory) {
        if (!world.isInThread() || inventory == null) return BUSY;
        var rail = Railways.at(world, pos);
        if (rail == null || !rail.occupied() || rail.spacer()) return NO_WAGON;
        var train = Train.find(world, pos, rail);
        if (train == null || !CartWorks.stopped(train) || CartWorks.occupied(train) || !CartWorks.complete(train)) return BUSY;
        if (train.cars().size() != 1) return PACK_SPLIT;
        var car = rail.car;
        var item = seal(car);
        if (item == null) return PACK_INVALID;
        if (ID.equals(item.getItemId()) && !KineticSettings.current().cartPickup()) return PACK_DISABLED;
        for (short slot = 0; slot < inventory.getCapacity(); slot++) {
            if (!inventory.canAddItemStackToSlot(slot, item, true, true)) continue;
            if (rail.car != car || rail != Railways.at(world, pos)) return BUSY;
            rail.car = null;
            if (car.workshop != null) car.workshop.retire();
            if (car.chest != null) TrainJobs.retireHold(car.chest);
            Railways.changed(world, pos, rail);
            if (!inventory.addItemStackToSlot(slot, item, true, true).succeeded()) {
                DroppedItems.scatter(world, x(pos), y(pos), z(pos), List.of(item));
            }
            return ID.equals(item.getItemId()) ? PACKED : RECOVERED;
        }
        return PACK_FULL;
    }

    static RailOrders.Result place(World world, long pos, Rail rail, ItemContainer hand, short slot, ItemStack item) {
        if (rail.occupied() || !RollingCouplers.level(world, pos, rail)
            || TrackPath.reserved(world, pos, pos) || RailSections.reserved(world, pos, rail, null)) return NO_ROOM;
        var car = read(item);
        if (car == null) return PACK_INVALID;
        if (!CartWorks.matches(car.frame.getItemId(), rail.gauge())) return NO_ROOM;
        var path = TrackPath.at(world, pos);
        var heading = path.front();
        if (heading == null || heading.dy != 0) return NO_TRACK;
        if (!TrackPath.connects(world, pos, heading) && TrackPath.connects(world, pos, heading.opposite())) heading = heading.opposite();
        car.in = heading.opposite();
        car.out = heading;
        car.extended = CartWorks.longBogie(car.frame.getItemId());
        car.reservation = car.pendingRoute = null;
        car.nextExit = car.previousEntry = null;
        car.dwell = Wagon.SERVED;
        car.grade = car.boost = 0;
        if (!WagonClearance.fits(world, pos, rail, car, pos) || !room(world, pos, car)) return NO_ROOM;
        if (rail.occupied() || rail != Railways.at(world, pos)
            || !hand.removeItemStackFromSlot(slot, item, 1, true, true).succeeded()) return NO_HAND;
        rail.car = car;
        Railways.changed(world, pos, rail);
        return PARKED;
    }

    private static boolean room(World world, long pos, Wagon car) {
        var body = RailRiders.withSeats(world, car);
        if (body == null) return true;
        var cells = new LongOpenHashSet();
        var pose = WagonPose.body(world, pos, car);
        if (!WagonClearance.sweep(cells, body, body.parts().size(), pose, pose)
            || !RailSpace.open(world, LongSet.of(pos), cells) || Railways.intersects(world, LongSet.of(pos), cells)) return false;
        for (long cell : cells) if (!BlockMotion.openWater(world, cell)) return false;
        return true;
    }
}
