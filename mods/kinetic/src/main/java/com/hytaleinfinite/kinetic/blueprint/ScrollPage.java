package com.hytaleinfinite.kinetic.blueprint;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.ui.HeldItemPage;
import com.hytaleinfinite.kinetic.workshop.WorkshopKit;
import com.hytaleinfinite.kinetic.KineticSettings;
import java.util.List;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import org.joml.Vector3i;

/** Move the preview independently of the printer without changing the recorded geometry. */
public final class ScrollPage extends HeldItemPage {
    private final KineticText labels = new KineticText(playerRef);
    public static final String ITEM = BlueprintPlan.ITEM;
    private static final List<String> BUTTONS = List.of("Pin", "Follow", "Rotate", "Mirror", "Move",
        "XMinus", "XPlus", "YMinus", "YPlus", "ZMinus", "ZPlus", "First", "Last", "Face", "Shrink", "Grow", "Save", "Direct");
    private BlueprintPlan plan;
    private SurveyBox box;
    private SurveyScan scan;
    private boolean redraw;
    private String point = "";
    private String title = "";
    private BlueprintPose pose;
    private String coords = "";
    private String notice = "";

    private ScrollPage(PlayerRef reader, World world, ItemContainer bar, short slot) {
        super(reader, world, bar, slot, "Kinetic_Drawing");
        plan = BlueprintPlan.read(held);
        pose = BlueprintPose.read(world, held);
        box = SurveyBox.read(world, held);
    }

    public static boolean open(PlayerRef reader, World world, @Nullable InteractionContext context) {
        return openItem(reader, world, context, ITEM, ScrollPage::new);
    }

    @Override @Nonnull protected List<String> buttons() { return BUTTONS; }
    @Override @Nonnull protected List<String> textFields() { return List.of("Coords", "Point", "Title"); }

    @Override protected void input(@Nonnull String field, @Nonnull String value) {
        if (field.equals("Coords")) coords = value.length() <= 42 ? value.strip() : "";
        if (field.equals("Point")) point = value.length() <= 42 ? value.strip() : "?";
        if (field.equals("Title")) title = value.length() <= 32 && value.codePoints().noneMatch(Character::isISOControl)
            ? value.strip() : "";
    }

    @Override protected boolean requiresCurrentView(@Nonnull String button) {
        return button.equals("Save") || button.equals("Direct");
    }

    private void select(String button, Ref<EntityStore> ref) {
        if (SurveyInteraction.hasDrawing(held) || box == null && !SurveyInteraction.blank(held)) {
            notice = labels.ui("drawing.clear");
            return;
        }
        if (box == null && !button.equals("First")) {
            notice = labels.ui("drawing.firstRequired");
            return;
        }
        SurveyBox next;
        if (button.equals("First") || button.equals("Last")) {
            var at = SurveyBox.point(world, ref, point);
            if (at == null) {
                notice = labels.ui("drawing.range", SurveyBox.reach());
                return;
            }
            next = button.equals("First") ? new SurveyBox(at, box == null ? null : box.last(), box == null ? 0 : box.face())
                : new SurveyBox(box.first(), at, box.face());
        } else if (button.equals("Face")) {
            next = new SurveyBox(box.first(), box.last(), (box.face() + 1) % SurveyBox.FACES.size());
        } else if (button.equals("Shrink") || button.equals("Grow")) {
            next = box.shift(world, ref, button.equals("Grow") ? 1 : -1);
            if (next == null) {
                notice = labels.ui("drawing.apart");
                return;
            }
        } else return;
        if (update(next.write(world, held))) {
            box = next;
            notice = "";
        }
    }

    private void save() {
        var drawing = plan;
        if (drawing == null) {
            if (box == null || box.last() == null) {
                notice = labels.ui("drawing.corners");
                return;
            }
            var pending = new SurveyScan(box.first(), box.last());
            if (pending.large()) {
                var name = title;
                if (SurveyTasks.begin(world, playerRef, pending, () -> {
                    var actor = WorkshopKit.live(world, playerRef);
                    return actor != null && isThere()
                        && actor.getStore().getComponent(actor, Player.getComponentType()).getPageManager().getCustomPage() == this;
                }, result -> {
                    scan = null;
                    redraw = true;
                    complete(result, name);
                })) scan = pending;
                else notice = KineticText.get(playerRef.getLanguage(), "blueprint.surveyBusy");
                return;
            }
            complete(pending.advance(world), title);
            return;
        }
        if (update(SurveyInteraction.title(held, drawing, title))) notice = labels.ui("drawing.renamed");
    }

    private void complete(BlueprintPlan.Survey result, String name) {
        var drawing = result.plan();
        if (drawing == null) {
            notice = switch (result.error()) {
                case "empty" -> KineticText.get(playerRef.getLanguage(), "blueprint.empty");
                case "bounds" -> KineticText.get(playerRef.getLanguage(), "blueprint.bounds");
                case "unsupported" -> labels.ui("drawing.unsupported", BlockPos.toString(result.position()));
                default -> KineticText.get(playerRef.getLanguage(), "blueprint.unloaded");
            };
            return;
        }
        var sheet = SurveyInteraction.finish(held, drawing);
        if (update(SurveyInteraction.title(sheet, drawing, name))) {
            notice = result.omitted() == 0 ? labels.ui("drawing.saved") : labels.ui("drawing.omitted")
                .replace("{count}", String.valueOf(result.omitted())).replace("{pos}", BlockPos.toString(result.position()));
            plan = drawing;
            box = null;
        }
    }

    @Override protected void click(@Nonnull String button) {
        var ref = WorkshopKit.live(world, playerRef);
        if (ref == null || paste != null || scan != null || !BUTTONS.contains(button)) return;
        if (button.equals("Direct")) {
            if (plan != null) startPaste(ref);
            return;
        }
        if (button.equals("Save")) {
            save();
            return;
        }
        if (plan == null) {
            select(button, ref);
            return;
        }
        if (List.of("First", "Last", "Face", "Shrink", "Grow").contains(button)) return;
        var pos = pose.anchor();
        int turns = pose.turns(), mirror = pose.mirror();
        notice = "";
        switch (button) {
            case "Rotate" -> turns = (turns + 1) & 3;
            case "Mirror" -> mirror = (mirror + 1) & 3;
            case "Follow" -> pos = null;
            case "Move" -> {
                try {
                    var xyz = coords.split("[ ,]+", 4);
                    if (xyz.length != 3) throw new NumberFormatException();
                    pos = new Vector3i(Integer.parseInt(xyz[0]), Integer.parseInt(xyz[1]), Integer.parseInt(xyz[2]));
                } catch (NumberFormatException invalid) {
                    notice = labels.ui("blueprint.numbers");
                    return;
                }
            }
            default -> {
                var at = pose.target(world, ref, pose.layout(plan));
                if (at == null) {
                    notice = labels.ui("drawing.aim");
                    return;
                }
                pos = new Vector3i(at);
                if (!button.equals("Pin")) {
                    int axis = button.charAt(0) - 'X';
                    pos.setComponent(axis, pos.get(axis) + (button.endsWith("Plus") ? 1 : -1));
                }
            }
        }
        if (pos != null && !BlueprintPose.inRange(world, ref, pos)) {
            notice = labels.ui("drawing.offset", BlueprintStation.OFFSET);
            return;
        }
        var next = new BlueprintPose(turns, mirror, pos);
        if (!next.equals(pose) && update(next.write(world, held))) pose = next;
    }

    private BlueprintPreview paste;
    private int cursor;
    private long nextPaste;

    private boolean creative() {
        var ref = WorkshopKit.live(world, playerRef);
        return ref != null && ref.getStore().getComponent(ref, Player.getComponentType()).getGameMode() == GameMode.Creative;
    }

    private void startPaste(Ref<EntityStore> ref) {
        if (world.getTick() < nextPaste) return;
        if (!creative()) {
            notice = labels.ui("drawing.creative");
            return;
        }
        nextPaste = world.getTick() + 8;
        var layout = pose.layout(plan);
        var at = pose.target(world, ref, layout);
        if (at == null || !BlueprintPose.inRange(world, ref, at)) {
            notice = labels.ui("drawing.near");
            return;
        }
        var job = new BlueprintPreview(playerRef, layout, at.x, at.y, at.z, BlueprintStation.Mode.REPLACE);
        notice = job.scan(world);
        if (notice.isEmpty() || job.checking()) {
            if (!SurveyTasks.print(world, playerRef, this::isThere, () -> {
                notice = advance(job);
                redraw = true;
                return paste != null;
            })) {
                notice = labels.ui("drawing.busy");
                return;
            }
            cursor = 0;
            paste = job;
            if (notice.isEmpty()) notice = labels.ui("drawing.placing");
        }
    }

    /** The active scroll, player, mode and range remain authoritative after the window closes. */
    private String advance(BlueprintPreview job) {
        paste = null;
        var ref = WorkshopKit.live(world, playerRef);
        if (ref == null || !creative() || !isThere() || !BlueprintPose.inRange(world, ref, job.targetOrigin())) return labels.ui("drawing.stopped");
        if (job.checking()) {
            String problem = job.advanceCheck(world);
            if (job.checking()) paste = job;
            if (!problem.isEmpty()) return problem;
        }
        var cells = job.layout.cells();
        int limit = Math.min(cursor + KineticSettings.current().creativePrintBudget(), cells.size());
        for (; cursor < limit; cursor++) {
            var target = job.target(cursor);
            if (!BlueprintPlan.loaded(world, target.x, target.y, target.z)) return labels.ui("drawing.loaded");
            if (job.matches(world, cursor, target)) continue;
            var result = BlueprintPlacement.direct(world, job, cursor, target, held, this::isThere);
            if (result != BlueprintPlacement.Step.PLACED) return result.reason(cells.get(cursor), target);
            job.built.set(cursor);
        }
        if (cursor < cells.size()) {
            paste = job;
            return labels.ui("drawing.progress", cursor + " / " + cells.size());
        }
        int placed = job.built.cardinality();
        if (placed == 0) return labels.ui("drawing.match");
        PlanBonds.restore(world, job);
        var origin = job.targetOrigin();
        BlueprintPlacement.sound(world, origin.x, origin.y, origin.z);
        return labels.ui("drawing.placed").replace("{count}", String.valueOf(placed)).replace("{total}", String.valueOf(cells.size()));
    }

    @Override protected void showLive(@Nonnull View view) {
        if (redraw) {
            redraw = false;
            show(view);
        }
        if (scan != null) view.text("#Notice", labels.ui("drawing.surveying", scan.percent()));
        view.visible("#Paste", plan != null && creative());
    }

    @Override protected void show(@Nonnull View view) {
        view.visible("#Survey", plan == null);
        view.visible("#Place", plan != null);
        view.text("#SaveText", plan == null ? labels.ui("drawing.save") : labels.ui("desk.rename"));
        if (plan == null) {
            view.text("#ReachTip", labels.ui("drawing.reach", SurveyBox.reach()));
            view.text("#Size", labels.ui("drawing.opposite"));
            view.text("#Selection", box == null ? labels.ui("drawing.start") : box.describe(labels));
            view.text("#FaceText", labels.ui("drawing.face") + "   " + SurveyBox.FACES.get(box == null ? 0 : box.face()));
            view.text("#Notice", notice.isEmpty() ? labels.ui("drawing.sight") : notice);
            return;
        }
        var at = pose.anchor();
        view.text("#Size", pose.layout(plan).dimensions() + "   ·   " + labels.ui("railWorks.blocks", plan.cells().size()));
        view.text("#Position", at == null ? labels.ui("drawing.following") : labels.ui("drawing.pinned", BlockPos.toString(BlockPos.pack(at.x, at.y, at.z))));
        view.text("#RotateText", labels.ui("drawing.turn") + "  ·  " + 90 * pose.turns() + "°");
        view.text("#MirrorText", labels.ui("drawing.flip") + "  ·  " + List.of(labels.ui("market.off"), "X", "Z", "X + Z").get(pose.mirror()));
        view.text("#Notice", !notice.isEmpty() ? notice : at == null ? labels.ui("drawing.pinHelp")
            : labels.ui("drawing.jobs").replace("{options}", labels.ui("blueprint.options"))
                .replace("{apply}", labels.ui("blueprint.set")));
    }
}
