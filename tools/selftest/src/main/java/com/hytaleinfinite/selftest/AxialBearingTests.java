package com.hytaleinfinite.selftest;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.kinetic.KineticNetworks;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.world.AxialRotation;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.bearing.Bearing;
import com.hytaleinfinite.kinetic.bearing.Bearings;
import com.hytaleinfinite.kinetic.bearing.DoorDisplays;
import com.hytaleinfinite.kinetic.glue.Bonds;
import com.hytaleinfinite.kinetic.mobile.MobileHold;
import com.hytaleinfinite.kinetic.mobile.MobileTool;
import com.hytaleinfinite.kinetic.mobile.MobileWorkshop;
import com.hytaleinfinite.kinetic.motion.LinearDrive;
import com.hytaleinfinite.kinetic.motion.LinearMotion;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Turn an identical rig in all six mounting directions. A wall arm meets a block only mid-sweep. */
record AxialBearingTests(SelfTest test, World world, int ox, int oy, int oz) {
    private static final String STONE = "Rock_Stone";

    int schedule() {
        test.step(0, this::rotations);
        for (Direction axis : Direction.ALL) rig(axis);
        workshop();
        spacedClock();
        wheel();
        landing(5, 6, 0, 30, false);
        landing(14, 6, 1, 30, true);
        landing(5, 18, 2, 30, false);
        landing(14, 18, 2, 5, true);
        centeredDrill();
        return 269;
    }

    /** Reuse four of the released spindle positions to check stopping at and away from home. */
    private void landing(int dx, int dz, int mode, int speed, boolean shouldRelease) {
        int x = ox + dx, y = oy, z = oz + dz;
        long pivot = pack(x, y, z);
        long hub = offset(pivot, Direction.UP);
        long tip = offset(hub, Direction.EAST);
        test.step(104, () -> {
            put(pivot, Bearings.MECHANICAL, Direction.UP);
            put(hub, Bearings.CHASSIS, Direction.UP);
            put(tip, STONE, Direction.UP);
            if (mode == 1) put(offset(tip, Direction.UP), "Deco_Lantern", Direction.UP);
            put(offset(pivot, Direction.DOWN), "Kinetic_Creative_Motor", Direction.UP);
        });
        test.step(111, () -> {
            for (int n = 0; n < mode; n++) Bearings.placement(world, x, y, z);
            var bearing = Bearing.at(world, x, y, z);
            var saved = Bearing.CODEC.decode(Bearing.CODEC.encode(bearing.clone(), new ExtraInfo()), new ExtraInfo());
            test.expect(saved.stopMode().ordinal() == mode && KineticSource.set(world, x, y - 1, z, speed),
                "keep the continuous bearing stop choice through a component reload · " + mode);
        });
        test.step(117, () -> test.expect(Bearings.toggle(world, x, y, z), "attach a continuous arm at " + speed + " RPM"));
        test.step(117 + Math.round(world.getTps() * .36f), () -> {
            var bearing = Bearing.at(world, x, y, z);
            double angle = bearing.degrees(false);
            test.expect(angle > 0 && (speed == 5 ? angle < 22.5 : angle > 45 && angle < 90)
                && KineticSource.set(world, x, y - 1, z, 0), "cut power in mid-turn · " + angle);
        });
        test.step(161, () -> {
            var bearing = Bearing.at(world, x, y, z);
            if (mode == 1) {
                long bearingTip = offset(hub, Direction.NORTH);
                test.expect(com.hytaleinfinite.api.world.BlockMotion.attachedTo(world, offset(bearingTip, Direction.UP), bearingTip),
                    "the radial arm brings a lantern around its arc without a separate glue joint");
            }
            test.expect(bearing != null && bearing.attached() != shouldRelease
                && at(mode == 1 ? offset(hub, Direction.NORTH) : tip, STONE)
                && (shouldRelease || bearing.state() == Bearing.State.STOPPED && bearing.degrees(false) > 45),
                "power loss obeys " + mode + " at " + speed + " RPM without losing the arm · "
                    + (bearing == null ? "missing" : bearing.state() + " " + bearing.degrees(false)));
            clear(pivot);
        });
    }

    /** Two separate hubs, a loose block in the gap, and an out-of-range third hand. */
    private void spacedClock() {
        int x = ox + 12, y = oy, z = oz + 26;
        long pivot = pack(x, y, z);
        var frame = AxialRotation.about(Direction.EAST);
        Runnable clear = () -> {
            for (int i = -1; i <= 17; i++) for (int u = -2; u <= 2; u++) for (int v = -2; v <= 2; v++) {
                long pos = frame.offset(pivot, u, i, v);
                if (!Blocks.isClear(Blocks.type(world, x(pos), y(pos), z(pos)))) put(pos, "air", Direction.UP);
            }
        };
        test.step(9, () -> {
            clear.run();
            put(pivot, Bearings.CLOCKWORK, Direction.EAST);
            put(offset(pivot, Direction.WEST), "Kinetic_Creative_Motor", Direction.EAST);
            for (int i : new int[]{5, 16, 17}) {
                put(frame.offset(pivot, 0, i, 0), Bearings.CHASSIS, Direction.EAST);
                if (i == 5) {
                    put(frame.offset(pivot, 1, i, 0), MobileWorkshop.DRILL, Direction.EAST);
                    put(frame.offset(pivot, -1, i, 0), MobileWorkshop.CHEST, Direction.UP);
                    put(frame.offset(pivot, 1, i + 1, 0), STONE, Direction.UP);
                } else put(frame.offset(pivot, 1, i, 0), STONE, Direction.UP);
            }
            put(frame.offset(pivot, 0, 9, 0), STONE, Direction.UP);
        });
        test.step(16, () -> {
            test.expect(Bonds.join(world, frame.offset(pivot, -1, 5, 0), frame.offset(pivot, 1, 5, 0)) == 2,
                "fit a drill and counterweight chest to the clock's hour hand");
            test.expect(KineticSource.set(world, x - 1, y, z, 32) && Bearings.toggle(world, x, y, z),
                "the east-facing clock finds hands at five and sixteen along its spindle");
            var clock = Bearing.at(world, x, y, z);
            test.expect(clock != null && clock.twoHands() && clock.size() == 5,
                "skip the loose block between marked hubs");
        });
        test.step(101, () -> {
            var clock = Bearing.at(world, x, y, z);
            test.expect(clock != null && clock.twoHands() && clock.size() == 5
                && at(frame.offset(pivot, 0, 9, 0), STONE) && at(frame.offset(pivot, 1, 17, 0), STONE)
                && Bearings.toggle(world, x, y, z), "spaced clock hands turn independently and release on their own layers");
            int recovered = 0;
            for (var cell : Bonds.group(world, frame.offset(pivot, 0, 5, 0))) recovered += Math.max(0, cobble(cell));
            test.expect(!at(frame.offset(pivot, 1, 6, 0), STONE) && recovered == 1,
                "the clock hand clears the wall in front of its own drill once · " + recovered);
            Bonds.release(world, frame.offset(pivot, 0, 5, 0));
            clear.run();
            put(pivot, Bearings.CLOCKWORK, Direction.EAST);
            put(frame.offset(pivot, 0, 17, 0), Bearings.CHASSIS, Direction.EAST);
        });
        test.step(109, () -> {
            test.expect(!Bearings.toggle(world, x, y, z), "the seventeenth layer cannot be selected by a clock");
            clear.run();
        });
    }

    private int cobble(long pos) {
        var box = MobileHold.at(world, x(pos), y(pos), z(pos));
        return box == null ? -1 : box.contents().stream().filter(s -> s.getItemId().equals("Rock_Stone_Cobble"))
            .mapToInt(s -> s.getQuantity()).sum();
    }

    /** A paid stroke stays paid while a diagonal obstruction holds a rotary workshop at its first stop. */
    private boolean configuredHand(long pos) {
        var hand = MobileTool.at(world, pos);
        return hand != null && hand.extended() && STONE.equals(hand.sample())
            && "BUILD".equals(hand.operation(MobileWorkshop.DEPLOYER));
    }

    private void workshop() {
        int x = ox + 8, y = oy, z = oz + 26;
        long pivot = pack(x, y, z);
        long hub = offset(pivot, Direction.UP);
        long drill = offset(hub, Direction.EAST), target = offset(drill, Direction.EAST);
        long box = offset(drill, Direction.UP), tank = offset(hub, Direction.WEST);
        long hand = offset(tank, Direction.UP);
        long corner = offset(drill, Direction.NORTH), tip = offset(hub, Direction.NORTH);
        long early = offset(target, Direction.NORTH), late = offset(corner, Direction.NORTH);
        test.step(9, () -> {
            clear(pivot);
            put(offset(pivot, Direction.DOWN), "Kinetic_Creative_Motor", Direction.UP);
            put(pivot, Bearings.MECHANICAL, Direction.UP);
            put(hub, Bearings.CHASSIS, Direction.UP);
            put(drill, MobileWorkshop.DRILL, Direction.EAST);
            put(box, MobileWorkshop.CHEST, Direction.UP);
            put(tank, MobileWorkshop.TANK, Direction.UP);
            put(hand, MobileWorkshop.DEPLOYER, Direction.WEST);
            put(target, STONE, Direction.UP);
            put(corner, STONE, Direction.UP);
        });
        test.step(15, () -> {
            var fill = FluidLookup.find(world, x(tank), y(tank), z(tank), Direction.UP);
            test.expect(fill != null && fill.insert("Water", 1327, false) == 1327, "prime the tank on the rotary workshop");
            MobileWorkshop.configure(world, x(hand), y(hand), z(hand), new ItemStack(STONE), false);
            MobileWorkshop.configure(world, x(hand), y(hand), z(hand), null, true);
            test.expect(configuredHand(hand), "set an extended mobile hand to build with stone");
            test.expect(Bonds.join(world, tank, box) == 4 && KineticSource.set(world, x, y - 1, z, 30),
                "glue a drill, chest and tank to the moving hub");
        });
        test.step(23, () -> test.expect("Quarter turn".equals(Bearings.cycle(world, x, y, z))
            && Bearings.toggle(world, x, y, z) && Bearing.at(world, x, y, z).size() == 5, "mount a powered rotary workshop"));
        test.step(63, () -> {
            test.expect(Bearing.at(world, x, y, z).state() == Bearing.State.BLOCKED && at(corner, STONE)
                && !at(target, STONE) && cobble(box) == 1, "the rotary drill works once before the obstructed turn");
            put(target, STONE, Direction.UP);
        });
        test.step(104, () -> {
            test.expect(at(target, STONE) && cobble(box) == 1, "the jammed bearing does not repeat a completed stroke");
            test.expect(configuredHand(hand), "the jam leaves the reach, mode and sample on the original mobile hand");
            put(target, "air", Direction.UP);
            put(corner, "air", Direction.UP);
            put(early, STONE, Direction.UP);
            put(late, STONE, Direction.UP);
            test.expect(Boolean.TRUE.equals(Bearings.clearance(world, x, y, z)),
                "let the working head sweep between the two stops");
        });
        test.step(148, () -> {
            var after = offset(hub, Direction.SOUTH);
            var fluid = MobileHold.at(world, x(after), y(after), z(after));
            var facing = Blocks.rotation(world, x(tip), y(tip), z(tip));
            test.expect(fluid != null && fluid.amount() == 1327 && "Water".equals(fluid.fluid())
                && cobble(offset(tip, Direction.UP)) == 3 && cobble(box) == -1 && Bonds.group(world, hub).length == 5
                && !Bearing.at(world, x, y, z).attached() && facing != null
                && Direction.of(Blocks.rotate(facing, 0, 1, 0)) == Direction.NORTH,
                "one rotary step lands the glued workshop with its cargo, orientation and exact tank level");
            test.expect(!at(early, STONE) && !at(late, STONE),
                "the rotating drill gathers both off-axis targets during a single powered quarter");
            test.expect(configuredHand(offset(after, Direction.UP)) && MobileTool.at(world, hand) == null,
                "the quarter turn moves the custom reach, mode and sample exactly once to the far side of the spindle");
            Bonds.release(world, hub);
        });
        test.step(165, () -> clear(pivot));
    }

    private void centeredDrill() {
        int x = ox + 8, y = oy, z = oz + 26;
        long pivot = pack(x, y, z);
        long drill = offset(pivot, Direction.UP);
        long target = offset(drill, Direction.UP);
        test.step(172, () -> {
            put(offset(pivot, Direction.DOWN), "Kinetic_Creative_Motor", Direction.UP);
            put(pivot, Bearings.MECHANICAL, Direction.UP);
            put(drill, MobileWorkshop.DRILL, Direction.UP);
            put(offset(drill, Direction.EAST), MobileWorkshop.CHEST, Direction.UP);
            put(target, STONE, Direction.UP);
        });
        test.step(179, () -> test.expect(Bonds.join(world, drill, offset(drill, Direction.EAST)) == 1
                && KineticSource.set(world, x, y - 1, z, 180), "set up a fast drill on the spindle"));
        test.step(188, () -> {
            test.expectSpeed(x, y, z, 180, "fast spindle drive reaches full speed before mounting");
            test.expect(Bearings.toggle(world, x, y, z) && Bearing.at(world, x, y, z).size() == 2,
                "mount the centered drill and its chest");
            test.when(() -> !at(target, STONE), 22, () -> {
                if (!test.expect(!at(target, STONE), "centered drill takes the first block")) return;
                long first = world.getTick();
                put(target, STONE, Direction.UP);
                test.when(() -> !at(target, STONE), world.getTps() + 6, () -> {
                    long elapsed = world.getTick() - first;
                    int drops = 0;
                    for (var side : Direction.ALL) if (side.dy == 0) drops += Math.max(0, cobble(offset(drill, side)));
                    test.expect(!at(target, STONE) && elapsed >= world.getTps() - 1 && elapsed <= world.getTps() + 2
                            && drops == 2, "spindle timing survives repeated quarter turns · " + elapsed + " ticks, " + drops + " drops");
                });
            });
        });
        test.step(263, () -> {
            if (Bearing.at(world, x, y, z).attached()) Bearings.toggle(world, x, y, z);
            Bonds.release(world, drill);
            clear(pivot);
        });
    }

    private void rotations() {
        for (Direction axis : Direction.ALL) {
            var frame = AxialRotation.about(axis);
            boolean valid = true;
            for (RotationTuple rotation : RotationTuple.VALUES) {
                for (int turns = -3; turns <= 3; turns++) {
                    var result = frame.turn(rotation, turns);
                    for (var d : Direction.ALL) {
                        var start = Direction.of(Blocks.rotate(rotation, d.dx, d.dy, d.dz));
                        var end = Direction.of(Blocks.rotate(result, d.dx, d.dy, d.dz));
                        valid &= frame.turn(start, turns) == end;
                    }
                }
            }
            test.expect(valid, "all saved block orientations turn exactly about " + axis);
        }
    }

    private void put(long pos, String id, Direction facing) {
        test.place(x(pos), y(pos), z(pos), id, facing);
    }

    private boolean at(long pos, String id) {
        var type = Blocks.type(world, x(pos), y(pos), z(pos));
        return type != null && id.equals(type.getId());
    }

    private void clear(long pivot) {
        for (int a = -3; a <= 3; a++) for (int b = -3; b <= 3; b++) for (int c = -3; c <= 3; c++) {
            long p = BlockPos.offset(pivot, a, b, c);
            if (!Blocks.isClear(Blocks.type(world, x(p), y(p), z(p)))) put(p, "air", Direction.UP);
        }
    }

    /** The small rear spindle takes the wheel around. The outboard platform must not pitch. */
    private void wheel() {
        long pivot = pack(ox + 23, oy, oz + 6);
        var axis = Direction.EAST;
        var frame = AxialRotation.about(axis);
        int x = x(pivot), y = y(pivot), z = z(pivot);
        long axle = frame.offset(pivot, 2, 1, 0), raised = frame.offset(pivot, 0, 1, -2);
        long cabin = offset(axle, axis), floor = offset(cabin, Direction.DOWN);
        long top = offset(raised, axis), level = offset(top, Direction.DOWN);
        test.step(101, () -> {
            clear(pivot);
            put(offset(pivot, Direction.WEST), "Kinetic_Creative_Motor", axis);
            put(pivot, Bearings.MECHANICAL, axis);
            put(offset(pivot, axis), Bearings.CHASSIS, axis);
            put(frame.offset(pivot, 1, 1, 0), STONE, Direction.UP);
            put(axle, Bearings.MECHANICAL, axis);
            put(cabin, Bearings.CHASSIS, axis);
            put(floor, "Soil_Dirt", Direction.NORTH);
        });
        test.step(109, () -> {
            test.expect(KineticSource.set(world, x - 1, y, z, 30)
                && Bearings.toggle(world, x(axle), y(axle), z(axle))
                && Bearing.at(world, x(axle), y(axle), z(axle)).size() == 2
                && "Quarter turn".equals(Bearings.cycle(world, x, y, z))
                && Bearings.toggle(world, x, y, z) && Bearing.at(world, x, y, z).size() == 3,
                "assemble the platform before selecting the outer wheel");
        });
        test.step(116, () -> {
            var hub = DoorDisplays.at(world, pivot, 3);
            var deck = DoorDisplays.at(world, pivot, 4);
            boolean upright = false;
            if (hub != null && deck != null && hub.isValid() && deck.isValid()) {
                var a = hub.getStore().getComponent(hub, TransformComponent.getComponentType()).getPosition();
                var b = deck.getStore().getComponent(deck, TransformComponent.getComponentType()).getPosition();
                var surfaces = DoorDisplays.contacts(world, pivot);
                test.expect(MovingSurfaceChecks.check(surfaces) == null
                    && MovingSurfaceChecks.solid(surfaces, new org.joml.Vector3d(b).add(0, -.48, -.48))
                    && MovingSurfaceChecks.solid(surfaces, new org.joml.Vector3d(b).add(0, -.48, .48))
                    && !MovingSurfaceChecks.solid(surfaces, new org.joml.Vector3d(b).add(0, -.52, 0)),
                    "the cabin floor stays horizontal all the way to its moving edges");
                upright = Math.abs(a.x - b.x) < .001 && Math.abs(a.z - b.z) < .001
                    && Math.abs(a.y - b.y - 1) < .001 && a.y > y + .5 && a.y < y + 2.5;
            }
            test.expect(upright, "the animated platform stays vertical during the swing · "
                + Bearing.at(world, x, y, z).state() + " · " + DoorDisplays.count(world, pivot));
        });
        test.step(145, () -> {
            var child = Bearing.at(world, x(raised), y(raised), z(raised));
            test.expect(at(raised, Bearings.MECHANICAL) && child != null && child.size() == 2
                && at(top, Bearings.CHASSIS) && at(level, "Soil_Dirt") && !at(floor, "Soil_Dirt")
                && Direction.of(Blocks.rotate(Blocks.rotation(world, x(level), y(level), z(level)), 0, 1, 0)) == Direction.NORTH,
                "the real platform retains its downward offset, child selection and orientation · "
                    + Bearing.at(world, x, y, z).state());
            KineticSource.set(world, x - 1, y, z, -30);
        });
        test.step(151, () -> test.expect(Bearings.toggle(world, x, y, z), "assemble the wheel at the new height"));
        test.step(189, () -> {
            var child = Bearing.at(world, x(axle), y(axle), z(axle));
            test.expect(child != null && child.size() == 2 && at(floor, "Soil_Dirt")
                && !at(level, "Soil_Dirt") && at(cabin, Bearings.CHASSIS), "a reverse swing takes the whole platform home");
            clear(pivot);
        });
    }

    private void rig(Direction axis) {
        var frame = AxialRotation.about(axis);
        long pivot = pack(ox + 5 + 9 * (axis.ordinal() % 3), oy, oz + 6 + 12 * (axis.ordinal() / 3));
        int x = x(pivot), y = y(pivot), z = z(pivot);
        long motor = offset(pivot, axis.opposite());
        long hub = offset(pivot, axis);
        long middle = frame.offset(pivot, 1, 1, 0);
        long tip = frame.offset(pivot, 2, 1, 0);
        long obstacle = frame.offset(pivot, 1, 1, -1);
        boolean sticker = axis == Direction.UP;
        long pad = frame.offset(pivot, -1, 1, 0), landedPad = frame.offset(pivot, 0, 1, 1);
        long parcel = frame.offset(pivot, -2, 1, 0), drop = frame.offset(pivot, 0, 1, 2);
        test.step(9, () -> {
            clear(pivot);
            put(motor, "Kinetic_Creative_Motor", axis);
            put(pivot, Bearings.MECHANICAL, axis);
            put(hub, Bearings.CHASSIS, axis);
            put(middle, STONE, Direction.UP);
            put(tip, "Soil_Dirt", frame.right());
            if (sticker) {
                put(pad, LinearMotion.STICKER, frame.right().opposite());
                put(parcel, STONE, Direction.UP);
                LinearMotion.adjust(world, x(pad), y(pad), z(pad), false);
            }
        });
        test.step(15, () -> test.expect(KineticSource.set(world, x(motor), y(motor), z(motor), 30),
            "power the shaft behind the " + axis + " spindle"));
        test.step(23, () -> {
            test.expect(Math.abs(KineticNetworks.of(world).speed(x, y, z) - 30) < .01
                && "Quarter turn".equals(Bearings.cycle(world, x, y, z))
                && Bearings.toggle(world, x, y, z) && Bearing.at(world, x, y, z).size() == (sticker ? 4 : 3),
                "the " + axis + " bearing captures its plane and connects to a rear motor");
            if (axis == Direction.EAST) put(obstacle, STONE, Direction.UP);
        });
        test.step(29, () -> {
            var bearing = Bearing.at(world, x, y, z);
            if (bearing == null) {
                test.fail("missing bearing " + axis);
                return;
            }
            var data = Bearing.CODEC.encode(bearing, new ExtraInfo());
            var restored = Bearing.CODEC.decode(data, new ExtraInfo());
            test.expect(restored != null && restored.size() == (sticker ? 4 : 3) && data.equals(Bearing.CODEC.encode(restored, new ExtraInfo())),
                "the " + axis + " selection survives saving in local spindle coordinates");
            if (axis == Direction.EAST) {
                test.expect(bearing.state() == Bearing.State.BLOCKED && at(tip, "Soil_Dirt") && at(obstacle, STONE),
                    "a wall spindle checks the middle of its arc without cutting a corner");
                test.expect(Boolean.TRUE.equals(Bearings.clearance(world, x, y, z))
                    && bearing.clone().throughTerrain()
                    && Bearing.CODEC.decode(Bearing.CODEC.encode(bearing, new ExtraInfo()), new ExtraInfo()).throughTerrain(),
                    "allow intermediate angles through a solid wall and retain the preference");
            }
        });
        test.step(68, () -> {
            long landed = frame.offset(pivot, 0, 1, -2);
            var turned = Blocks.rotation(world, x(landed), y(landed), z(landed));
            if (axis == Direction.EAST) test.expect(at(obstacle, STONE), "the wall stays in place during transit");
            test.expect(at(hub, Bearings.CHASSIS) && at(frame.offset(pivot, 0, 1, -1), STONE)
                && at(landed, "Soil_Dirt") && Blocks.isClear(Blocks.type(world, x(tip), y(tip), z(tip)))
                && Direction.of(Blocks.rotate(turned, 0, 1, 0)) == frame.forward().opposite()
                && !Bearing.at(world, x, y, z).attached(), "the " + axis + " arm lands with matching block orientation");
        });
        if (sticker) {
            test.step(69, () -> {
                var grip = LinearDrive.at(world, x(landedPad), y(landedPad), z(landedPad));
                test.expect(grip != null && grip.gripping() && at(drop, STONE)
                    && Blocks.isClear(Blocks.type(world, x(parcel), y(parcel), z(parcel))),
                    "the rotary pad brings its loose cargo around the arc");
                LinearMotion.adjust(world, x(landedPad), y(landedPad), z(landedPad), false);
                test.expect(Bearings.toggle(world, x, y, z), "start a second turn after releasing the parcel");
            });
            test.step(98, () -> {
                long next = frame.offset(pivot, 1, 1, 0);
                var grip = LinearDrive.at(world, x(next), y(next), z(next));
                test.expect(grip != null && !grip.gripping() && at(drop, STONE)
                        && Blocks.isClear(Blocks.type(world, x(tip), y(tip), z(tip))),
                    "the rotating arm leaves released cargo at the station · " + Bearing.at(world, x, y, z).state()
                        + " · pad=" + grip + " · drop=" + at(drop, STONE));
            });
        }
        test.step(100, () -> clear(pivot));
    }
}
