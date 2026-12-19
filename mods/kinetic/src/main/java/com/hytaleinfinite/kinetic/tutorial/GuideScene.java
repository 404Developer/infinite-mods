package com.hytaleinfinite.kinetic.tutorial;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.joml.Quaterniond;
import org.joml.Vector3d;

/** A tabletop in local block coordinates. Positive Z faces the reader. Each named piece keeps its own pivot. */
public final class GuideScene {
    public record Piece(String name, String item, Vector3d center, Quaterniond rotation, double size, String state) {
        /** Resolve named operating states without storing numeric block IDs across asset reloads. */
        public int block() {
            var assets = BlockType.getAssetMap();
            if (state.isEmpty()) return assets.getIndexOrDefault(item, -1);
            var base = assets.getAsset(item);
            var model = base == null ? null : base.getBlockForState(state);
            return model == null ? -1 : assets.getIndexOrDefault(model.getId(), -1);
        }
    }

    static final double QUARTER = Math.PI * .5;
    static final double TURN = Math.PI * 2;
    private final List<Piece> pieces = new ArrayList<>();
    private final GuideBook.Lesson lesson;
    final int step;
    final double time;
    private String cue;

    private static final Map<String, Consumer<GuideScene>> LESSONS = Map.ofEntries(
        Map.entry("drive", GuideScene::drive),
        Map.entry("ratio", GuideScene::gears),
        Map.entry("water", GuideScene::water),
        Map.entry("wind", GuideScene::wind),
        Map.entry("controls", GuideScene::controls),
        Map.entry("cross", GuideScene::cross),
        Map.entry("steam", ProductionScenes::steam),
        Map.entry("plate", ProductionScenes::plate),
        Map.entry("zinc", ProductionScenes::zinc),
        Map.entry("brass", ProductionScenes::brass),
        Map.entry("mill", ProductionScenes::mill),
        Map.entry("mix", ProductionScenes::mix),
        Map.entry("fan", ProductionScenes::fan),
        Map.entry("craft", ProductionScenes::craft),
        Map.entry("saw", ProductionScenes::saw),
        Map.entry("tools", ProductionScenes::tools),
        Map.entry("hands", ProductionScenes::hands),
        Map.entry("seed", ProductionScenes::seed),
        Map.entry("lunch", ProductionScenes::lunch),
        Map.entry("belt", SupplyScenes::belt),
        Map.entry("arm", SupplyScenes::arm),
        Map.entry("chutes", SupplyScenes::chutes),
        Map.entry("tunnels", RoutingScenes::tunnels),
        Map.entry("spring", RoutingScenes::spring),
        Map.entry("vaults", RoutingScenes::vaults),
        Map.entry("sensing", RoutingScenes::sensing),
        Map.entry("parcel", SupplyScenes::parcel),
        Map.entry("post", SupplyScenes::post),
        Map.entry("pump", SupplyScenes::pump),
        Map.entry("valves", LiquidScenes::valves),
        Map.entry("pour", LiquidScenes::pour),
        Map.entry("hive", LiquidScenes::hive),
        Map.entry("bakery", LiquidScenes::bakery),
        Map.entry("sweets", LiquidScenes::sweets),
        Map.entry("whistles", LiquidScenes::whistles),
        Map.entry("hose", SupplyScenes::hose),
        Map.entry("orders", SupplyScenes::orders),
        Map.entry("trade", SupplyScenes::trade),
        Map.entry("chain", SupplyScenes::chain),
        Map.entry("gantry", MotionScenes::gantry),
        Map.entry("garden", MotionScenes::garden),
        Map.entry("tend", MotionScenes::tend),
        Map.entry("road", MotionScenes::road),
        Map.entry("dock", MotionScenes::dock),
        Map.entry("bond", MotionScenes::bond),
        Map.entry("piston", MotionScenes::piston),
        Map.entry("rope", MotionScenes::rope),
        Map.entry("pause", MotionScenes::pause),
        Map.entry("lift", MotionScenes::lift),
        Map.entry("bearing", MotionScenes::bearing),
        Map.entry("ride", MotionScenes::ride),
        Map.entry("sequence", MotionScenes::sequence),
        Map.entry("wagon", RailScenes::wagon),
        Map.entry("freeform", RailScenes::freeform),
        Map.entry("drawbar", RailScenes::drawbar),
        Map.entry("drive_train", RailScenes::drive),
        Map.entry("dispatch", RailScenes::dispatch),
        Map.entry("services", RailScenes::services),
        Map.entry("cart", RailScenes::cart),
        Map.entry("work_train", RailScenes::workshop),
        Map.entry("train_dock", RailScenes::dock),
        Map.entry("wrench", EquipmentScenes::wrench),
        Map.entry("lens", EquipmentScenes::lens),
        Map.entry("paddles", EquipmentScenes::paddles),
        Map.entry("speed", EquipmentScenes::speed),
        Map.entry("precision", EquipmentScenes::precision),
        Map.entry("nozzle", EquipmentScenes::nozzle),
        Map.entry("dive", EquipmentScenes::dive),
        Map.entry("plans", ToolScenes::plans),
        Map.entry("copy", ToolScenes::copy),
        Map.entry("land", ToolScenes::land),
        Map.entry("toolbox", ToolScenes::toolbox),
        Map.entry("access", BuildingScenes::access),
        Map.entry("cladding", BuildingScenes::cladding),
        Map.entry("glazing", BuildingScenes::glazing),
        Map.entry("stone", BuildingScenes::stone),
        Map.entry("roof", BuildingScenes::roof),
        Map.entry("placard", BuildingScenes::placard),
        Map.entry("batches", WorkshopScenes::batches),
        Map.entry("deposit", WorkshopScenes::deposit),
        Map.entry("pinning", WorkshopScenes::pinning),
        Map.entry("shelves", WorkshopScenes::shelves),
        Map.entry("outlets", TreatmentScenes::outlets),
        Map.entry("fittings", TreatmentScenes::fittings),
        Map.entry("screens", TreatmentScenes::screens),
        Map.entry("haunting", TreatmentScenes::haunting),
        Map.entry("junctions", JunctionScenes::junctions),
        Map.entry("grades", JunctionScenes::grades),
        Map.entry("lineside", JunctionScenes::lineside),
        Map.entry("sections", JunctionScenes::sections),
        Map.entry("bogies", RollingScenes::bogies),
        Map.entry("trainkits", RollingScenes::trainkits),
        Map.entry("carttypes", RollingScenes::carttypes),
        Map.entry("freighteye", RollingScenes::freighteye),
        Map.entry("roofing", CabinScenes::roofing),
        Map.entry("landings", CabinScenes::landings),
        Map.entry("gripping", CabinScenes::gripping),
        Map.entry("memory", ControlScenes::memory),
        Map.entry("operator", ControlScenes::operator),
        Map.entry("readouts", ControlScenes::readouts),
        Map.entry("alarms", ControlScenes::alarms),
        Map.entry("sprocket", BenchScenes::sprocket),
        Map.entry("drivebench", BenchScenes::drivebench),
        Map.entry("supplies", BenchScenes::supplies),
        Map.entry("harvesting", BenchScenes::harvesting),
        Map.entry("stalls", CounterScenes::stalls),
        Map.entry("supports", CounterScenes::supports),
        Map.entry("inspection", CounterScenes::inspection),
        Map.entry("music", CounterScenes::music),
        Map.entry("platforms", TrimScenes::platforms),
        Map.entry("edges", TrimScenes::edges),
        Map.entry("shutters", TrimScenes::shutters),
        Map.entry("infill", TrimScenes::infill),
        Map.entry("wardrobe", KitScenes::wardrobe),
        Map.entry("parcelwear", KitScenes::parcelwear),
        Map.entry("reinforced", KitScenes::reinforced),
        Map.entry("produce", KitScenes::produce),
        Map.entry("honeycomb", KitchenScenes::honeycomb),
        Map.entry("portions", KitchenScenes::portions),
        Map.entry("hotcakes", KitchenScenes::hotcakes),
        Map.entry("flours", KitchenScenes::flours),
        Map.entry("pies", KitchenScenes::pies),
        Map.entry("paperwork", KitchenScenes::paperwork),
        Map.entry("ores", MetalScenes::ores),
        Map.entry("wrapping", MetalScenes::wrapping),
        Map.entry("rugged", MetalScenes::rugged),
        Map.entry("tempering", MetalScenes::tempering),
        Map.entry("circuits", MetalScenes::circuits),
        Map.entry("reading", PlanScenes::reading),
        Map.entry("reflections", PlanScenes::reflections),
        Map.entry("brushes", PlanScenes::brushes),
        Map.entry("cab", CabScenes::cab),
        Map.entry("crew", CabScenes::crew),
        Map.entry("mailtrain", CabScenes::mailtrain),
        Map.entry("angles", RollingScenes::angles),
        Map.entry("platform", RollingScenes::platform),
        Map.entry("gates", CabScenes::gates),
        Map.entry("pairing", OrderScenes::pairing),
        Map.entry("programs", OrderScenes::programs),
        Map.entry("restock", OrderScenes::restock),
        Map.entry("sources", OrderScenes::sources),
        Map.entry("wallmail", OrderScenes::wallmail),
        Map.entry("routing", OrderScenes::routing),
        Map.entry("vessel", BoilerScenes::vessel),
        Map.entry("passive", BoilerScenes::passive),
        Map.entry("replenish", BoilerScenes::replenish),
        Map.entry("tandem", BoilerScenes::tandem),
        Map.entry("admission", BoilerScenes::admission),
        Map.entry("splice", TransferScenes::splice),
        Map.entry("sync", TransferScenes::sync),
        Map.entry("marking", TransferScenes::marking),
        Map.entry("updraft", TransferScenes::updraft),
        Map.entry("direct", TransferScenes::direct),
        Map.entry("wire", ToolScenes::wire),
        Map.entry("timing", ToolScenes::timing),
        Map.entry("remote", ToolScenes::remote),
        Map.entry("door", ToolScenes::door),
        Map.entry("display", ToolScenes::display),
        Map.entry("electric", CircuitryScenes::electric),
        Map.entry("modules", CircuitryScenes::modules),
        Map.entry("quarry", CircuitryScenes::quarry),
        Map.entry("refine", CircuitryScenes::refine),
        Map.entry("prism", CircuitryScenes::prism),
        Map.entry("ducts", CircuitryScenes::ducts),
        Map.entry("plant", CircuitryScenes::plant),
        Map.entry("ring", CircuitryScenes::ring),
        Map.entry("reclaim", CircuitryScenes::reclaim),
        Map.entry("field", CircuitryScenes::field),
        Map.entry("laps", CircuitryScenes::field),
        Map.entry("quantum", CircuitryScenes::quantum),
        Map.entry("arcane", CircuitryScenes::arcane),
        Map.entry("archive", CircuitryScenes::archive)
    );

    public static boolean supports(String key) { return LESSONS.containsKey(key); }

    public static GuideScene frame(GuideBook.Lesson lesson, int step, double seconds) {
        var draw = LESSONS.get(lesson.key());
        if (draw == null) throw new IllegalArgumentException(lesson.key());
        var scene = new GuideScene(lesson, step, seconds);
        draw.accept(scene);
        return scene;
    }

    public List<Piece> pieces() { return List.copyOf(pieces); }
    public String cue() { return cue; }

    private GuideScene(GuideBook.Lesson lesson, int step, double seconds) {
        this.lesson = lesson;
        this.step = step;
        time = seconds;
    }

    String lessonKey() { return lesson.key(); }
    String part(int index) { return lesson.steps().get(index).item(); }

    void cue(String a, String b, String c) {
        cue = step == 0 ? a : step == 1 ? b : c;
    }

    double rpm(double speed) { return time * speed * TURN / 60; }

    static double ease(double u) {
        u = Math.clamp(u, 0, 1);
        return u * u * (3 - 2 * u);
    }

    double approach() { return 1 - ease(time / .8); }

    void add(String key, String item, double x, double y, double z, Quaterniond turn, double size) {
        pieces.add(new Piece(key, item, new Vector3d(x, y, z), turn, size, ""));
    }

    void still(String key, String item, double x, double y, double z) {
        add(key, item, x, y, z, new Quaterniond(), 1);
    }

    /** Native shafts, wheels, gears and controls have their axle on local Y. */
    void across(String key, String item, double x, double y, double z, double spin) {
        add(key, item, x, y, z, new Quaterniond().rotateZ(-QUARTER).rotateY(spin), 1);
    }

    void toward(String key, String item, double x, double y, double z, double spin) {
        add(key, item, x, y, z, new Quaterniond().rotateX(QUARTER).rotateY(spin), 1);
    }

    double cycle(double seconds) { return (time % seconds) / seconds; }

    /** A loose ingredient, tool or output, shown smaller than a placed block. */
    void loose(String name, String id, double x, double y, double z) {
        add(name, id, x, y, z, new Quaterniond().rotateY(.4), .58);
    }

    void state(String name, String id, double x, double y, double z, double yaw, double pitch, String state) {
        pieces.add(new Piece(name, id, new Vector3d(x, y, z), new Quaterniond().rotationYXZ(yaw, pitch, 0), 1, state));
    }

    void face(String name, String id, double x, double y, double z, double yaw, double pitch) {
        add(name, id, x, y, z, new Quaterniond().rotationYXZ(yaw, pitch, 0), 1);
    }

    private void drive() {
        cue("Keep both ends of the shaft clear.", "Line up the gauge with the axle.",
            "Hold F on the crank. Crouch to drive the shaft in reverse.");
        double theta = step < 2 ? 0 : Math.PI * (2 - Math.abs(2 - time % 4));
        across("axle", part(0), 0, step == 0 ? approach() : 0, 0, theta);
        if (step > 0) {
            add("dial", part(1), -1 - (step == 1 ? approach() : 0), 0, 0, new Quaterniond().rotateZ(QUARTER), 1);
        }
        if (step == 2) across("handle", part(2), 1 + approach(), 0, 0, theta);
    }

    private void gears() {
        cue("Start with a large gear on a powered shaft.", "One block up and one across. The small gear turns twice as fast.",
            "The two axles turn in opposite directions. Put a stress dial on the fast axle.");
        double angle = rpm(12);
        toward("large", part(0), -.5, -.5, 0, angle);
        if (step > 0) {
            double gap = step == 1 ? approach() : 0;
            toward("small", part(1), .5 + gap, .5 + gap, 0, -2 * angle + Math.PI / 8);
        }
        if (step == 2) toward("gauge", part(2), .5, .5, 1 + approach(), 0);
    }

    private void water() {
        cue("Keep space around the paddles.", "Run water across the rim, perpendicular to the shaft.",
            "An unobstructed stream drives this wheel at 8 RPM.");
        double spin = step == 0 ? 0 : rpm(-8);
        toward("wheel", part(0), 0, step == 0 ? approach() * .5 : 0, -.7, spin);
        if (step > 0) toward("shaft", part(1), 0, 0, .3 + (step == 1 ? approach() : 0), spin);
        if (step == 2) toward("speed", part(2), 0, 0, 1.3 + approach(), 0);
    }

    private void wind() {
        cue("Attach the back of the bearing to the tower.", "Build out from the nose. Glue the four spokes.",
            "Eight sails provide one RPM. Press F to start or stop the rotor.");
        toward("hub", part(0), 0, 0, -.6 - (step == 0 ? approach() : 0), 0);
        if (step == 0) return;
        double spin = step == 2 ? rpm(1) : 0;
        toward("nose", "Kinetic_Shaft", 0, 0, .4, spin);
        for (int arm = 0; arm < 4; arm++) {
            double a = arm * QUARTER + spin;
            for (int r = 1; r <= 2; r++) {
                double d = r + approach() * .6;
                add("blade" + arm + r, part(step), Math.cos(a) * d, Math.sin(a) * d, .4,
                    new Quaterniond().rotateZ(a).rotateX(QUARTER), 1);
            }
        }
    }

    private void controls() {
        cue("Disconnect the clutch. Only the input keeps spinning.",
            "Reverse the output without changing its speed.", "Put the large gear above the controller with its axle across the drive.");
        double in = rpm(15);
        if (step == 2) {
            across("input", "Kinetic_Shaft", -1, -.5, 0, in);
            still("control", part(2), 0, -.5, 0);
            toward("output", "Kinetic_Large_Cogwheel", 0, .5 + approach(), 0, rpm(-30));
        } else {
            across("input", "Kinetic_Cogwheel", -1, 0, 0, in);
            across("control", part(step), 0, approach(), 0, 0);
            double out = step == 0 ? Math.min(in, Math.PI) : Math.PI * (2 - Math.abs(2 - time % 4)) / 2;
            across("output", "Kinetic_Cogwheel", 1, 0, 0, out);
        }
    }

    private void cross() {
        cue("Feed the side. Take the drive around a corner.", "Keep all three axles parallel to share rotation.",
            "Each press of the handle makes one measured turn.");
        if (step == 0) {
            still("case", part(0), 0, 0, 0);
            across("input", "Kinetic_Shaft", -1, 0, 0, rpm(20));
            toward("output", "Kinetic_Shaft", 0, 0, 1 + approach(), rpm(-20));
        } else if (step == 1) {
            for (int i = -1; i <= 1; i++) {
                toward("chain" + i, part(1), i, 0, -.5, 0);
                toward("shaft" + i, "Kinetic_Shaft", i, 0, .5, rpm(20));
            }
        } else {
            double angle = QUARTER * (Math.floor(time / 2) + ease(time % 2 * 1.8));
            across("handle", part(2), .5, 0, 0, angle);
            across("shaft", "Kinetic_Shaft", -.5, 0, 0, angle);
        }
    }
}
