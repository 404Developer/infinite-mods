package com.hytaleinfinite.stowage;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.api.world.BlockEntities;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.stowage.Finish.Shade;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.joml.Vector3i;

/** A bench edits the brush alone. Only an explicit application at a store consumes materials. */
public final class FinishPage extends BlockScreen {
    private static final List<String> SINGLE = List.of("Apply", "Refresh");
    private static final List<String> GROUP = List.of("Apply", "Refresh", "Scope");
    private final long pos;
    private final Finishing.Table table;
    private final Wall wall;
    private final Cistern tank;
    private static final String[] PIECES = {"Staves", "Head", "Lower hoop", "Centre hoop", "Upper hoop", "Clinches", "Badge"};
    private static final List<String> PALETTE = palette();
    private boolean frames, regions;
    private static final String[] PARTS = {"Sides", "Front", "Dividers"};
    private Finish singleDraft = Finish.frame(Finish.Timber.Lightwood);
    private Finish panelDraft = Finish.panels(Finish.Timber.Lightwood, Finish.Timber.Redwood, Finish.Timber.Blackwood);
    private final ReturnTrip.Slot hand;
    private ItemStack held;
    private Finish design;
    private Finish dyeDraft = Finish.NATURAL, frameDraft = Finish.frame(Finish.Timber.Lightwood),
        inlayDraft = Finish.barrel(0);
    private FinishOrder quote;
    private FinishPresets.Preset preset;
    private int host;
    private boolean trim, linked, mixing;
    private Shade first;
    private String message = "";

    private static List<String> palette() {
        var names = new ArrayList<>(List.of("Body", "Trim", "Save", "Wash", "Mix"));
        names.addAll(List.of("Woods", "Inlay", "Reverse", "Partner", "PrevOffer", "NextOffer", "NextHost"));
        names.addAll(List.of("Panels", "SingleWood", "Panel0", "Panel1", "Panel2"));
        for (var shade : Shade.values()) names.add(shade.name());
        for (int i = 0; i < Finish.Timber.values().length; i++) names.add("Frame" + i);
        for (int i = 0; i < PIECES.length; i++) names.add("Region" + i);
        return List.copyOf(names);
    }

    private FinishPage(Carry carry, Vector3i block, Finishing.Table table, Wall wall) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage_Finishing.ui");
        this.table = table;
        this.wall = wall;
        pos = BlockPos.pack(x, y, z);
        hand = carry.hand();
        held = hand.get();
        preset = FinishPresets.read(held);
        design = Finish.read(held);
        if (design == null) design = Finish.NATURAL;
        tank = wall == null && table == null ? Cistern.at(world, pos) : null;
        frames = preset == null && (design.frame() != null || design.panels() != null);
        regions = preset == null && design.regional();
        if (frames || design.body() == design.trim() && (design.body() == Shade.Lightwood || design.body() == Shade.Blackwood)) {
            frameDraft = design;
            if (design.panels() == null) singleDraft = design;
            else panelDraft = design;
        } else if (regions) inlayDraft = design;
        else if (preset == null) dyeDraft = design;
        if (table == null) {
            linked = wall != null && wall.root.hub();
            quote = new FinishOrder(wall, carry, linked, pos);
        }
    }

    public static FinishPage open(World world, PlayerRef player, Vector3i block) {
        var carry = Carry.of(world, player);
        if (carry == null || carry.at().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 36) return null;
        long pos = BlockPos.pack(block.x, block.y, block.z);
        if (!Wall.permitted(world, pos, null, player.getUuid())) return null;
        var table = BlockEntities.get(Finishing.Table.type, world, block.x, block.y, block.z);
        var wall = table == null ? Wall.surface(world, pos, player.getUuid()) : null;
        if (table == null && !Finish.brush(carry.hand().get())) return null;
        if (table == null && wall == null) {
            var tank = Cistern.at(world, pos);
            if (tank == null || !tank.intact() || tank.busy) return null;
        }
        return new FinishPage(carry, block, table, wall);
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        if (carry == null || carry.at().distanceSquared(x + .5, y + .5, z + .5) > 36) return false;
        if (wall != null) return wall.live();
        if (tank != null) return Cistern.at(world, pos) == tank && tank.intact() && !tank.busy
            && Wall.permitted(world, pos, null, playerRef.getUuid());
        return BlockEntities.get(Finishing.Table.type, world, x, y, z) == table
            && Wall.permitted(world, pos, null, playerRef.getUuid());
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String button) { return true; }
    private boolean group() {
        return tank != null ? !tank.spec().drawer() : wall != null && (wall.root.hub()
            || wall.root.node() != null && wall.root.links().parent() != null);
    }
    @Override protected List<String> buttons() { return table != null ? PALETTE : group() ? GROUP : SINGLE; }

    private static String material(String id) {
        for (var timber : Finish.Timber.values()) if (id.equals(timber.plank())) return timber.name() + " plank";
        return switch (id) {
            case Finish.RED -> "Common red flower";
            case Finish.BLUE -> "Common blue flower";
            case Finish.YELLOW -> "Common yellow flower";
            case Finish.CLOTH -> "Fibre";
            default -> id.length() > 25 ? id.substring(0, 24) + "…" : id;
        };
    }

    private void choose(FinishPresets.Preset next) {
        host = 0;
        preset = next;
        design = next == null ? dyeDraft : next.design();
        frames = regions = mixing = false;
        first = null;
    }

    private void proof(View view, boolean trim, Shade shade) {
        // The Field chest sample has plum bands over oak boards.
        String id = trim ? "#Trim" : "#Body";
        boolean plum = trim && shade == Shade.Natural;
        var frame = design.frame();
        for (String suffix : trim ? List.of("", "R") : List.of("")) {
            view.background(id + "Base" + suffix, frame != null ? frame.mid : plum ? "#593858" : shade.mid);
            view.background(id + "Light" + suffix, frame != null ? frame.bright : plum ? "#a35677" : shade.bright);
            view.background(id + "Shade" + suffix, frame != null ? frame.shadow : plum ? "#41213d" : shade.shadow);
        }
        view.text(id + "Name", frame != null ? frame.name() : shade.label);
    }

    @Override protected void show(View view) {
        if (!isThere()) return;
        boolean bench = table != null;
        view.visible("#Design", bench);
        view.visible("#Estimate", !bench);
        view.text("#Title", bench ? "Finishing Bench" : "Finishing Brush");
        view.visible("#Partner", bench && (preset != null || !FinishPresets.available().isEmpty()));
        view.text("#PartnerText", preset != null ? "Body and trim" : "Add-ons");
        view.visible("#Woods", bench);
        view.visible("#Inlay", bench);
        var panels = design.panels();
        view.visible("#ChestProof", !design.regional() && panels == null);
        view.visible("#BarrelProof", design.regional());
        view.visible("#PanelProof", panels != null);
        if (panels != null) {
            for (int i = 0; i < 3; i++) {
                var wood = panels.at(i);
                view.text("#Panel" + i + "Text", PARTS[i] + "    /    " + wood.name());
                view.text("#Zone" + i, wood.name());
            }
            view.background("#PanelCase", panels.sides().mid);
            view.background("#PanelEdge", panels.sides().shadow);
            view.background("#PanelRail", panels.divider().mid);
            for (int n = 0; n < 4; n++) {
                view.background("#PanelFace" + n, panels.face().mid);
                view.background("#PanelLight" + n, panels.face().bright);
            }
        } else if (design.regional()) {
            for (int i = 0; i < PIECES.length; i++) {
                var timber = design.piece(i);
                if (i == 5) {
                    for (int row = 0; row < 3; row++) for (int side = 0; side < 2; side++) {
                        view.background("#Clinch" + row + side, timber.mid);
                    }
                } else view.background("#Piece" + i, timber.mid);
                view.text("#Region" + i + "Text", PIECES[i] + "  /  " + (timber == Shade.Lightwood ? "Light" : "Black"));
            }
        } else {
            proof(view, false, design.body());
            proof(view, true, design.trim());
        }
        String tip;
        if (bench) {
            view.text("#WoodsText", frames ? "Body and trim" : "Timber frames");
            view.text("#InlayText", regions ? "Body and trim" : "Barrel inlay");
            view.visible("#Colours", preset == null && !frames && !regions);
            view.visible("#Offers", preset != null);
            view.visible("#Frames", frames && panels == null);
            view.visible("#PanelParts", frames && panels != null);
            view.visible("#Regions", regions);
            view.visible("#Mix", preset == null && !frames && !regions);
            view.text("#BodyText", trim ? "Body" : "Editing body");
            view.text("#TrimText", trim ? "Editing trim" : "Trim");
            view.text("#MixText", mixing ? "Cancel mix" : "Mix dyes");
            Shade chosen = trim ? design.trim() : design.body();
            if (preset != null) {
                view.text("#OfferName", preset.label());
                String id = preset.id();
                view.text("#OfferCode", id.length() > 50 ? id.substring(0,49) + "…" : id);
                view.text("#OfferHost", preset.hosts().get(host));
                view.text("#NextHostText", "Host " + (host + 1) + " / " + preset.hosts().size());
                view.text("#Recipe", material(preset.ingredient()) + "   ×   1 per changed surface");
                view.text("#Instruction", preset.live() ? "Only the listed blocks can take this finish." : "Unavailable. Select another preset.");
            } else if (regions) {
                int dark = Integer.bitCount(design.inlay());
                view.text("#Recipe", (7 - dark) + " Lightwood   +   " + dark + " Blackwood");
                view.text("#Instruction", "Toggle pieces. Pay only for changed regions.");
            } else if (panels != null) {
                view.text("#Recipe", "Drawers, limited barrels, Armoury and control blocks");
                view.text("#Instruction", "Cycle each part. Pay one plank per change.");
            } else if (frames) {
                view.text("#Recipe", "Timber frame");
                view.text("#Instruction", "Choose one timber for both body and trim.");
            } else if (mixing) {
                view.text("#Recipe", first == null ? "Choose the first colour" : first.label + "   +   choose another colour");
                view.text("#Instruction", "Pick from Madder, Saffron and Indigo.");
            } else {
                view.text("#Recipe", chosen.materials.stream().map(FinishPage::material).collect(Collectors.joining(" + ")));
                view.text("#Instruction", chosen == Shade.Natural ? "Wash back to the original material." :
                    "Each changed surface uses one of each input.");
            }
            tip = Finish.brush(held) ? "Save for free. Use Secondary at a store to see the cost." :
                "Hold a Finishing Brush and reopen to save a design.";
        } else {
            var carry = Carry.of(world, playerRef);
            view.visible("#Scope", group());
            String group = tank == null ? "Linked stores" : "Whole column";
            String single = tank != null ? tank.spec().drawer() ? "Liquid drawer" : "This section"
                : wall.root.hub() ? "Controller only" : wall.root.node() != null ? "This block"
                : quote.stores == 2 ? "Paired chest" : "Single store";
            view.text("#ScopeText", linked ? single : group);
            view.text("#Target", linked ? group : single);
            view.text("#Summary", quote.changed() + " of " + quote.stores + (quote.stores == 1 ? " store" : " stores")
                + "    /    " + quote.surfaces + (quote.surfaces == 1 ? " surface" : " surfaces"));
            int i = 0;
            for (var line : quote.bill.entrySet()) {
                view.text("#Cost" + i, material(line.getKey()));
                view.text("#Count" + i++, line.getValue() + "    /    " + FinishOrder.stock(carry, line.getKey()));
            }
            while (i < 4) {
                view.text("#Cost" + i, "");
                view.text("#Count" + i++, "");
            }
            tip = !quote.problem.isEmpty() ? quote.problem : quote.skipped > 0 ? "Design skips " + quote.skipped
                + " incompatible stores." : quote.changed() == 0 ? "Already matches. Nothing to spend." :
                "Apply to pay from your hotbar and inventory. Matching surfaces are free.";
        }
        view.text("#Notice", message.isEmpty() ? tip : message);
    }

    @Override protected void click(String button) {
        if (!stillViewing() || !buttons().contains(button)) return;
        var carry = Carry.of(world, playerRef);
        if (carry == null || !hand.equals(carry.hand()) || hand.get() != held) {
            message = "Hand changed. Reopen with your brush.";
            return;
        }
        message = "";
        if (table == null) {
            if ("Scope".equals(button)) linked = !linked;
            if ("Apply".equals(button)) message = quote.apply(carry);
            if (isThere()) quote = new FinishOrder(wall, carry, linked, pos);
            return;
        }
        if (button.equals("Partner") || button.equals("PrevOffer") || button.equals("NextOffer")) {
            if (button.equals("Partner") && preset != null) { choose(null); return; }
            var options = FinishPresets.available();
            if (options.isEmpty()) { message = "No available add-on finishes."; return; }
            int i = preset == null ? -1 : options.indexOf(preset);
            if (preset == null && !regions && !frames) dyeDraft = design;
            choose(options.get(i < 0 ? 0 : Math.floorMod(i + (button.equals("PrevOffer") ? -1 : 1), options.size())));
            return;
        }
        if (button.equals("NextHost")) {
            if (preset != null) host = (host + 1) % preset.hosts().size();
            return;
        }
        if (preset != null && !button.equals("Save")) {
            if (!button.equals("Wash") && !button.equals("Woods") && !button.equals("Inlay")) return;
            choose(null);
        }
        if (button.equals("Woods") || button.equals("Inlay")) {
            if (regions) inlayDraft = design;
            else if (frames) frameDraft = design;
            else dyeDraft = design;
            frames = button.equals("Woods") && !frames;
            regions = button.equals("Inlay") && !regions;
            design = regions ? inlayDraft : frames ? frameDraft : dyeDraft;
            mixing = false;
            first = null;
            return;
        }
        if (button.startsWith("Panel") || button.equals("SingleWood")) {
            if (!frames) return;
            if (button.equals("Panels")) {
                if (design.panels() == null) {
                    singleDraft = design;
                    design = panelDraft;
                }
            } else if (button.equals("SingleWood")) {
                if (design.panels() != null) {
                    panelDraft = design;
                    design = singleDraft;
                }
            } else if (design.panels() != null) {
                design = design.panels().next(Integer.parseInt(button.substring(5)));
            }
            return;
        }
        if (button.startsWith("Frame")) {
            if (frames && design.panels() == null) design = Finish.frame(Finish.Timber.values()[Integer.parseInt(button.substring(5))]);
            return;
        }
        if (button.startsWith("Region") || button.equals("Reverse")) {
            if (regions) design = Finish.barrel(design.inlay() ^ (button.equals("Reverse") ? 127 : 1 << Integer.parseInt(button.substring(6))));
            return;
        }
        if ((frames || regions) && !button.equals("Save") && !button.equals("Wash")) return;
        if ("Mix".equals(button)) {
            mixing = !mixing;
            first = null;
            return;
        }
        switch (button) {
            case "Body" -> trim = false;
            case "Trim" -> trim = true;
            case "Wash" -> {
                frames = regions = false;
                design = Finish.NATURAL;
            }
            case "Save" -> {
                if (mixing) {
                    message = "Finish or cancel your mix before saving.";
                    return;
                }
                var next = preset == null ? design.write(held) : preset.write(held);
                if (next != null && hand.replace(held, next)) {
                    held = hand.get();
                    message = "Design saved. Use Secondary on a store or controller.";
                } else message = "Hold a readable Finishing Brush and reopen.";
            }
            default -> {
                var shade = Shade.valueOf(button);
                if (mixing) {
                    if (!shade.primary()) {
                        message = "Mix two primary dyes or cancel to choose a ready colour.";
                        return;
                    }
                    if (first == null) {
                        first = shade;
                        return;
                    }
                    shade = first.mix(shade);
                }
                design = trim ? new Finish(design.body(), shade) : new Finish(shade, design.trim());
            }
        }
        mixing = false;
        first = null;
    }
}
