package com.hytaleinfinite.kinetic.mixing;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hytaleinfinite.api.kinetic.KineticBlock;
import com.hytaleinfinite.api.kinetic.KineticSource;
import com.hytaleinfinite.api.recipe.MachineRecipes;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Blocks;
import com.hytaleinfinite.api.world.CarriedComponent;
import com.hytaleinfinite.api.world.Direction;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafter;
import com.hytaleinfinite.kinetic.crafting.MechanicalCrafters;
import com.hytaleinfinite.kinetic.fan.Fan;
import com.hytaleinfinite.kinetic.logistics.Chute;
import com.hytaleinfinite.kinetic.machine.Millstone;
import com.hytaleinfinite.kinetic.machine.Press;
import com.hytaleinfinite.kinetic.machine.Presses;
import com.hytaleinfinite.kinetic.power.HandCrank;
import java.util.List;
import javax.annotation.Nullable;

/** One detached production machine. Mixing and compacting inputs stay in the basin until completion. */
public final class CarriedProduction {
    public static final String FAN = "Kinetic_Fan";
    public static final String CHUTE = "Kinetic_Chute";
    public static final String SMART_CHUTE = "Kinetic_Smart_Chute";
    public static final String CRAFTER = MechanicalCrafters.BLOCK;
    public static final String MOTOR = "Kinetic_Creative_Motor";
    public static final String BASIN = "Kinetic_Basin";
    public static final String PRESS = "Kinetic_Press";
    public static final String CRANK = "Kinetic_Hand_Crank";
    public static final String MILL = "Kinetic_Millstone";
    public static final String MIXER = "Kinetic_Mixer";

    private static ComponentType<ChunkStore, Fan> fans;
    private static ComponentType<ChunkStore, Chute> chutes;
    private static ComponentType<ChunkStore, HandCrank> cranks;
    private static ComponentType<ChunkStore, Millstone> mills;
    private static ComponentType<ChunkStore, Mixer> mixers;
    private static ComponentType<ChunkStore, Press> presses;
    private static ComponentType<ChunkStore, Basin> basins;

    public static void setup(ComponentType<ChunkStore, Mixer> mixer, ComponentType<ChunkStore, Press> press,
                             ComponentType<ChunkStore, Basin> basin, ComponentType<ChunkStore, Millstone> mill,
                             ComponentType<ChunkStore, HandCrank> crank) {
        cranks = crank;
        mills = mill;
        mixers = mixer;
        presses = press;
        basins = basin;
        CarriedComponent.register(CRANK, cranks);
        CarriedComponent.register(MILL, mills);
        CarriedComponent.register(MOTOR, KineticSource.getComponentType());
        CarriedComponent.register(MIXER, mixers);
        CarriedComponent.register(PRESS, presses);
        CarriedComponent.register(BASIN, basins, Basin::turnOutlet);
    }

    public static void transport(ComponentType<ChunkStore, Fan> fan, ComponentType<ChunkStore, Chute> chute) {
        fans = fan;
        chutes = chute;
        CarriedComponent.register(FAN, fans);
        CarriedComponent.register(CHUTE, chutes, Chute::turnOutlet);
        CarriedComponent.register(SMART_CHUTE, chutes, Chute::turnOutlet);
    }

    public static final BuilderCodec<CarriedProduction> CODEC = BuilderCodec.builder(CarriedProduction.class, CarriedProduction::new)
        .append(new KeyedCodec<>("Fan", Fan.CODEC), CarriedProduction::load, s -> s.data instanceof Fan f ? f : null)
        .documentation("An enclosed fan on the local drive.").add()
        .append(new KeyedCodec<>("Chute", Chute.CODEC), CarriedProduction::load, CarriedProduction::chute)
        .documentation("The carried batch, transit time, inlet rule, cover and outlet.").add()
        .append(new KeyedCodec<>("Crafter", MechanicalCrafter.CODEC), CarriedProduction::load, CarriedProduction::crafter)
        .documentation("Wall face, paid ingredients, recipe lessons and finished work.").add()
        .append(new KeyedCodec<>("Signal", Codec.BOOLEAN), (s, v) -> s.powered = v, s -> s.powered ? true : null)
        .documentation("Remember held power so a lever cannot start a second batch after loading.").add()
        .append(new KeyedCodec<>("Crank", HandCrank.CODEC), CarriedProduction::load, CarriedProduction::crank)
        .documentation("Hand crank gearing. A new hand must supply power after loading.").add()
        .append(new KeyedCodec<>("Millstone", Millstone.CODEC), CarriedProduction::load, s -> s.data instanceof Millstone m ? m : null)
        .documentation("Millstone contents, material selection and recipe progress.").add()
        .append(new KeyedCodec<>("Motor", KineticSource.CODEC), CarriedProduction::load, s -> s.data instanceof KineticSource m ? m : null)
        .documentation("Motor speed and capacity.").add()
        .append(new KeyedCodec<>("Press", Press.CODEC), CarriedProduction::load, s -> s.data instanceof Press p ? p : null)
        .documentation("Press recipes.").add()
        .append(new KeyedCodec<>("Mixer", Mixer.CODEC), CarriedProduction::load, s -> s.data instanceof Mixer m ? m : null)
        .documentation("Mixer settings and recipe progress.").add()
        .append(new KeyedCodec<>("Basin", Basin.CODEC), CarriedProduction::load, CarriedProduction::basin)
        .documentation("Basin contents, product rule and local outlet.").add()
        .append(new KeyedCodec<>("Turns", Codec.FLOAT), (s, v) -> s.turns = Float.isFinite(v) ? v : 0, s -> s.turns)
        .documentation("Turns of the current stroke. Negative while the head is returning.").add()
        .append(new KeyedCodec<>("Recipe", Codec.STRING), (s, v) -> s.recipe = v, s -> s.recipe)
        .documentation("Recipe selected when a press began its stroke.").add().build();

    private Component<ChunkStore> data;
    private boolean powered;
    private float turns;
    private String recipe = "";
    private String model = BASIN;

    private CarriedProduction() {}

    private void load(Component<ChunkStore> component) {
        if (data != null) throw new IllegalArgumentException("Two machine components in one mount");
        data = component;
    }

    @Nullable private static ComponentType<ChunkStore, ?> type(String id) {
        return switch (id) {
            case FAN -> fans;
            case CHUTE, SMART_CHUTE -> chutes;
            case CRAFTER -> MechanicalCrafter.getComponentType();
            case CRANK -> cranks;
            case MILL -> mills;
            case MOTOR -> KineticSource.getComponentType();
            case MIXER -> mixers;
            case PRESS -> presses;
            case BASIN -> basins;
            default -> null;
        };
    }

    public static boolean isChute(String id) { return CHUTE.equals(id) || SMART_CHUTE.equals(id); }

    public static boolean handles(String id) { return type(id) != null; }

    public boolean matches(String id) {
        return switch (id) {
            case FAN -> data instanceof Fan;
            case CHUTE, SMART_CHUTE -> data instanceof Chute c && c.smart() == SMART_CHUTE.equals(id);
            case CRAFTER -> data instanceof MechanicalCrafter;
            case CRANK -> data instanceof HandCrank;
            case MILL -> data instanceof Millstone;
            case MOTOR -> data instanceof KineticSource;
            case MIXER -> data instanceof Mixer;
            case PRESS -> data instanceof Press;
            case BASIN -> data instanceof Basin;
            default -> false;
        };
    }

    @Nullable public static CarriedProduction capture(World world, long pos, String id) {
        var type = type(id);
        if (type == null) return null;
        int x = BlockPos.x(pos), y = BlockPos.y(pos), z = BlockPos.z(pos);
        var current = BlockEntities.get(type, world, x, y, z);
        if (current == null) return null;
        var saved = new CarriedProduction();
        saved.load(current.clone());
        if (saved.data instanceof Chute chute) {
            var rotation = Blocks.rotation(world, x, y, z);
            chute.turnOutlet(face -> face.toLocal(rotation));
        }
        if (saved.data instanceof Basin basin) {
            var rotation = Blocks.rotation(world, x, y, z);
            basin.turnOutlet(face -> face.toLocal(rotation));
        }
        return saved;
    }

    public CarriedProduction copy() {
        var copy = new CarriedProduction();
        copy.load(data.clone());
        copy.powered = powered;
        copy.turns = turns;
        copy.recipe = recipe;
        return copy;
    }

    public void display(boolean posts, @Nullable Direction spout) {
        var base = BlockType.getAssetMap().getAsset(BASIN);
        var variant = base == null ? null : base.getBlockForState(Basins.state(posts, spout));
        model = variant == null ? BASIN : variant.getId();
    }

    @Nullable public Chute chute() { return data instanceof Chute c ? c : null; }

    public String model() {
        if (data instanceof Chute chute) {
            String id = chute.smart() ? SMART_CHUTE : CHUTE;
            var base = BlockType.getAssetMap().getAsset(id);
            var state = chute.mountedState();
            var variant = base == null || state == null ? null : base.getBlockForState(state);
            return variant == null ? id : variant.getId();
        }
        if (!(data instanceof MechanicalCrafter face)) return model;
        var base = BlockType.getAssetMap().getAsset(CRAFTER);
        var variant = base == null ? null : base.getBlockForState(face.state());
        return variant == null ? CRAFTER : variant.getId();
    }

    public boolean signal(boolean high) {
        if (powered == high || !(data instanceof MechanicalCrafter face)) return false;
        powered = high;
        if (high) face.trigger();
        return true;
    }

    @Nullable public MechanicalCrafter crafter() { return data instanceof MechanicalCrafter c ? c : null; }

    @Nullable public Millstone mill() { return data instanceof Millstone mill ? mill : null; }
    @Nullable public Basin basin() { return data instanceof Basin b ? b : null; }
    public List<ItemStack> contents() {
        return switch (data) {
            case Basin b -> b.contents();
            case Chute c -> c.contents();
            case MechanicalCrafter c -> c.contents();
            case Millstone m -> m.contents();
            default -> List.of();
        };
    }

    @Nullable public HandCrank crank() { return data instanceof HandCrank c ? c : null; }

    @Nullable public KineticSource motor() {
        if (data instanceof HandCrank c) return c.drive();
        return data instanceof KineticSource source ? source : null;
    }

    /** Run only against the actual basin on this body. A selection never pays for the output by itself. */
    public boolean advance(@Nullable Basin basin, @Nullable Burner fire, KineticBlock drive, float speed, float seconds, boolean check) {
        float rpm = Math.abs(speed);
        if (rpm == 0 || !Float.isFinite(rpm)) return false;
        if (data instanceof Millstone mill) return mill.grind(rpm, seconds);
        if (basin == null) return false;
        float travel = rpm * seconds / 60;
        if (turns < 0) {
            turns = Math.min(0, turns + travel);
            return true;
        }
        var heat = fire == null ? MachineRecipes.Heat.NONE : fire.heat().forRecipes();
        if (!basin.isPoured()) return false;
        if (data instanceof Mixer mixer) {
            if (rpm < mixer.leastSpeed()) return false;
            if (mixer.mixing == null) {
                if (!check) return false;
                mixer.mixing = Mixes.find(Mixes.of(mixer), basin, heat);
                if (mixer.mixing == null) return false;
            }
            if (!Mixes.ready(mixer.mixing, basin)) {
                mixer.mixing = null;
                mixer.clearBatch();
                turns = -turns;
                return true;
            }
            if (!heat.suffices(mixer.mixing.heat())) return false;
            if (turns < drive.dip()) {
                turns = Math.min(drive.dip(), turns + travel);
            } else if (mixer.stir(rpm, seconds)) {
                var mix = mixer.mixing;
                mixer.clearBatch();
                if (!Mixes.make(mix, basin, heat) || !Mixes.matches(mix, basin, heat)) {
                    turns = -drive.dip();
                    mixer.mixing = null;
                }
            }
            return true;
        }
        if (!(data instanceof Press) || drive.stroke() <= 0) return false;
        if (recipe.isEmpty()) {
            if (!check) return false;
            var mix = Mixes.find(Mixes.compacting(), basin, heat);
            if (mix == null) return false;
            recipe = mix.recipe().getId();
        }
        turns += travel;
        if (turns >= drive.stroke() * Presses.HIT) {
            var mix = Mixes.find(Mixes.compacting(), basin, heat);
            if (mix != null && mix.recipe().getId().equals(recipe)) Mixes.make(mix, basin, heat);
            recipe = "";
            turns = Math.min(0, turns - drive.stroke());
        }
        return true;
    }

    public boolean restore(World world, long pos) {
        return switch (data) {
            case Chute c -> CarriedComponent.restore(world, pos, chutes, c, RotationTuple.NONE, Chute::turnOutlet);
            case Fan f -> CarriedComponent.restore(world, pos, fans, f, RotationTuple.NONE, null);
            case MechanicalCrafter c -> CarriedComponent.restore(world, pos, MechanicalCrafter.getComponentType(), c, RotationTuple.NONE, null);
            case KineticSource m -> CarriedComponent.restore(world, pos, KineticSource.getComponentType(), m, RotationTuple.NONE, null);
            case HandCrank c -> CarriedComponent.restore(world, pos, cranks, c, RotationTuple.NONE, null)
                && KineticSource.set(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos), 0);
            case Millstone m -> CarriedComponent.restore(world, pos, mills, m, RotationTuple.NONE, null);
            case Press p -> CarriedComponent.restore(world, pos, presses, p, RotationTuple.NONE, null);
            case Mixer m -> CarriedComponent.restore(world, pos, mixers, m, RotationTuple.NONE, null);
            case Basin b -> CarriedComponent.restore(world, pos, basins, b, RotationTuple.NONE, Basin::turnOutlet);
            default -> false;
        };
    }
}
