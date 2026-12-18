package com.hytaleinfinite.selftest;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.tick.WorldTicks;
import java.util.concurrent.atomic.AtomicReference;
import javax.annotation.Nonnull;

/** Runs {@link SelfTest} once, in the first world that starts. */
public final class SelfTestPlugin extends JavaPlugin {
    private final AtomicReference<World> first = new AtomicReference<>();
    private SelfTest test;

    public SelfTestPlugin(@Nonnull JavaPluginInit init) {
        super(init);
    }

    @Override
    protected void setup() {
        TestStorage.setup(this);
        FluidContainers.register("SelfTest_Coolant", "Test Coolant");
        FluidContainers.register("SelfTest_Sap", "Test Sap", "SelfTest_Sap_Spring");
        getEntityStoreRegistry().registerSystem(new CanisterTests.Protection());
        getEntityStoreRegistry().registerSystem(new LayerTests.Protection());
        getEntityStoreRegistry().registerSystem(new BeltDrawingTests.Protection());
        getEntityStoreRegistry().registerSystem(new LandscapeTests.Protection());
        getEntityStoreRegistry().registerSystem(new RailWrenchTests.Protection());
        getEntityStoreRegistry().registerSystem(new RailDriverTests.ControlAccess());
        getEntityStoreRegistry().registerSystem(new QuarryCoverTests.BreakProbe());
        getEntityStoreRegistry().registerSystem(new DeployerPermissionTests.Placement());
        getEntityStoreRegistry().registerSystem(new DeployerPermissionTests.Break());
        getEntityStoreRegistry().registerSystem(new DeployerPermissionTests.Use());
        getEntityStoreRegistry().registerSystem(new DeployerPermissionTests.Strike());
        getEntityStoreRegistry().registerSystem(new DriveFaultTests.Protection());
        getEventRegistry().registerGlobal(EventPriority.LAST, StartWorldEvent.class, event -> {
            String suite = System.getProperty("infinite.test", "");
            if ((suite.startsWith("gate") || suite.equals("stockWorld")) && !"default".equals(event.getWorld().getName())) return;
            first.compareAndSet(null, event.getWorld());
        });
    }

    @Override
    protected void start() {
        // The first world may start while dependencies are still enabling their machines.
        // Register here so assertions always see the completed simulation step.
        WorldTicks.register(world -> {
            if (first.get() != world) return;
            if (test == null) {
                test = new SelfTest(world, getLogger());
                test.begin();
            } else {
                test.tick();
            }
        });
    }
}
