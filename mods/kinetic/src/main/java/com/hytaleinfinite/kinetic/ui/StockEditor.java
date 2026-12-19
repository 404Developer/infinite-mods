package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
import com.hytaleinfinite.kinetic.KineticText;
import com.hytaleinfinite.kinetic.freight.Freight;
import com.hytaleinfinite.kinetic.freight.ShoppingListUse;
import com.hytaleinfinite.kinetic.freight.StockProgram;
import com.hytaleinfinite.kinetic.freight.StockProgram.Command;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Each viewer owns a draft. Text fields have permanent line numbers even when a page is hidden. */
final class StockEditor {
    static final List<String> BUTTONS = List.of("Code", "ReloadCode", "BlankCode", "SampleCode",
        "SaveCode", "RunCode", "StopCode", "PreviousCode", "PageCode", "TipsCode");
    private static final int TIPS = 18;
    private static final int ROWS = 6;
    private static final int PAGES = StockProgram.LINES / ROWS;

    private String tip() {
        return switch (tip) {
            case 2 -> "SET 8  ·  ADD -1  ·  IF > 0 GOTO 2  ·  STOP";
            case 3 -> "COUNT Ingredient_Stick  ·  WAIT 5  ·  GOTO 1";
            case 6 -> "READ 1 0 0 RPM  ·  READ 0 1 0 INPUT";
            case 7 -> "LEVEL 0 -1 0 $  ·  ANGLE 0 0 1 90  ·  RPM -1 0 0 48";
            case 8 -> "DO 1 0 0 PULSE  ·  TRIGGER 0 -1 0  ·  SHOW 0 0 2 $";
            case 10 -> "STORE A  ·  SET 32  ·  SUB $A  ·  IF > 0 GOTO 9";
            case 11 -> "SET $A  ·  MUL 3  ·  DIV 2  ·  MIN 64  ·  MAX 1";
            case 12 -> "SET 7  ·  MOD 4  ·  STORE B  ·  ADD $B";
            case 13 -> "STORE Z  ·  LEVEL 0 1 0 $Z  ·  WAIT $Z";
            case 14 -> "CALL 1 0 0 PERCENT_FLUID  ·  STORE F";
            case 15 -> "CALL 1 0 0 DELAY 20 0 0  ·  CALL 2 0 0 LIMITS 10 90 0";
            case 16 -> "CALL 1 0 0 STEP_TURN 1 90 1  ·  CALL 1 0 0 STEP_WAIT 2";
            case 17 -> "CALL 1 0 0 STEP_MOVE 1 5 -1  ·  CALL 1 0 0 STEP_END 2";
            default -> labels.ui("program.tip" + tip);
        };
    }

    private final KineticText labels;
    private final Freight link;
    private final UUID author;
    private final String[] draft = new String[StockProgram.LINES];
    private long revision;
    private int page, tip;
    private boolean opened, loaded, fill;
    private String message = "";

    StockEditor(Freight link, KineticText labels) {
        this.link = link;
        this.labels = labels;
        this.author = labels.viewer().getUuid();
    }

    boolean open() { return opened; }

    void reset() {
        opened = loaded = false;
        Arrays.fill(draft, "");
        message = "";
    }

    private void replace(List<String> source) {
        Arrays.fill(draft, "");
        for (int i = 0; i < source.size(); i++) draft[i] = source.get(i);
        page = 0;
        fill = loaded = true;
    }

    void input(int index, String value) {
        if (!opened || index < 0 || index >= 2 * ROWS || index / ROWS != page % 2) return;
        if (value.length() > StockProgram.WIDTH || value.chars().anyMatch(Character::isISOControl)) {
            fill = true;
            message = labels.ui("program.characters", StockProgram.WIDTH);
            return;
        }
        draft[page * ROWS + index % ROWS] = value;
        message = "";
    }

    void count(String id) {
        String command = "COUNT " + id;
        if (command.length() > StockProgram.WIDTH) {
            message = labels.ui("program.longId");
            return;
        }
        for (int i = 0; i < draft.length; i++) {
            int row = (page * ROWS + i) % draft.length;
            if (!draft[row].isBlank()) continue;
            draft[row] = command;
            page = row / ROWS;
            fill = true;
            message = labels.ui("program.added", row + 1);
            return;
        }
        message = labels.ui("program.clear");
    }

    private void example(List<ItemStack> cart, String address) {
        if (Arrays.stream(draft).anyMatch(line -> !line.isBlank())) {
            message = labels.ui("program.blankFirst");
            return;
        }
        String id = cart.isEmpty() ? "Ingredient_Stick" : cart.getFirst().getItemId();
        int quantity = cart.isEmpty() ? 4 : Math.clamp(cart.getFirst().getQuantity(), 1, ShoppingListUse.ORDER_LIMIT);
        String to = address.isEmpty() ? "Mill" : address;
        var lines = List.of("COUNT " + id, "IF >= " + quantity + " GOTO 4", "STOP",
            "ORDER " + quantity + " " + id + " " + to, "STOP");
        String error = StockProgram.check(lines, labels);
        if (error != null) {
            message = error;
            return;
        }
        replace(lines);
        message = labels.ui("program.draft");
    }

    void click(World world, long pos, String button, List<ItemStack> cart, String address) {
        var live = StockProgram.read(link, author, labels);
        if (live == null) { reset(); return; }
        if (button.equals("Code")) {
            opened = !opened;
            if (!opened || loaded) return;
            button = "ReloadCode";
        }
        if (!opened) return;
        switch (button) {
            case "ReloadCode" -> {
                replace(live.lines());
                revision = live.revision();
                message = "";
            }
            case "BlankCode" -> {
                replace(List.of());
                message = labels.ui("program.blank");
            }
            case "SampleCode" -> example(cart, address);
            case "PageCode", "PreviousCode" -> {
                page = Math.floorMod(page + (button.equals("PageCode") ? 1 : -1), PAGES);
                fill = true;
            }
            case "TipsCode" -> {
                tip = (tip + 1) % TIPS;
                message = "";
            }
            case "SaveCode", "RunCode", "StopCode" -> {
                var command = button.equals("RunCode") ? Command.RUN : button.equals("SaveCode") ? Command.SAVE : Command.STOP;
                var result = StockProgram.edit(world, pos, link, author, revision, List.of(draft), command, labels);
                message = result.message();
                if (result.saved()) revision = StockProgram.read(link, author, labels).revision();
            }
        }
    }

    void show(BlockScreen.View view) {
        var live = StockProgram.read(link, author, labels);
        if (live == null && loaded) reset();
        view.visible("#Code", live != null);
        view.text("#CodeText", labels.ui(opened ? "market.order" : "landing.code"));
        view.visible("#CartPanel", !opened);
        view.visible("#ProgramPanel", opened);
        if (!opened || live == null) return;
        // Alternate the two field sets so delayed input from the last page cannot rewrite this one.
        int panel = page % 2;
        view.visible("#ProgramPage0", panel == 0);
        view.visible("#ProgramPage1", panel == 1);
        if (fill) {
            for (int i = 0; i < ROWS; i++) {
                int number = page * ROWS + i, field = panel * ROWS + i;
                view.text("#ScriptNumber" + field, Integer.toString(number + 1));
                view.inputValue("#Script" + field, draft[number]);
            }
            fill = false;
        }
        String state = labels.ui(live.running() ? "program.running" : "program.stopped");
        view.text("#ProgramLine", state + " · " + labels.ui(live.row() > draft.length ? "program.end" : "program.line", live.row()));
        view.text("#ProgramValue", labels.ui("program.value", live.value()));
        view.text("#ProgramStatus", live.revision() == revision ? live.status() : labels.ui("program.changed"));
        view.text("#ProgramHint", !message.isEmpty() ? message : tip());
    }
}
