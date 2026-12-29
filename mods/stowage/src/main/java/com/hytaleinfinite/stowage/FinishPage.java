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
    private static final List<String> PALETTE = palette();
    private static final List<String> SINGLE = List.of("Apply", "Refresh");
    private static final List<String> GROUP = List.of("Apply", "Refresh", "Scope");
    private final long pos;
    private final Finishing.Table table;
    private final Wall wall;
    private final ReturnTrip.Slot hand;
    private ItemStack held;
    private Finish design;
    private FinishOrder quote;
    private boolean trim, linked, mixing;
    private Shade first;
    private String message = "";

    private static List<String> palette() {
        var names = new ArrayList<>(List.of("Body", "Trim", "Save", "Wash", "Mix"));
        for (var shade : Shade.values()) names.add(shade.name());
        return List.copyOf(names);
    }

    private FinishPage(Carry carry, Vector3i block, Finishing.Table table, Wall wall) {
        super(carry.player(), carry.world(), block, "Pages/Infinite/Stowage_Finishing.ui");
        this.table = table;
        this.wall = wall;
        pos = BlockPos.pack(x, y, z);
        hand = carry.hand();
        held = hand.get();
        design = Finish.read(held);
        if (design == null) design = Finish.NATURAL;
        if (wall != null) {
            linked = wall.root.controller();
            quote = new FinishOrder(wall, carry, linked);
        }
    }

    public static FinishPage open(World world, PlayerRef player, Vector3i block) {
        var carry = Carry.of(world, player);
        if (carry == null || carry.at().distanceSquared(block.x + .5, block.y + .5, block.z + .5) > 36) return null;
        long pos = BlockPos.pack(block.x, block.y, block.z);
        if (!Wall.permitted(world, pos, null, player.getUuid())) return null;
        var table = BlockEntities.get(Finishing.Table.type, world, block.x, block.y, block.z);
        var wall = table == null ? Wall.open(world, pos, null, player.getUuid()) : null;
        if (table == null && (wall == null || !Finish.brush(carry.hand().get()))) return null;
        return new FinishPage(carry, block, table, wall);
    }

    @Override protected boolean isThere() {
        var carry = Carry.of(world, playerRef);
        if (carry == null || carry.at().distanceSquared(x + .5, y + .5, z + .5) > 36) return false;
        if (wall != null) return wall.live();
        return BlockEntities.get(Finishing.Table.type, world, x, y, z) == table
            && Wall.permitted(world, pos, null, playerRef.getUuid());
    }

    @Override protected boolean permitInput() { return isThere(); }
    @Override protected boolean requiresCurrentView(String button) { return true; }
    @Override protected List<String> buttons() { return table != null ? PALETTE : wall.root.controller() ? GROUP : SINGLE; }

    private static String material(String id) {
        return switch (id) {
            case Finish.DARK -> "Blackwood plank";
            case Finish.LIGHT -> "Lightwood plank";
            case Finish.RED -> "Common red flower";
            case Finish.BLUE -> "Common blue flower";
            case Finish.YELLOW -> "Common yellow flower";
            default -> "Fibre";
        };
    }

    private static void proof(View view, boolean trim, Shade shade) {
        // The Field chest sample has plum bands over oak boards.
        String id = trim ? "#Trim" : "#Body";
        boolean plum = trim && shade == Shade.Natural;
        for (String suffix : trim ? List.of("", "R") : List.of("")) {
            view.background(id + "Base" + suffix, plum ? "#593858" : shade.mid);
            view.background(id + "Light" + suffix, plum ? "#a35677" : shade.bright);
            view.background(id + "Shade" + suffix, plum ? "#41213d" : shade.shadow);
        }
        view.text(id + "Name", shade.label);
    }

    @Override protected void show(View view) {
        if (!isThere()) return;
        boolean bench = table != null;
        view.visible("#Design", bench);
        view.visible("#Estimate", !bench);
        view.text("#Title", bench ? "Finishing Bench" : "Finishing Brush");
        proof(view, false, design.body());
        proof(view, true, design.trim());
        String tip;
        if (bench) {
            view.text("#BodyText", trim ? "Body" : "Editing body");
            view.text("#TrimText", trim ? "Editing trim" : "Trim");
            view.text("#MixText", mixing ? "Cancel mix" : "Mix dyes");
            Shade chosen = trim ? design.trim() : design.body();
            if (mixing) {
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
            view.visible("#Scope", wall.root.controller());
            view.text("#ScopeText", linked ? "Controller only" : "Linked stores");
            view.text("#Target", linked ? "Linked stores" : wall.root.controller() ? "Controller only" :
                quote.stores == 2 ? "Paired chest" : "Single store");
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
            tip = !quote.problem.isEmpty() ? quote.problem : quote.changed() == 0 ? "Already matches. Nothing to spend." :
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
        if (wall != null) {
            if ("Scope".equals(button)) linked = !linked;
            if ("Apply".equals(button)) message = quote.apply(carry);
            if (wall.live()) quote = new FinishOrder(wall, carry, linked);
            return;
        }
        if ("Mix".equals(button)) {
            mixing = !mixing;
            first = null;
            return;
        }
        switch (button) {
            case "Body" -> trim = false;
            case "Trim" -> trim = true;
            case "Wash" -> design = Finish.NATURAL;
            case "Save" -> {
                if (mixing) {
                    message = "Finish or cancel your mix before saving.";
                    return;
                }
                if (hand.replace(held, design.write(held))) {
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
