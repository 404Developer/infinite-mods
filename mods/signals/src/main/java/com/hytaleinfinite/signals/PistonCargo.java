package com.hytaleinfinite.signals;

import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockMotion;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Working parts a piston can push and pull. An extended piston and anything holding items stay put. */
final class PistonCargo {
    static final String OBSERVER = "Signals_Observer";

    private PistonCargo() {}

    static void setup() {
        for (String id : List.of(Pistons.NORMAL, Pistons.STICKY)) {
            BlockMotion.registerPushed(id, (world, pos) -> Pistons.EXTENDED.equals(Blocks.state(world, x(pos), y(pos), z(pos)))
                ? null : carry(world, pos, SignalPiston.type, (piston, face) -> {}));
        }
        BlockMotion.registerPushed(OBSERVER, (world, pos) -> carry(world, pos, SignalLogic.type, SignalLogic::carried));
        // Its picture and last input travel too, so that only new power plays a note.
        BlockMotion.registerPushed(SignalFixtures.NOTES, (world, pos) -> carry(world, pos, SignalTimer.type,
            (timer, face) -> timer.boundary = timer.faces = 0));
        BlockMotion.registerPushed(Controls.PAD, (world, pos) -> carry(world, pos, ControlDevice.type, (pad, face) -> {}));
        for (String id : List.of(SignalFixtures.GATE, SignalFixtures.HATCH)) {
            BlockMotion.registerPushed(id, (world, pos) -> carry(world, pos, SignalTimer.type,
                (timer, face) -> timer.boundary = timer.faces = 0));
        }
        // It looks for the other half of a pair again wherever it lands.
        BlockMotion.registerPushed(Controls.GATE, (world, pos) -> carry(world, pos, ControlDevice.type, (gate, face) -> gate.leaf = 0));
    }

    /** One of the game's own trapdoors or gates. It keeps its last input, so that it shuts if it lands without power. */
    static void hinge(String id) {
        BlockMotion.registerPushed(id, (world, pos) -> {
            int input = SignalNetwork.of(world).held(pos);
            return new BlockMotion.Settings() {
                @Override public boolean restore(World target, long cell) { return true; }

                @Override public boolean restoreMoved(World target, long cell, Map<Long, Long> destinations) {
                    SignalNetwork.of(target).landed(cell, input);
                    return true;
                }
            };
        });
    }

    private static <T extends Component<ChunkStore>> BlockMotion.Settings carry(World world, long pos,
            ComponentType<ChunkStore, T> type, BiConsumer<T, Direction> landed) {
        var saved = CarriedComponent.capture(world, pos, type, null);
        return saved == null ? null : new BlockMotion.Settings() {
            @Override public boolean restore(World target, long cell) {
                SignalNetwork.of(target).changed(cell);
                return saved.restore(target, cell);
            }

            @Override public boolean restoreMoved(World target, long cell, Map<Long, Long> destinations) {
                if (!restore(target, cell)) return false;
                var part = BlockEntities.get(type, target, x(cell), y(cell), z(cell));
                if (part == null) return false;
                landed.accept(part, Pistons.facing(target, cell));
                return true;
            }
        };
    }
}
