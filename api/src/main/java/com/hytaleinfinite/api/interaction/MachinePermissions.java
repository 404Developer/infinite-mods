package com.hytaleinfinite.api.interaction;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.Direction;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.annotation.Nullable;

/**
 * Claim checks for mechanical hands, including moving hands with no player in the target world.
 * Called on the target world thread. Policies must be read-only and may be asked several times
 * before contact. DENY wins over every grant, including a previously approved stroke. ALLOW
 * can grant a new unattended stroke but can never override a cancelled live player event.
 */
public final class MachinePermissions {
    public enum Decision { PASS, ALLOW, DENY }
    public enum Kind { PLACE, BREAK, USE, ATTACK }

    /** Position is the contact cell. Direction is the travel of the hand towards that cell.
     * Empty hands carry ItemStack.EMPTY. Unbound machines have no builder. */
    public record Contact(World world, @Nullable UUID builder, int x, int y, int z, Direction direction,
                          Kind kind, String action, BlockType target, ItemStack hand, String product) {}

    @FunctionalInterface
    public interface Policy {
        Decision check(Contact contact);
    }

    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    private static final CopyOnWriteArrayList<Policy> POLICIES = new CopyOnWriteArrayList<>();

    private MachinePermissions() {}

    /** Close the returned registration on plugin shutdown. */
    public static Registration register(Policy policy) {
        Objects.requireNonNull(policy);
        Policy entry = policy::check;
        POLICIES.add(entry);
        return () -> POLICIES.remove(entry);
    }

    public static boolean registered() { return !POLICIES.isEmpty(); }

    public static Decision check(Contact contact) {
        var result = Decision.PASS;
        for (var policy : POLICIES) {
            try {
                var vote = policy.check(contact);
                if (vote == null || vote == Decision.DENY) return Decision.DENY;
                if (vote == Decision.ALLOW) result = Decision.ALLOW;
            } catch (RuntimeException failure) {
                return Decision.DENY;
            }
        }
        return result;
    }
}
