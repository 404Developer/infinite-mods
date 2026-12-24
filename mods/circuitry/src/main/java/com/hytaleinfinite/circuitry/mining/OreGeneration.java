package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.math.util.ChunkUtil;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.IntPredicate;

/**
 * A section's geology depends only on its seed, coordinates and original rock. No neighbouring
 * section, world reference or shared random sequence is needed by a generation worker.
 */
public final class OreGeneration {
    private static final long SALT = 0x39d9f60e64a2b143L;
    private static final int SIZE = ChunkUtil.SIZE;
    private static final int RIM = 3;
    private static final int ATTEMPTS = 16;
    private static final int[][] SPOKES = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}, {0, 1, 0}};

    // Common copper and iron near the surface. Deeper pockets favour gold, cobalt and a reusable core.
    private record Band(int seams, int coreOdds, int iron, int copper, int gold) {
        String metal(SplittableRandom random) {
            int draw = random.nextInt(100);
            return draw < iron ? "Iron" : draw < iron + copper ? "Copper"
                : draw < iron + copper + gold ? "Gold" : "Cobalt";
        }
    }

    private static final Band HIGH = new Band(2, 12, 42, 50, 6);
    private static final Band MIDDLE = new Band(3, 8, 40, 34, 16);
    private static final Band DEEP = new Band(3, 4, 28, 14, 26);

    private OreGeneration() {}

    /** Section-local indices, in the server's block order. Also used by the detached geology fixture. */
    public record Cell(int index, String id) {}

    public static List<Cell> plan(long seed, int sx, int sy, int sz, IntPredicate bareRock) {
        return plan(seed, sx, sy, sz, bareRock, i -> false);
    }

    static List<Cell> plan(long seed, int sx, int sy, int sz, IntPredicate bareRock, IntPredicate clear) {
        int floor = sy * SIZE;
        if (sy < 0 || sy > QuarryPlan.FLOOR / SIZE) {
            return List.of();
        }
        var band = floor < 32 ? DEEP : floor < 96 ? MIDDLE : HIGH;
        var random = new SplittableRandom(seed ^ SALT ^ sx * 0x8CB92BA72F3D8DD7L
            ^ sy * 0xDB4F0B9175AE2165L ^ sz * 0xBBE0563303A4615FL);
        var result = new ArrayList<Cell>();
        var used = new BitSet();
        for (int n = 0; n < band.seams; n++) {
            for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
                int x = random.nextInt(RIM, SIZE - RIM), z = random.nextInt(RIM, SIZE - RIM);
                int y = random.nextInt(floor == 0 ? 6 : RIM, SIZE - RIM);
                // Place the first seam just under a rock face when a column has one in this section.
                if (n == 0) {
                    int top = SIZE - RIM - 1;
                    while (top > y && !bareRock.test(ChunkUtil.indexBlock(x, top, z))) {
                        top--;
                    }
                    y = Math.max(y, top - 1);
                }
                int center = ChunkUtil.indexBlock(x, y, z);
                if (used.get(center) || !bareRock.test(center)) {
                    continue;
                }
                var arms = new ArrayList<Integer>(12);
                int branches = 0;
                int start = random.nextInt(SPOKES.length);
                for (int j = 0; j < SPOKES.length; j++) {
                    int[] d = SPOKES[(start + j) % SPOKES.length];
                    int reach = random.nextInt(1, 4);
                    for (int r = 1; r <= reach; r++) {
                        int i = ChunkUtil.indexBlock(x + d[0] * r, y + d[1] * r, z + d[2] * r);
                        if (used.get(i) || !bareRock.test(i)) {
                            break;
                        }
                        arms.add(i);
                        if (r == 1) {
                            branches++;
                        }
                    }
                }
                if (branches < 3 || arms.size() < 4) {
                    continue;
                }
                String metal = band.metal(random);
                // A second draw keeps the original four metals common near the surface.
                int rare = random.nextInt(100);
                if (band == DEEP && rare < 35) metal = Deposits.GENERATED.get(4 + rare / 5);
                else if (band == MIDDLE && rare < 12) metal = Deposits.GENERATED.get(4 + rare / 6);
                boolean oil = rare >= 91 && band != HIGH;
                boolean node = random.nextInt(band.coreOdds) == 0;
                // Keep the centre ore intact even with a core, so a pick always uncovers a rich seam.
                result.add(new Cell(center, oil ? "Circuitry_Oil_Sand" : Deposits.SEAM + metal));
                used.set(center);
                int core = node ? arms.getLast() : -1;
                for (int i : arms) {
                    result.add(new Cell(i, oil ? "Circuitry_Oil_Sand" : (i == core ? Deposits.NODE : Deposits.SEAM) + metal));
                    used.set(i);
                }
                break;
            }
        }
        ResourceBeds.add(seed, sx, sy, sz, bareRock, clear, used, result);
        return List.copyOf(result);
    }
}
