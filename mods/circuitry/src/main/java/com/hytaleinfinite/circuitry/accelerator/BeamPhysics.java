package com.hytaleinfinite.circuitry.accelerator;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.ParticleUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hytaleinfinite.api.entity.Creatures;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import org.joml.Vector3d;

/** Advance the world's shots on one clock. Sub-cell steps catch opposing beams even when a
 * single tick covers the entire line. A shot never holds a world, entity or gate beyond this tick. */
public final class BeamPhysics {
    private BeamPhysics() {}

    public static int reach(int speed) {
        return Math.clamp((int) (Math.sqrt(speed) * .5), 2, 10);
    }

    static double bendScore(double latest, double prior) {
        return 3 * Math.min(latest, prior) + Math.max(latest, prior);
    }

    static double required(int speed) { return Math.sqrt(speed) / 2.5; }

    public static boolean bends(int speed, double latest, double prior) {
        return bendScore(latest, prior) > required(speed);
    }

    static void advance(World world, List<Accelerator> machines) {
        machines.sort(Comparator.comparingLong(m -> m.beam.source));
        var runners = machines.stream().map(Runner::new).toArray(Runner[]::new);
        double time = 1.0 / Math.max(1, world.getTps());
        while (time > 1e-10) {
            int fastest = 0;
            for (var shot : runners) {
                if (shot.live()) fastest = Math.max(fastest, shot.beam.speed);
            }
            if (fastest == 0) break;
            double step = Math.min(time, (runners.length == 1 ? .95 : .4) / fastest);
            for (var shot : runners) if (shot.live()) shot.advance(world, step);
            if (runners.length > 1) {
                for (int i = 0; i < runners.length; i++) {
                    var a = runners[i];
                    if (!a.live()) continue;
                    for (int j = i + 1; j < runners.length; j++) {
                        var b = runners[j];
                        if (!b.live() || a.y != b.y || Math.abs(a.x - b.x) > .5
                                || Math.hypot(a.x - b.x, a.z - b.z) > .5) continue;
                        collide(world, a, b);
                        break;
                    }
                }
            }
            time -= step;
        }
        for (var shot : runners) {
            if (shot.live() && (shot.drawn == 0 || shot.beam.speed <= 60)) {
                shot.draw(world);
            }
            long pos = shot.beam.source;
            BlockEntities.markChanged(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
        }
    }

    private static void collide(World world, Runner first, Runner second) {
        var a = first.beam;
        var b = second.beam;
        long position = BlockPos.pack((int) Math.floor((first.x + second.x) / 2), first.y,
            (int) Math.floor((first.z + second.z) / 2));
        long impact = (long) a.speed + b.speed;
        var recipe = Collision.pair(a.payload, b.payload, first.machine.collision(), second.machine.collision());
        String result;
        boolean made = false;
        if (recipe == null) result = "Incompatible collision";
        else if (impact < recipe.threshold()) result = "Impact too slow · need " + recipe.threshold();
        else if (recipe.output().isEmpty()) {
            made = FieldRift.open(world, position, recipe == Collision.ASTRAL, a.owner, b.owner);
            result = made ? recipe.product() + " opened" : "Portal obstructed";
        } else {
            var product = new ItemStack(recipe.output());
            // Prefer the launcher carrying the first feed. Equal feeds use the stable source order.
            var receiver = recipe.matchesFirst(b.payload) && !recipe.matchesFirst(a.payload) ? second : first;
            var other = receiver == first ? second : first;
            made = receiver.deliver(product) || other.deliver(product);
            result = made ? "Made " + recipe.product() : "No room for impact product";
        }
        a.record("Collision", position);
        b.record("Collision", position);
        first.finish(result, impact, made);
        second.finish(result, impact, made);
        FieldImpact.radiate(world, position, impact);
    }

    private static final class Runner {
        final Accelerator machine;
        final Beam beam;
        final int y;
        final HashSet<Ref<EntityStore>> touched = new HashSet<>();
        double x, z;
        boolean sleeping;
        int drawn;

        Runner(Accelerator machine) {
            this.machine = machine;
            beam = machine.beam;
            y = BlockPos.y(beam.pos);
            locate();
        }

        boolean live() { return !sleeping && machine.enabled() && machine.beam == beam && beam.flying(); }

        boolean current(World world) {
            return live() && Accelerators.at(world, BlockPos.x(beam.source), y, BlockPos.z(beam.source)) == machine;
        }
        void locate() {
            x = BlockPos.x(beam.pos) + .5 + beam.along * beam.dx;
            z = BlockPos.z(beam.pos) + .5 + beam.along * beam.dz;
        }

        boolean deliver(ItemStack product) {
            var tray = machine.output();
            if (!tray.canAddItemStack(product, false, true)) return false;
            var added = tray.addItemStackToSlot((short) 0, product, false, true);
            return added.succeeded() && ItemStack.isEmpty(added.getRemainder());
        }

        void finish(String event, long speed, boolean success) {
            beam.finish(event, speed);
            if (success) {
                if (machine.batches < Integer.MAX_VALUE) machine.batches++;
                machine.status = FieldDevice.Status.READY;
            } else {
                machine.enabled = false;
                machine.status = FieldDevice.Status.OFF;
            }
        }

        void draw(World world) {
            if (drawn >= 12 || world.getPlayerRefs().isEmpty()) return;
            ParticleUtil.spawnParticleEffect("Circuitry_Field_Pulse", new Vector3d(x, y + .5, z),
                world.getEntityStore().getStore());
            drawn++;
        }

        void advance(World world, double seconds) {
            double stride = beam.dx == 0 || beam.dz == 0 ? 1 : Math.sqrt(2);
            double travel = seconds * beam.speed;
            double room = (1 - beam.along) * stride;
            if (travel + 1e-9 < room) {
                beam.along += travel / stride;
                locate();
                return;
            }
            int nx = BlockPos.x(beam.pos) + beam.dx, nz = BlockPos.z(beam.pos) + beam.dz;
            var block = Blocks.type(world, nx, y, nz);
            if (block == null) {
                sleeping = true;
                machine.status = FieldDevice.Status.PATH;
                return;
            }
            if (beam.escape < 0 && !guideAhead(world)) {
                beam.record("Gate missing", beam.pos);
                eject();
            }
            beam.pos = BlockPos.pack(nx, y, nz);
            beam.distance++;
            beam.span += stride;
            beam.along = 0;
            locate();
            if ((beam.distance & 3) == 0) draw(world);
            var base = Blocks.withoutState(block);
            String id = base == null ? "" : base.getId();
            if (beam.escape >= 0) {
                if (Accelerators.RIFT.equals(id) && beam.speed > 15_000) {
                    beam.record("Rift impact", beam.pos);
                    var rift = Accelerators.rift(world, beam.pos);
                    boolean collapse = rift != null && rift.collapse(world, beam.pos, beam.owner);
                    finish(collapse ? "Black hole formed" : "Rift resisted impact", beam.speed, collapse);
                    return;
                }
                if (block != BlockType.EMPTY && !Accelerators.track(id) && !Accelerators.MOTOR.equals(id)) {
                    int spent = FieldImpact.strike(world, beam.source, beam.pos, block, beam.owner, beam.speed,
                        Accelerators.ID, () -> current(world));
                    if (spent >= beam.speed) {
                        finish("Stopped at " + BlockPos.toString(beam.pos), beam.speed, false);
                        return;
                    }
                    beam.speed -= spent;
                }
            } else if (block != BlockType.EMPTY) {
                through(world, id, nx, nz);
            }
            if (!contact(world)) return;
            if (beam.escape >= 0 && --beam.escape <= 0) {
                // A denied hit, collision or a missed turn still stops the launcher. Only a clear
                // exit can start another shot, with a new debit and a new authorization.
                boolean repeat = machine.repeating() && beam.event.isEmpty();
                finish(beam.event.isEmpty() ? "Left the track" : beam.event, beam.speed, repeat);
                return;
            }
            double freshStride = beam.dx == 0 || beam.dz == 0 ? 1 : Math.sqrt(2);
            beam.along = Math.max(0, (travel - room) / freshStride);
            locate();
        }

        /** Cross one complete cell, including a guide. A body spanning several cells pays once this tick. */
        private boolean contact(World world) {
            var actor = FieldImpact.actor(world, beam.owner);
            if (actor == null) return true;
            var min = new Vector3d(x - .5, y, z - .5);
            var max = new Vector3d(x + .5, y + 1, z + .5);
            for (var ref : Creatures.touching(world, min, max)) {
                if (!touched.add(ref)) continue;
                int spent = FieldImpact.hit(world, beam.source, beam.pos, beam.owner, actor, ref, beam.speed,
                    () -> current(world));
                if (!current(world)) {
                    sleeping = true;
                    return false;
                }
                if (spent >= beam.speed) {
                    beam.record("Living target", beam.pos);
                    finish("Stopped at " + BlockPos.toString(beam.pos), beam.speed, false);
                    return false;
                }
                beam.speed -= spent;
            }
            return true;
        }

        private void eject() {
            beam.escape = Math.max(1, (int) (.9 * Math.sqrt(beam.speed)));
        }

        private boolean guideAhead(World world) {
            for (int i = 1; i <= reach(beam.speed); i++) {
                int x = BlockPos.x(beam.pos) + i * beam.dx, z = BlockPos.z(beam.pos) + i * beam.dz;
                var type = Blocks.type(world, x, y, z);
                if (type == BlockType.EMPTY) continue;
                if (type == null) return true; // suspend on the chunk boundary
                var base = Blocks.withoutState(type);
                if (base == null) return false;
                String id = base.getId();
                if (Accelerators.MOTOR.equals(id) || Accelerators.DETECTOR.equals(id)) return true;
                return Accelerators.track(id) && exit(world, BlockPos.pack(x, y, z), id) != null;
            }
            return false;
        }

        private void through(World world, String id, int x, int z) {
            if (Accelerators.MOTOR.equals(id)) {
                var motor = Accelerators.power(world, beam.pos);
                if (motor != null) beam.speed = motor.drive(world, beam.pos, beam.speed, beam.speed + 1);
                return;
            }
            var gate = new FieldLoop.Gate(beam.pos, id, Blocks.rotation(world, x, y, z));
            if (Accelerators.DETECTOR.equals(id)) beam.readings++;
            FieldDetector.pass(world, gate, machine.charge(), 1, 0, beam.speed);
            if (Accelerators.DETECTOR.equals(id)) return;
            var turn = exit(world, beam.pos, id);
            if (turn == null || turn.x == beam.dx && turn.z == beam.dz) return;
            if (!bends(beam.speed, beam.span, beam.previous)) {
                beam.record("Turn missed", beam.pos);
                beam.event = "Too fast for the turn";
                eject();
                return;
            }
            beam.previous = beam.span;
            beam.span = 0;
            beam.dx = turn.x;
            beam.dz = turn.z;
        }

        /** Local west feeds the angled outlet. The inverse route follows the same two sockets. */
        private Heading exit(World world, long pos, String id) {
            var rotation = Blocks.rotation(world, BlockPos.x(pos), y, BlockPos.z(pos));
            int turn = Accelerators.CHANNEL.equals(id) ? Accelerators.steering(world, pos) : 0;
            var back = Blocks.rotate(rotation, -1, 0, 0);
            var front = Accelerators.BEND.equals(id)
                ? Blocks.rotate(rotation, 0, 0, -1) : Blocks.rotate(rotation, 1, 0, turn);
            if (back.y != 0 || front.y != 0) return null;
            if (-beam.dx == back.x && -beam.dz == back.z) return new Heading(front.x, front.z);
            if (-beam.dx == front.x && -beam.dz == front.z) return new Heading(back.x, back.z);
            // A switched guide sends shots down one selected branch but merges returns from either one.
            if (Accelerators.CHANNEL.equals(id)) {
                var channel = Accelerators.trackAt(world, BlockPos.x(pos), y, BlockPos.z(pos));
                if (channel != null && channel.switched()) {
                    var alternate = Blocks.rotate(rotation, 1, 0, turn == 0 ? channel.turn() : 0);
                    if (alternate.y == 0 && -beam.dx == alternate.x && -beam.dz == alternate.z) {
                        return new Heading(back.x, back.z);
                    }
                }
            }
            return null;
        }
    }

    private record Heading(int x, int z) {}
}
