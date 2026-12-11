package com.hytaleinfinite.api.assembly;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import org.joml.Vector3i;

/**
 * Which parts a machine is built from, and where each goes (see {@link Assembly}): from the bottom
 * up, and from back to front.
 */
public record Blueprint(@Nonnull List<Spot> spots) {
    /** How far from its machine a part may be, each way. */
    public static final int REACH = 4;

    /** What stands for the machine itself in a plan, and for nothing in particular. */
    private static final char MACHINE = '*';
    private static final char NOTHING = ' ';

    /** A machine built from no parts. */
    static final Blueprint EMPTY = new Blueprint(List.of());

    /**
     * Where a part goes.
     *
     * @param x how far it is from the machine's own place, in its model's space; likewise {@code y} and {@code z}
     * @param part the id of the block that goes there
     */
    public record Spot(int x, int y, int z, @Nonnull String part) {
        /** Where it is, packed, for a machine in this place, turned this way. */
        public long at(long machine, @Nonnull RotationTuple rotation) {
            Vector3i turned = Blocks.rotate(rotation, x, y, z);
            return BlockPos.offset(machine, turned.x, turned.y, turned.z);
        }
    }

    /**
     * Reads a plan.
     *
     * @param layers from the bottom up, the rows of each from back to front: in each, a letter for a block
     * @param key the block that each letter stands for
     * @throws IllegalArgumentException if it makes no sense, with why
     */
    @Nonnull
    static Blueprint read(@Nonnull String[][] layers, @Nonnull Map<String, String> key) {
        List<Spot> found = new ArrayList<>();
        Spot machine = null;
        for (int y = 0; y < layers.length; y++) {
            for (int z = 0; z < layers[y].length; z++) {
                String row = layers[y][z];
                for (int x = 0; x < row.length(); x++) {
                    char letter = row.charAt(x);
                    if (letter == MACHINE) {
                        if (machine != null) {
                            throw new IllegalArgumentException("it has more than one " + MACHINE + " in its Layers");
                        }
                        machine = new Spot(x, y, z, "");
                    } else if (letter != NOTHING) {
                        String part = key.get(String.valueOf(letter));
                        if (part == null) {
                            throw new IllegalArgumentException("its Key doesn't say what " + letter + " is");
                        }
                        found.add(new Spot(x, y, z, part));
                    }
                }
            }
        }
        if (machine == null) {
            throw new IllegalArgumentException("it has no " + MACHINE + " in its Layers, for the machine itself");
        }
        List<Spot> spots = new ArrayList<>(found.size());
        for (Spot spot : found) {
            Spot from = new Spot(spot.x - machine.x, spot.y - machine.y, spot.z - machine.z, spot.part);
            if (Math.max(Math.max(Math.abs(from.x), Math.abs(from.y)), Math.abs(from.z)) > REACH) {
                throw new IllegalArgumentException("its Layers reach more than " + REACH + " blocks from it");
            }
            spots.add(from);
        }
        return new Blueprint(List.copyOf(spots));
    }
}
