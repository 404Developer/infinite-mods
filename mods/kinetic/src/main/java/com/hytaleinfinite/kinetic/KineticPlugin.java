package com.hytaleinfinite.kinetic;

import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import javax.annotation.Nonnull;

/**
 * Infinite Kinetic: rotational power. Its shafts, cogwheels and motors are plain block data on the
 * Infinite API's rotation networks; machines with behaviour of their own register here.
 */
public final class KineticPlugin extends JavaPlugin {
    public KineticPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }
}
