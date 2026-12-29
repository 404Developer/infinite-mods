package com.hytaleinfinite.lattice;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.util.Config;
import java.util.Locale;

/** Server settings shared by loaded worlds. Each world applies channel changes during its network step. */
final class LatticeSettings {
    static final BuilderCodec<LatticeSettings> CODEC=BuilderCodec.builder(LatticeSettings.class,LatticeSettings::new)
        .append(new KeyedCodec<>("ChannelMode",Codec.STRING),
            (s,v)->s.mode=ChannelMode.valueOf(v.strip().toUpperCase(Locale.ROOT)),s->s.mode.label())
        .documentation("Channel limits for all worlds. Choose default, x2, x3, x4 or infinite.").add()
        .append(new KeyedCodec<>("ImportBusMin",Codec.INTEGER),(s,v)->s.imports.min=v,s->s.imports.min)
        .documentation("Shortest polling interval for Adaptive import buses, in twentieths of a second.").add()
        .append(new KeyedCodec<>("ImportBusMax",Codec.INTEGER),(s,v)->s.imports.max=v,s->s.imports.max)
        .documentation("Longest idle interval for Adaptive import buses, in twentieths of a second.").add()
        .append(new KeyedCodec<>("ExportBusMin",Codec.INTEGER),(s,v)->s.exports.min=v,s->s.exports.min)
        .documentation("Shortest polling interval for Adaptive export buses, in twentieths of a second.").add()
        .append(new KeyedCodec<>("ExportBusMax",Codec.INTEGER),(s,v)->s.exports.max=v,s->s.exports.max)
        .documentation("Longest idle interval for Adaptive export buses, in twentieths of a second.").add()
        .append(new KeyedCodec<>("StorageBusMin",Codec.INTEGER),(s,v)->s.storageScan.min=v,s->s.storageScan.min)
        .documentation("Shortest interval for observing Storage Bus inventory changes in twentieths of a second.").add()
        .append(new KeyedCodec<>("StorageBusMax",Codec.INTEGER),(s,v)->s.storageScan.max=v,s->s.storageScan.max)
        .documentation("Longest interval for observing Storage Bus inventory changes in twentieths of a second.").add()
        .append(new KeyedCodec<>("METunnelMin",Codec.INTEGER),(s,v)->s.trunkScan.min=v,s->s.trunkScan.min)
        .documentation("Shortest interval for checking Network Tunnel routing in twentieths of a second.").add()
        .append(new KeyedCodec<>("METunnelMax",Codec.INTEGER),(s,v)->s.trunkScan.max=v,s->s.trunkScan.max)
        .documentation("Longest interval for checking Network Tunnel routing in twentieths of a second.").add()
        .append(new KeyedCodec<>("LightTunnelMin",Codec.INTEGER),(s,v)->s.lighting.min=v,s->s.lighting.min)
        .documentation("Shortest interval between Light Tunnel ambient samples in twentieths of a second.").add()
        .append(new KeyedCodec<>("LightTunnelMax",Codec.INTEGER),(s,v)->s.lighting.max=v,s->s.lighting.max)
        .documentation("Longest interval between Light Tunnel ambient samples in twentieths of a second.").add()
        .append(new KeyedCodec<>("VibrationChamberMin",Codec.INTEGER),(s,v)->s.combustion.min=v,s->s.combustion.min)
        .documentation("Shortest interval between Vibration Chamber power deliveries in twentieths of a second.").add()
        .append(new KeyedCodec<>("VibrationChamberMax",Codec.INTEGER),(s,v)->s.combustion.max=v,s->s.combustion.max)
        .documentation("Longest interval between Vibration Chamber power deliveries in twentieths of a second.").add()
        .append(new KeyedCodec<>("InterfaceMin",Codec.INTEGER),(s,v)->s.refill.min=v,s->s.refill.min)
        .documentation("Shortest time between Interface restocking attempts in twentieths of a second.").add()
        .append(new KeyedCodec<>("InterfaceMax",Codec.INTEGER),(s,v)->s.refill.max=v,s->s.refill.max)
        .documentation("Longest time between retries on an unfilled Interface in twentieths of a second.").add()
        .append(new KeyedCodec<>("AnnihilationPlaneMin",Codec.INTEGER),(s,v)->s.picker.min=v,s->s.picker.min)
        .documentation("Shortest interval between successful Annihilation Plane pickups, in twentieths of a second.").add()
        .append(new KeyedCodec<>("AnnihilationPlaneMax",Codec.INTEGER),(s,v)->s.picker.max=v,s->s.picker.max)
        .documentation("How long a blocked Annihilation Plane waits to retry, in twentieths of a second.").add()
        .append(new KeyedCodec<>("InscriberMin",Codec.INTEGER),(s,v)->s.press.min=v,s->s.press.min)
        .documentation("Shortest interval for Inscriber work and stroke, in twentieths of a second.").add()
        .append(new KeyedCodec<>("InscriberMax",Codec.INTEGER),(s,v)->s.press.max=v,s->s.press.max)
        .documentation("Longest interval for blocked automatic push attempts, in twentieths of a second.").add()
        .append(new KeyedCodec<>("ChargerMin",Codec.INTEGER),(s,v)->s.chargerClock.min=v,s->s.chargerClock.min)
        .documentation("Shortest interval for Charger cycles, in twentieths of a second.").add()
        .append(new KeyedCodec<>("ChargerMax",Codec.INTEGER),(s,v)->s.chargerClock.max=v,s->s.chargerClock.max)
        .documentation("Longest interval for Charger startup, in twentieths of a second.").add()
        .append(new KeyedCodec<>("IOPortMin",Codec.INTEGER),(s,v)->s.ports.min=v,s->s.ports.min)
        .documentation("Shortest polling interval for continuous I/O Ports, in twentieths of a second.").add()
        .append(new KeyedCodec<>("IOPortMax",Codec.INTEGER),(s,v)->s.ports.max=v,s->s.ports.max)
        .documentation("Longest idle interval for continuous I/O Ports, in twentieths of a second.").add()
        .append(new KeyedCodec<>("UnsupportedDeveloperTools",Codec.BOOLEAN),(s,v)->s.developerTools=v,s->s.developerTools)
        .documentation("List the seven optional Lab tools and machines in Creative categories. The Lab Probe stays listed.").add()
        .append(new KeyedCodec<>("BlockUpdateLog",Codec.BOOLEAN),(s,v)->s.diagnostic(LatticeTrace.BLOCK,v),
            s->s.logs.contains(LatticeTrace.BLOCK))
        .documentation("Log network updates and their coordinates.").add()
        .append(new KeyedCodec<>("GridLog",Codec.BOOLEAN),(s,v)->s.diagnostic(LatticeTrace.GRID,v),
            s->s.logs.contains(LatticeTrace.GRID))
        .documentation("Log channel routing and power transitions.").add()
        .append(new KeyedCodec<>("CraftingLog",Codec.BOOLEAN),(s,v)->s.diagnostic(LatticeTrace.CRAFTING,v),
            s->s.logs.contains(LatticeTrace.CRAFTING))
        .documentation("Log automatic crafting requests, starts, cancellations and completions.").add()
        .append(new KeyedCodec<>("DebugLog",Codec.BOOLEAN),(s,v)->s.diagnostic(LatticeTrace.DEBUG,v),
            s->s.logs.contains(LatticeTrace.DEBUG))
        .documentation("Log network rebuild timing and add calculation details to the crafting log.").add()
        .append(new KeyedCodec<>("ChunkLoggerTrace",Codec.BOOLEAN),(s,v)->s.diagnostic(LatticeTrace.TRACE,v),
            s->s.logs.contains(LatticeTrace.TRACE))
        .documentation("Include the Java call stack when chunk logging is enabled.").add()
        .append(new KeyedCodec<>("CraftingCalculationTimePerTick",Codec.INTEGER),
            (s,v)->s.craftingTime=Math.max(0,v),s->s.craftingTime)
        .documentation("Milliseconds per game tick shared by order previews in each world. Minimum one microsecond per active preview.").add()
        .append(new KeyedCodec<>("ForgeEnergyRatio",Codec.DOUBLE),
            (s,v)->s.forgeMicros=Math.round(bounded(v,0.000001,1_000_000)*1_000_000),s->s.forgeMicros/1_000_000d)
        .documentation("Lattice E per FE, to six decimal places. A physical pack input supplies two FE per E. The default 0.5 keeps 1:1 transfer.").add()
        .append(new KeyedCodec<>("PowerUsageMultiplier",Codec.DOUBLE),(s,v)->s.usage=Power.Usage.of(v),s->s.usage.multiplier())
        .documentation("Network operating costs, 0.01 to 1000000. Stored and transferred energy keeps its face value.").add()
        .append(new KeyedCodec<>("TunnelEnergyCost",Codec.DOUBLE),(s,v)->s.energyCost=rate(v),s->s.energyCost/1_000_000d)
        .documentation("Network energy spent per unit sent through a power tunnel, between 0 and 1.").add()
        .append(new KeyedCodec<>("TunnelTransportCost",Codec.DOUBLE),(s,v)->s.cargoCost=rate(v),s->s.cargoCost/1_000_000d)
        .documentation("Network energy spent per item or per 125 mB sent through a tunnel, between 0 and 1.").add()
        .append(new KeyedCodec<>("MatterBallCost",Codec.INTEGER),
            (s,v)->s.ballCost=Math.clamp(v,1,2097152),s->s.ballCost)
        .documentation("Condenser units required per Matter Ball. One unit is one item or 125 mB.").add()
        .append(new KeyedCodec<>("SingularityCost",Codec.INTEGER),
            (s,v)->s.singularityCost=Math.clamp(v,1,2097152),s->s.singularityCost)
        .documentation("Condenser units required per Singularity.").add()
        .append(new KeyedCodec<>("ResonanceGeneratorRate",Codec.DOUBLE),
            (s,v)->s.resonance=millis(v,0,1_000_000),s->s.resonance/1000d)
        .documentation("Fuel-free output per twentieth of a second, shared by one generator per power network.").add()
        .append(new KeyedCodec<>("BaseEnergyPerFuelTick",Codec.DOUBLE),
            (s,v)->s.perFuel=millis(v,0.1,1000),s->s.perFuel/1000d)
        .documentation("Base energy per fuel tick. Charcoal supplies 1600 fuel ticks.").add()
        .append(new KeyedCodec<>("MinEnergyPerGameTick",Codec.INTEGER),
            (s,v)->s.low=Math.clamp(v,0,1000),s->s.low)
        .documentation("Minimum Vibration Chamber output per twentieth of a second at full storage.").add()
        .append(new KeyedCodec<>("BaseMaxEnergyPerGameTick",Codec.INTEGER),
            (s,v)->s.high=Math.clamp(v,1,1000),s->s.high)
        .documentation("Maximum Vibration Chamber output per twentieth of a second before Speed Cards.").add()
        .append(new KeyedCodec<>("GridEnergyStoragePerNode",Codec.INTEGER),
            (s,v)->s.nodeCapacity=Math.clamp(v,1,1_000_000),s->s.nodeCapacity)
        .documentation("Energy capacity carried by each connected Lattice node.").add()
        .append(new KeyedCodec<>("ChargerChargeRate",Codec.DOUBLE),
            (s,v)->s.charger=bounded(v,0.001,1000),s->s.charger)
        .documentation("Speed multiplier when a Charger transfers power into a rechargeable item.").add()
        .append(new KeyedCodec<>("WirelessBaseRange",Codec.DOUBLE),
            (s,v)->s.radioBase=bounded(v,0,65536),s->s.radioBase)
        .documentation("Access point radius in blocks before boosters.").add()
        .append(new KeyedCodec<>("WirelessBoosterRangeMultiplier",Codec.DOUBLE),
            (s,v)->s.radioStep=bounded(v,0,65536),s->s.radioStep)
        .documentation("Additional radius per powered booster term.").add()
        .append(new KeyedCodec<>("WirelessBoosterExp",Codec.DOUBLE),
            (s,v)->s.radioExponent=bounded(v,0.01,8),s->s.radioExponent)
        .documentation("Exponent applied to the number of range boosters.").add()
        .append(new KeyedCodec<>("WirelessBaseCost",Codec.DOUBLE),
            (s,v)->s.radioCost=bounded(v,0,1_000_000),s->s.radioCost)
        .documentation("Access point energy per twentieth of a second before boosters.").add()
        .append(new KeyedCodec<>("WirelessCostMultiplier",Codec.DOUBLE),
            (s,v)->s.radioFactor=bounded(v,0,1_000_000),s->s.radioFactor)
        .documentation("Energy multiplier for additional boosters.").add()
        .append(new KeyedCodec<>("WirelessHighWirelessCount",Codec.DOUBLE),
            (s,v)->s.radioScale=bounded(v,1,65536),s->s.radioScale)
        .documentation("The booster count where their energy use reaches a quadratic curve.").add()
        .append(new KeyedCodec<>("WirelessTerminalDrainMultiplier",Codec.DOUBLE),
            (s,v)->s.radioUse=bounded(v,0,1000),s->s.radioUse)
        .documentation("Terminal energy per block to the nearest usable radio per twentieth of a second.").add()
        .append(new KeyedCodec<>("WirelessTerminalBattery",Codec.INTEGER),
            (s,v)->s.radioBattery=Math.clamp(v,400,500_000_000),s->s.radioBattery)
        .documentation("Energy in one wireless terminal battery, before Energy Cards.").add()
        .append(new KeyedCodec<>("PortableCellBattery",Codec.INTEGER),
            (s,v)->s.portable=Math.clamp(v,10,66666),s->s.portable)
        .documentation("Base capacity of a portable cell in E. One Energy Card gives 9 times this capacity and two give 17 times. "
            + "Disassembly requires 200,000 E or less to fit the recovered Energy Cell.").add()
        .append(new KeyedCodec<>("ChargedStaffBattery",Codec.INTEGER),
            (s,v)->s.staff=Math.clamp(v,1,500_000_000),s->s.staff)
        .documentation("Energy capacity of a Charged Staff.").add()
        .append(new KeyedCodec<>("EntropyManipulatorBattery",Codec.INTEGER),
            (s,v)->s.entropy=Math.clamp(v,1,500_000_000),s->s.entropy)
        .documentation("Entropy Manipulator capacity. Each use requires at least 1,601 E.").add()
        .append(new KeyedCodec<>("ColourApplicatorBattery",Codec.INTEGER),
            (s,v)->s.applicator=Math.clamp(v,1,500_000_000),s->s.applicator)
        .documentation("Colour Applicator base capacity. One Energy Card gives 9 times capacity and two give 17 times.").add()
        .append(new KeyedCodec<>("MatterCannonBattery",Codec.INTEGER),
            (s,v)->s.cannon=Math.clamp(v,1,500_000_000),s->s.cannon)
        .documentation("Matter Cannon base capacity. One Energy Card gives 9 times capacity and two give 17 times.").add()
        .append(new KeyedCodec<>("SpatialPowerMultiplier",Codec.DOUBLE),
            (s,v)->s.spatialBase=bounded(v,0,10_000_000),s->s.spatialBase)
        .documentation("Base energy per block of the pylon span product.").add()
        .append(new KeyedCodec<>("SpatialPowerExponent",Codec.DOUBLE),
            (s,v)->s.spatialExponent=bounded(v,1,4),s->s.spatialExponent)
        .documentation("Cost exponent for inefficient fields. More pylons reduce this towards one.").add()
        .append(new KeyedCodec<>("SpatialBlockAllowList",Codec.STRING_ARRAY),
            (s,v)->s.allowSpatial=blockIds(v),s->s.allowSpatial.toArray(String[]::new))
        .documentation("Extra falling or explosive block IDs eligible for spatial swaps. Component, structural and permission checks still apply.").add()
        .append(new KeyedCodec<>("SpatialBlockDenyList",Codec.STRING_ARRAY),
            (s,v)->s.denySpatial=blockIds(v),s->s.denySpatial.toArray(String[]::new))
        .documentation("Keep these blocks in place on both sides of a spatial swap. Overrides the allow list. Base IDs include every state.").add()
        .append(new KeyedCodec<>("SpatialAnchorEnableRandomTicks",Codec.BOOLEAN),
            (s,v)->s.anchorTicks=v,s->s.anchorTicks)
        .documentation("Allow natural random block ticks in unattended Spatial Anchor sections. Machines remain powered either way.").add()
        .append(new KeyedCodec<>("FormationPlaneEntityLimit",Codec.INTEGER),
            (s,v)->s.dropLimit=Math.clamp(v,0,4096),s->s.dropLimit)
        .documentation("Stop dropping stacks into a block holding this many loose item entities.").add()
        .append(new KeyedCodec<>("GrowthAcceleratorSpeed",Codec.INTEGER),
            (s,v)->s.growthTicks=Math.clamp(v,1,100),s->s.growthTicks)
        .documentation("Twentieths of a second between powered growth trials. Smaller intervals are faster.").add()
        .append(new KeyedCodec<>("AnnihilationPlaneSkyDustGeneration",Codec.BOOLEAN),
            (s,v)->s.skyDust=v,s->s.skyDust)
        .documentation("Allow upward Annihilation Planes to gather Sky Dust at the top of the world.").add()
        .append(new KeyedCodec<>("AnnihilationPlaneSkyDustTicks",Codec.INTEGER),
            (s,v)->s.skyTicks=v,s->s.skyTicks)
        .documentation("Powered time per Sky Dust in twentieths of a second. Use 100 for the earlier five-second interval.").add()
        .append(new KeyedCodec<>("SpawnPressesInMeteorites",Codec.BOOLEAN),
            (s,v)->s.meteorPresses=v,s->s.meteorPresses)
        .documentation("Generate new meteor cores containing the four presses.").add()
        .append(new KeyedCodec<>("SpawnFlawlessOnly",Codec.BOOLEAN),
            (s,v)->s.flawless=v,s->s.flawless)
        .documentation("Use only flawless budding prisms inside newly generated meteorites.").add()
        .append(new KeyedCodec<>("CannonBlockDamage",Codec.BOOLEAN),(s,v)->s.cannonDamage=v,s->s.cannonDamage)
        .documentation("Allow ammunition to damage terrain where permitted.").add()
        .append(new KeyedCodec<>("ChargeBlockDamage",Codec.BOOLEAN),(s,v)->s.chargeDamage=v,s->s.chargeDamage)
        .documentation("Allow Pulse Charges to remove terrain when no claims provider is registered.").add()
        .build();

    private static volatile LatticeSettings current=new LatticeSettings();
    private volatile ChannelMode mode=ChannelMode.DEFAULT;
    private boolean cannonDamage=true,chargeDamage=true;
    private int energyCost=25000,cargoCost=25000;
    private int resonance=20000,perFuel=5000,low=4,high=40;
    /** One interval is one twentieth of a second, independent of world TPS.
     * Normalize only after decoding so the JSON field order does not matter. */
    static final class Polling {
        private int min,max;
        Polling(int min,int max) { this.min=min; this.max=max; }
        private void normalize() {
            min=Math.max(1,min);
            max=Math.max(min,max);
        }
        int initial() { return min+(max-min)/2; }
        int adjust(int period,boolean active) {
            return Math.clamp((long)period+(active ? -2 : 1),min,max);
        }
        int period(boolean active) { return active ? min : max; }
    }
    private final Polling imports=new Polling(5,40);
    private final Polling exports=new Polling(5,60);
    private final Polling storageScan=new Polling(5,60);
    private final Polling trunkScan=new Polling(5,20);
    static Polling storagePolling() { return current.storageScan; }
    static Polling trunkPolling() { return current.trunkScan; }
    private final Polling lighting=new Polling(5,60);
    static Polling lightPolling() { return current.lighting; }
    private final Polling combustion=new Polling(10,40);
    static Polling burnPolling() { return current.combustion; }
    private final Polling refill=new Polling(5,120);
    static Polling interfacePolling() { return current.refill; }
    private final Polling picker=new Polling(2,120);
    static Polling planePolling() { return current.picker; }
    private final Polling press=new Polling(1,20);
    private final Polling chargerClock=new Polling(10,10);
    static Polling pressPolling() { return current.press; }
    static Polling chargerPolling() { return current.chargerClock; }
    private final Polling ports=new Polling(1,5);
    static Polling busPolling(boolean export) { return export ? current.exports : current.imports; }
    static Polling portPolling() { return current.ports; }

    private int nodeCapacity=25;
    private boolean developerTools;
    static boolean developerTools() { return current.developerTools; }
    private int craftingTime=5;
    static int craftingTime() { return current.craftingTime; }
    private long forgeMicros=500_000;
    static long forgeMicros() { return current.forgeMicros; }
    static double forgeEnergy() { return forgeMicros()/1_000_000d; }
    private double charger=1;
    private double radioBase=16;
    private double radioStep=1;
    private final java.util.EnumSet<LatticeTrace> logs=java.util.EnumSet.noneOf(LatticeTrace.class);
    private void diagnostic(LatticeTrace category,boolean enabled) {
        if (enabled) logs.add(category);
        else logs.remove(category);
    }

    private Power.Usage usage=Power.Usage.of(1);
    static Power.Usage usage() { return current.usage; }
    private double radioExponent=1.5;
    private double radioCost=8;
    private double radioFactor=1;
    private double radioScale=64;
    private double radioUse=1;
    private int radioBattery=1_600_000;
    private int portable=20_000;
    private int staff=8000;
    private int entropy=200_000;
    private int applicator=20_000;
    private int cannon=200_000;
    private static double bounded(double value,double min,double max) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Expected a finite number");
        return Math.clamp(value,min,max);
    }

    static int nodeCapacity() { return current.nodeCapacity; }
    static int radioBattery() { return current.radioBattery; }
    static int portable() { return current.portable; }
    static int cannon() { return current.cannon; }
    static int applicator() { return current.applicator; }
    static int staff() { return current.staff; }
    static int entropy() { return current.entropy; }
    static long chargerMicros(int speed,long perTick,int elapsed) {
        // Keep sub-unit charge across checks. Math.round saturates at
        // Long.MAX_VALUE, so leave space for the previous fraction.
        return Math.min(Long.MAX_VALUE-999_999,Math.round(1_000_000.0*elapsed*perTick*(1+2*speed)*current.charger));
    }

    static double range(int count) {
        return Math.min(65536,current.radioBase+current.radioStep*Math.pow(count,current.radioExponent));
    }

    // 5 grid updates per second. Cap extreme administrator-supplied curves
    // before combining them with the demand of other devices.
    static double broadcast(int count) {
        double power=current.radioCost+current.radioFactor*Math.pow(count,1+count/current.radioScale);
        return 4*Math.min(1_000_000_000,power);
    }

    static long reception(double distance) { return Math.round(20*current.radioUse*distance); }

    private double spatialBase=1250;
    private double spatialExponent=1.35;
    private boolean anchorTicks=true;
    static boolean anchorTicks() { return current.anchorTicks; }
    private int dropLimit=128;
    private int growthTicks=10;
    private boolean skyDust=true;
    private int skyTicks=200;
    static int skyTicks() { return current.skyTicks; }
    private boolean meteorPresses=true;
    private boolean flawless=false;
    private java.util.Set<String> allowSpatial=java.util.Set.of(),denySpatial=java.util.Set.of();
    private static java.util.Set<String> blockIds(String[] values) {
        var ids=new java.util.LinkedHashSet<String>();
        for (var id:values) if (id!=null && !id.isBlank()) ids.add(id.strip());
        return java.util.Collections.unmodifiableSet(ids);
    }
    static boolean allowSpatial(String base,String state) {
        return current.allowSpatial.contains(base) || current.allowSpatial.contains(state);
    }
    static boolean denySpatial(String base,String state) {
        return current.denySpatial.contains(base) || current.denySpatial.contains(state);
    }
    static double spatialBase() { return current.spatialBase; }
    static double spatialExponent() { return current.spatialExponent; }
    static int dropLimit() { return current.dropLimit; }
    static int growthTicks() { return current.growthTicks; }
    static boolean skyDust() { return current.skyDust; }
    static boolean meteorPresses() { return current.meteorPresses; }
    static boolean flawless() { return current.flawless; }
    private int ballCost=256,singularityCost=256000;
    static int unitCost(boolean ball) { return ball ? current.ballCost : current.singularityCost; }

    // Store rates in thousandths of an E to preserve fractional output between steps.
    private static int millis(double v,double min,double max) {
        if (!Double.isFinite(v) || v<min || v>max) throw new IllegalArgumentException("Invalid generator rate");
        return (int)Math.round(v*1000);
    }
    static int resonance() { return current.resonance; }
    static int perFuel() { return current.perFuel; }
    static int minRate() { return Math.min(current.low,current.high); }
    static int maxRate() { return current.high; }

    private static int rate(double factor) {
        if (!Double.isFinite(factor) || factor<0 || factor>1) throw new IllegalArgumentException("Tunnel cost outside 0 to 1");
        return (int)Math.round(factor*1_000_000);
    }
    static long tunnelRate(String medium) {
        return switch (medium) {
            case "Power_Tunnel" -> 125L*current.energyCost;
            case "Fluid_Tunnel" -> current.cargoCost;
            default -> 125L*current.cargoCost;
        };
    }

    static ChannelMode mode() { return current.mode; }
    static boolean cannonDamage() { return Boolean.parseBoolean(System.getProperty("infinite.lattice.cannonBlockDamage",Boolean.toString(current.cannonDamage))); }
    static boolean chargeDamage() { return Boolean.parseBoolean(System.getProperty("infinite.lattice.chargeBlockDamage",Boolean.toString(current.chargeDamage))); }

    static void load(Config<LatticeSettings> config) {
        var loaded=config.get();
        loaded.imports.normalize();
        loaded.exports.normalize();
        loaded.ports.normalize();
        loaded.storageScan.normalize();
        loaded.trunkScan.normalize();
        loaded.lighting.normalize();
        loaded.combustion.normalize();
        loaded.refill.normalize();
        loaded.picker.normalize();
        loaded.skyTicks=Math.max(1,loaded.skyTicks);
        loaded.press.normalize();
        loaded.chargerClock.normalize();
        current=loaded;
        for (var topic:LatticeTrace.values()) topic.enabled=current.logs.contains(topic);
        config.save().join();
    }

    static synchronized void set(Config<LatticeSettings> config,ChannelMode value) {
        ChannelMode before=current.mode;
        if (value==before) return;
        current.mode=value;
        try {
            config.save().join();
        } catch (RuntimeException e) {
            current.mode=before;
            throw e;
        }
    }
}
