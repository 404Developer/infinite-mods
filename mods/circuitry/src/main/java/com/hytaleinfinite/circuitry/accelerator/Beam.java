package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.signal.SignalInputs;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import java.util.UUID;
import javax.annotation.Nullable;

/** Saved injector and single in-flight payload. Only the injector owns the shot, never a global registry. */
final class Beam {
    static final BuilderCodec<Beam> CODEC = BuilderCodec.builder(Beam.class, Beam::new)
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (s, v) -> s.owner = v, s -> s.owner).add()
        .append(new KeyedCodec<>("World", Codec.UUID_STRING), (s, v) -> s.dimension = v, s -> s.dimension).add()
        .append(new KeyedCodec<>("Source", Codec.LONG), (s, v) -> s.source = v, s -> s.source).add()
        .append(new KeyedCodec<>("Payload", Codec.STRING), (s, v) -> s.payload = v, s -> s.payload).add()
        .append(new KeyedCodec<>("Position", Codec.LONG), (s, v) -> s.pos = v, s -> s.pos).add()
        .append(new KeyedCodec<>("X", Codec.INTEGER), (s, v) -> s.dx = Integer.signum(v), s -> s.dx).add()
        .append(new KeyedCodec<>("Z", Codec.INTEGER), (s, v) -> s.dz = Integer.signum(v), s -> s.dz).add()
        .append(new KeyedCodec<>("Speed", Codec.INTEGER), (s, v) -> s.speed = Math.max(1, v), s -> s.speed).add()
        .append(new KeyedCodec<>("Along", Codec.DOUBLE), (s, v) -> s.along = v, s -> s.along).add()
        .append(new KeyedCodec<>("Span", Codec.DOUBLE), (s, v) -> s.span = v, s -> s.span).add()
        .append(new KeyedCodec<>("Previous", Codec.DOUBLE), (s, v) -> s.previous = v, s -> s.previous).add()
        .append(new KeyedCodec<>("Escape", Codec.INTEGER), (s, v) -> s.escape = v, s -> s.escape).add()
        .append(new KeyedCodec<>("Distance", Codec.INTEGER), (s, v) -> s.distance = v, s -> s.distance).add()
        .append(new KeyedCodec<>("Readings", Codec.INTEGER), (s, v) -> s.readings = v, s -> s.readings).add()
        .append(new KeyedCodec<>("Event", Codec.STRING), (s, v) -> s.event = v, s -> s.event).add()
        .append(new KeyedCodec<>("Impact", Codec.LONG), (s, v) -> s.impact = v, s -> s.impact).add()
        .append(new KeyedCodec<>("LastContact", Codec.STRING), (s, v) -> s.contact = v, s -> s.contact).add()
        .append(new KeyedCodec<>("ContactPosition", Codec.LONG), (s, v) -> s.at = v, s -> s.at).add()
        .append(new KeyedCodec<>("ContactItem", Codec.STRING), (s, v) -> s.item = v, s -> s.item).add()
        .append(new KeyedCodec<>("ContactSpeed", Codec.INTEGER), (s, v) -> s.velocity = v, s -> s.velocity).add()
        .append(new KeyedCodec<>("TurnScore", Codec.DOUBLE), (s, v) -> s.score = v, s -> s.score).add()
        .build();

    @Nullable UUID owner, dimension;
    long source, pos, impact;
    String payload = "";
    String event = "";
    int dx, dz, distance, readings;
    int speed = 1;
    int escape = -1;
    double along, span, previous = 15_000;
    private String contact = "", item = "";
    private long at;
    private int velocity;
    private double score = -1;

    boolean flying() { return !payload.isEmpty(); }

    // The tangent after a missed turn can travel many more blocks. Preserve the failing gate,
    // its incoming speed and both measured spans before the shot leaves it.
    void record(String cause, long location) {
        contact = cause;
        at = location;
        item = payload;
        velocity = speed;
        score = bendScore();
    }

    private double bendScore() {
        return previous == 15_000 ? -1 : BeamPhysics.bendScore(span, previous);
    }

    Accelerator.Flight flight() {
        if (!contact.isEmpty() && velocity > 0) return new Accelerator.Flight(contact, at, item, velocity, score);
        return flying() ? new Accelerator.Flight("In flight", pos, payload, speed, bendScore())
            : new Accelerator.Flight("Before launch", null, "", speed, -1);
    }

    void finish(String message, long velocity) {
        payload = "";
        event = message;
        impact = velocity;
        speed = 1;
        escape = -1;
        along = 0;
    }

    boolean begin(World world, long at, Accelerator device, boolean signal) {
        boolean changed = device.begin();
        if (!device.enabled()) {
            device.status = FieldDevice.Status.OFF;
            return changed;
        }
        if (flying()) {
            if (at != source || !world.getWorldConfig().getUuid().equals(dimension)
                    || BlockPos.y(pos) != BlockPos.y(at) || dx == 0 && dz == 0
                    || !Double.isFinite(along) || along < 0 || along >= 1) {
                finish("Injection interrupted", 0);
                device.toggle();
                return true;
            }
            device.status = FieldDevice.Status.WORKING;
            return true;
        }
        if (!device.output().isEmpty()) {
            device.status = FieldDevice.Status.FULL;
            return changed;
        }
        var feed = device.input().getItemStack((short) 0);
        if (!device.takes(0, feed)) {
            device.status = FieldDevice.Status.INPUT;
            return changed;
        }
        if (device.repeating() && FieldImpact.actor(world, owner) == null) {
            event = "Repeat stopped · operator away";
            device.toggle();
            device.status = FieldDevice.Status.OFF;
            return true;
        }
        var rotation = Blocks.rotation(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at));
        var side = Blocks.rotate(rotation, device.reversed() ? -1 : 1, 0, 0);
        if (side.y != 0) {
            device.status = FieldDevice.Status.PATH;
            return changed;
        }
        // A motor directly below is an optional injector. It pays the same sequence as repeated passes.
        long base = BlockPos.offset(at, Direction.DOWN);
        var motor = Accelerators.power(world, base);
        if (motor != null && !motor.absorber()) {
            int target = device.collision().target();
            int previousSpeed = speed;
            speed = motor.drive(world, base, speed, target);
            changed |= previousSpeed != speed;
            if (speed < target) {
                device.status = FieldDevice.Status.POWER;
                return changed;
            }
        }
        if (signal) {
            device.status = FieldDevice.Status.SIGNAL;
            return changed;
        }
        if (device.repeating()) {
            var user = owner;
            if (!FieldImpact.use(world, at, user, Accelerators.ID, "Bore")
                    || Accelerators.at(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at)) != device
                    || device.beam != this || !device.enabled() || !device.repeating() || !user.equals(owner)
                    || !feed.equals(device.input().getItemStack((short) 0))
                    || !rotation.equals(Blocks.rotation(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at)))
                    || SignalInputs.level(world, BlockPos.x(at), BlockPos.y(at), BlockPos.z(at)) != 0) {
                event = "Repeat stopped · check permissions and input";
                if (device.enabled()) device.toggle();
                device.status = FieldDevice.Status.OFF;
                return true;
            }
        }
        if (ItemStack.isEmpty(feed) || !device.input().removeItemStackFromSlot((short) 0, 1).succeeded()) {
            device.status = FieldDevice.Status.INPUT;
            return changed;
        }
        var behind = Blocks.rotate(rotation, 0, 0, -1);
        long injection = BlockPos.offset(at, behind.x, 0, behind.z);
        // A back-mounted guide injects into an existing line without obstructing it. Otherwise fire from the side.
        pos = Accelerators.CHANNEL.equals(Accelerators.idAt(world, injection)) ? injection : at;
        source = at;
        dimension = world.getWorldConfig().getUuid();
        payload = feed.getItemId();
        contact = item = "";
        velocity = 0;
        score = -1;
        dx = side.x;
        dz = side.z;
        event = "";
        along = 0;
        span = 0;
        previous = 15_000;
        readings = 0;
        distance = 0;
        escape = -1;
        impact = 0;
        device.status = FieldDevice.Status.WORKING;
        return true;
    }

    Beam copy() {
        var copy = new Beam();
        copy.owner = owner;
        copy.dimension = dimension;
        copy.source = source;
        copy.pos = pos;
        copy.payload = payload;
        copy.event = event;
        copy.impact = impact;
        copy.contact = contact;
        copy.at = at;
        copy.item = item;
        copy.velocity = velocity;
        copy.score = score;
        copy.dx = dx;
        copy.dz = dz;
        copy.speed = speed;
        copy.distance = distance;
        copy.readings = readings;
        copy.along = along;
        copy.span = span;
        copy.previous = previous;
        copy.escape = escape;
        return copy;
    }
}
