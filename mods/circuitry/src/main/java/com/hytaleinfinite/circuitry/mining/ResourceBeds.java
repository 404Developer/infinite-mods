package com.hytaleinfinite.circuitry.mining;

import com.hypixel.hytale.math.util.ChunkUtil;
import java.util.BitSet;
import java.util.List;
import java.util.SplittableRandom;
import java.util.function.IntPredicate;

/**
 * Scattered pockets near the world's floor. Split a 32×32 section into independent
 * 16×16 columns. The same XZ sample can leave a mineral outcrop higher up, without
 * requesting another section, carving bedrock or disturbing existing ore streams.
 */
final class ResourceBeds {
    private static final int SIDE = 16, RADIUS = 6;
    private static final long SALT = 0x2b73ca4d237ba991L;

    private ResourceBeds() {}

    private enum Mix {
        BASE(350, 40, "Copper", "Copper", "Copper", "Iron", "Iron", "Cobalt", "Cobalt", "Charcoal", "Charcoal"),
        CRYSTAL(380, 30, "Gold", "Cobalt", "BlueCrystal", "BlueCrystal", "RedCrystal", "RedCrystal", "RedCrystal"),
        GEM(500, 20, "Diamond", "Diamond", "Gold", "Emerald", "Uranium", "Silver");

        final int spacing, chance;
        final String[] resources;

        Mix(int spacing, int chance, String... resources) {
            this.spacing = spacing;
            this.chance = chance;
            this.resources = resources;
        }

        String draw(SplittableRandom random) {
            return resources[random.nextInt(resources.length)];
        }
    }

    static void add(long seed, int sx, int sy, int sz, IntPredicate rock, IntPredicate clear,
                    BitSet used, List<OreGeneration.Cell> result) {
        for (int px = 0; px < ChunkUtil.SIZE; px += SIDE) {
            for (int pz = 0; pz < ChunkUtil.SIZE; pz += SIDE) {
                long stream = seed ^ SALT ^ (sx * 2L + px / SIDE) * 0x7671cfe5889cef49L
                    ^ (sz * 2L + pz / SIDE) * 0xf1272cf52b2891bbL;
                for (var mix : Mix.values()) {
                    var random = new SplittableRandom(stream + mix.spacing);
                    if (random.nextInt(mix.spacing) != 0) continue;
                    int x = px + random.nextInt(RADIUS, SIDE - RADIUS);
                    int z = pz + random.nextInt(RADIUS, SIDE - RADIUS);
                    String lead = mix.draw(random);
                    if (sy == 0) floor(x, z, lead, mix, random, rock, used, result);
                    outcrop(x, z, sy, lead, rock, clear, used, result);
                }
            }
        }
    }

    /** Two irregular layers in solid virgin rock above bedrock. A short mineral stripe
     * on top gives a conventional pick and the drill a second way into the same bed. */
    private static void floor(int x, int z, String lead, Mix mix, SplittableRandom random, IntPredicate rock,
                              BitSet used, List<OreGeneration.Cell> result) {
        for (int dx = -RADIUS; dx <= RADIUS; dx++) {
            for (int dz = -RADIUS; dz <= RADIUS; dz++) {
                int r2 = dx * dx + dz * dz;
                if (r2 > RADIUS * RADIUS) continue;
                for (int y = 5; y <= 6; y++) {
                    if (r2 > (y == 5 ? 21 : 32) + random.nextInt(5) || random.nextInt(100) >= mix.chance) continue;
                    write(x + dx, y, z + dz, Deposits.NODE + mix.draw(random), rock, used, result);
                }
                if (r2 <= 6 && Math.abs(dz) <= 1) {
                    write(x + dx, 7, z + dz, Deposits.SEAM + lead, rock, used, result);
                }
            }
        }
    }

    /** Use only existing rock faces open to the top of this section. Air, fluids,
     * soil, old terrain, player structures and unloaded neighbours stay untouched. */
    private static void outcrop(int x, int z, int sy, String lead, IntPredicate rock, IntPredicate clear,
                                BitSet used, List<OreGeneration.Cell> result) {
        int y = ChunkUtil.SIZE - 1;
        while (y >= 0 && clear.test(ChunkUtil.indexBlock(x, y, z))) y--;
        if (y < 0 || y == ChunkUtil.SIZE - 1 || sy == 0 && y < 16 || !rock.test(ChunkUtil.indexBlock(x, y, z))) return;
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            if (dx * dx + dz * dz > 9 || !clear.test(ChunkUtil.indexBlock(x + dx, y + 1, z + dz))) continue;
            write(x + dx, y, z + dz, Deposits.SEAM + lead, rock, used, result);
        }
    }

    private static void write(int x, int y, int z, String id, IntPredicate rock, BitSet used,
                              List<OreGeneration.Cell> result) {
        int cell = ChunkUtil.indexBlock(x, y, z);
        if (used.get(cell) || !rock.test(cell)) return;
        used.set(cell);
        result.add(new OreGeneration.Cell(cell, id));
    }
}
