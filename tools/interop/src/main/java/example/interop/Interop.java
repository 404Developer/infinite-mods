package example.interop;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.protocol.BenchType;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.hytaleinfinite.api.Registrations;
import com.hytaleinfinite.api.energy.EnergyLookup;
import com.hytaleinfinite.api.energy.Rechargeable;
import com.hytaleinfinite.api.entity.ExperienceProvider;
import com.hytaleinfinite.api.entity.ServiceDose;
import com.hytaleinfinite.api.fluid.FluidContainers;
import com.hytaleinfinite.api.fluid.FluidLookup;
import com.hytaleinfinite.api.item.Containers;
import com.hytaleinfinite.api.item.ItemLookup;
import com.hytaleinfinite.api.inspect.Inspector;
import com.hytaleinfinite.api.interaction.MachinePermissions;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.Direction;
import java.util.UUID;
import com.hytaleinfinite.api.world.BlockEntities;

/** Test plugin with its own items and independently saved storage. No gameplay-mod dependencies. */
public final class Interop extends JavaPlugin {
    private static final UUID TRUSTED = new UUID(0,45);
    private final Registrations registrations = new Registrations();

    public Interop(JavaPluginInit init) { super(init); }

    @Override protected void setup() {
        FluidContainers.register("Trial:Brine","Brine");
        var bench = getChunkStoreRegistry().registerComponent(Bench.class,"TrialBench",Bench.CODEC);
        getChunkStoreRegistry().registerSystem(new Bench.Identity(bench));
        var lessons = new Lessons(getEntityStoreRegistry().registerComponent(Lessons.Account.class,"TrialLessons",Lessons.Account.CODEC));
        getEntityStoreRegistry().registerSystem(new Lessons.Veto());
        getEntityStoreRegistry().registerSystem(lessons.new Award());
        registrations.record(() -> {
            // Only the metered version of the crafted lens takes power. Its serial and
            // all unrelated metadata belong to this add-on throughout a charge.
            Registrations.undo(Rechargeable.register(stack -> {
                if (!"Trial_Lens".equals(stack.getItemId())) return null;
                Long stored = stack.getFromMetadataOrNull("TrialCharge", Codec.LONG);
                return stored == null || stored < 0 || stored > 12_037 ? null
                    : new Rechargeable(stored, 12_037, 137, true,
                        credit -> stack.withMetadata("TrialCharge", Codec.LONG, credit));
            }));
            Registrations.undo(ExperienceProvider.register(lessons));
            Registrations.undo(ServiceDose.register(new ServiceDose("Trial_Tonic",ServiceDose.Kind.HEALTH,
                "Trial_Restore","Trial_Cup")));
            Registrations.undo(ServiceDose.register(new ServiceDose("Trial_Draught",ServiceDose.Kind.HEALTH,
                "Trial_Bitter","Trial_Cup")));
            Containers.registerPortable("Trial_Satchel");
            Containers.registerPortable("Trial_Harness","TrialPocket");
            // A sealed device claims only its four horizontal neighbours. The policy also
            // applies to handles obtained before the stopper was fitted.
            var claim = MachinePermissions.register(contact -> {
                if (TRUSTED.equals(contact.builder())) return MachinePermissions.Decision.PASS;
                for (var face : Direction.ALL) {
                    if (face.dy!=0) continue;
                    var neighbour = BlockEntities.get(bench,contact.world(),contact.x()+face.dx,contact.y(),contact.z()+face.dz);
                    if (neighbour!=null && !neighbour.open()) return MachinePermissions.Decision.DENY;
                }
                return MachinePermissions.Decision.PASS;
            });
            Registrations.undo(claim::close);
            Inspector.register((world,x,y,z,lines) -> {
                if (BlockEntities.get(bench,world,x,y,z)==null) return;
                var outputs = MachineRecipes.automatic(BenchType.Crafting).stream()
                    .filter(r -> r.getPrimaryOutput()!=null).map(r -> r.getPrimaryOutput().getItemId())
                    .filter(id -> id!=null && id.startsWith("Stowage_")).distinct().sorted().toList();
                lines.add("Recipe count / " + outputs.size());
                for (String id : outputs) lines.add("Recipe / " + id);
            });
            ItemLookup.registerComponent(bench);
            FluidLookup.registerComponent(bench);
            EnergyLookup.registerProvider((world,x,y,z,face) -> {
                var host = BlockEntities.get(bench,world,x,y,z);
                return host==null ? null : host.power(world,x,y,z,face,
                    () -> BlockEntities.get(bench,world,x,y,z)==host);
            });
        });
    }

    @Override protected void shutdown() { registrations.close(); }
}
