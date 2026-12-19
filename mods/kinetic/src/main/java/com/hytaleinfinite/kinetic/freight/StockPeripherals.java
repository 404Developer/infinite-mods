package com.hytaleinfinite.kinetic.freight;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.assembly.Assemblies;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.kinetic.assembly.MachineOwners;
import com.hytaleinfinite.kinetic.freight.ProgramNotice.Problem;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import javax.annotation.Nullable;

import static com.hytaleinfinite.api.world.BlockPos.*;

/** Explicit, local methods for Stock Link programs. Plugins register their own blocks.
 * No class loading, reflective invocation or arbitrary server commands are exposed to a program. */
public final class StockPeripherals {
    private StockPeripherals() {}

    static final int MAX_ARGS = 4;
    private static final Pattern NAME = Pattern.compile("[A-Z][A-Z0-9_]{0,31}");
    private record Key(String block, String name) {}
    private record Method(int arity, Function function) {}
    private static final ConcurrentHashMap<Key, Method> METHODS = new ConcurrentHashMap<>();

    public record Contact(World world, UUID operator, long link, int x, int y, int z, BlockType target) {}

    @FunctionalInterface
    public interface Function {
        /** Runs synchronously on the world thread. Check device-specific ownership and argument
         * limits here. Do not keep the contact after returning. Null refuses the call. */
        @Nullable Integer call(Contact contact, List<Integer> arguments);
    }

    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    static String name(String input) {
        String method = input.toUpperCase(Locale.ROOT);
        if (!NAME.matcher(method).matches()) throw new Problem("operation");
        return method;
    }

    /** Register one method for a base block ID. Close the registration on plugin shutdown. */
    public static Registration register(String block, String name, int arity, Function function) {
        if (block.isBlank() || arity < 0 || arity > MAX_ARGS) throw new IllegalArgumentException("Invalid block or argument count");
        var key = new Key(block, name(name));
        var method = new Method(arity, Objects.requireNonNull(function));
        if (METHODS.putIfAbsent(key, method) != null) throw new IllegalArgumentException("Duplicate method " + key);
        return () -> METHODS.computeIfPresent(key, (unused, current) -> current == method ? null : current);
    }

    /** Resolve by current block on every step. Recheck the block entity, registration and link
     * after the cancellable event, before giving the plugin control. */
    @Nullable static Integer invoke(World world, long origin, Freight link, StockProgram program, UUID user,
                                    long target, String name, List<Integer> arguments) {
        int x = x(target), y = y(target), z = z(target);
        var block = Blocks.type(world, x, y, z);
        var base = Blocks.withoutState(block);
        if (base == null || base.isUnknown() || base == BlockType.EMPTY) throw new Problem("denied");
        var key = new Key(base.getId(), name);
        var method = METHODS.get(key);
        if (method == null) return null;
        if (method.arity != arguments.size()) throw new Problem("arguments");
        var entity = BlockModule.getBlockEntity(world, x, y, z);
        if (Blocks.base(world, x, y, z) != target || !Assemblies.isReady(world, x, y, z)
                || !MachineOwners.permitUse(world, user, x, y, z, block)
                || !program.current(world, origin, link) || !user.equals(link.programmer())
                || METHODS.get(key) != method || Blocks.type(world, x, y, z) != block
                || Blocks.base(world, x, y, z) != target || !Assemblies.isReady(world, x, y, z)
                || entity != null && !entity.isValid() || !Objects.equals(entity, BlockModule.getBlockEntity(world, x, y, z)))
            throw new Problem("denied");
        var result = method.function.call(new Contact(world, user, origin, x, y, z, block), List.copyOf(arguments));
        if (result == null) throw new Problem("refused");
        return result;
    }
}
