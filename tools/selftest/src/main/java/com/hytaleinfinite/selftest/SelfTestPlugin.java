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
        if ("glyphFreeze".equals(System.getProperty("infinite.test"))) {
            getEntityStoreRegistry().registerSystem(new GlyphBreakTests.Reaction());
            getEntityStoreRegistry().registerSystem(new GlyphEncounterTests.Retaliation());
        }
        TestStorage.setup(this);
        ReachTests.setup(this);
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
        getEntityStoreRegistry().registerSystem(new RiftContactTests.Guard());
        getEntityStoreRegistry().registerSystem(new PulverizerGuardTests.Guard());
        getEntityStoreRegistry().registerSystem(new BreakGuard());
        getEntityStoreRegistry().registerSystem(new LatticeStrikeGuard());
        getEntityStoreRegistry().registerSystem(new FieldContactTests.Protection());
        getEntityStoreRegistry().registerSystem(new TreeSettlementTests());
        getEntityStoreRegistry().registerSystem(new AssemblyPracticeTests.Placement());
        getEntityStoreRegistry().registerSystem(new DrillOwnerTests.Contact());
        getEntityStoreRegistry().registerSystem(new PostStockTests.Contact());
        getChunkStoreRegistry().registerSystem(new PostStockTests.Creation());
        if ("automation".equals(System.getProperty("infinite.test")))
            getChunkStoreRegistry().registerSystem(new BatteryObserverTests.Watch());
        getEventRegistry().registerGlobal(EventPriority.LAST, StartWorldEvent.class, event -> {
            String suite = System.getProperty("infinite.test", "");
            boolean accelerator = suite.equals("accelerator") || suite.equals("acceleratorResume");
            String name = event.getWorld().getName();
            if (accelerator && (name.equals("Circuitry_Thermal") || name.equals("Circuitry_Astral"))) {
                // Match the disposable source world's spawn rules. A random hostile can kill the
                // stationary traveller during the blocked return test. Cargo tests spawn their own NPCs.
                var config = event.getWorld().getWorldConfig();
                config.setSpawningNPC(false);
                config.setBlockSpawnersResolved(false);
                config.setIsSpawnMarkersEnabled(false);
                return;
            }
            if ((suite.startsWith("gate") || suite.equals("stockWorld") || suite.equals("transmission")
                    || suite.equals("automation") || suite.equals("augments") || suite.startsWith("glyph") || suite.startsWith("lattice")
                    || suite.equals("circuitryFreeze") || suite.equals("circuitryResume") || accelerator)
                    && !"default".equals(name)) return;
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
