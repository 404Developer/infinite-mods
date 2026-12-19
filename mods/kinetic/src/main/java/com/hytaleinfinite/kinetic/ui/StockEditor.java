package com.hytaleinfinite.kinetic.ui;

import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.ui.BlockScreen;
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
        "SaveCode", "RunCode", "StopCode", "PageCode", "TipsCode");
    private static final String[] TIPS = {
        "Pick stock for COUNT · Try Example on a blank page",
        "Save stops · Run restarts · Stop keeps the draft",
        "SET 8  ·  ADD -1  ·  IF > 0 GOTO 2  ·  STOP",
        "COUNT Ingredient_Stick  ·  WAIT 5  ·  GOTO 1",
        "ORDER 4 Ingredient_Stick Mill  ·  $ uses the value",
        "Device offsets use X Y Z from here · Range 16",
        "READ 1 0 0 RPM  ·  READ 0 1 0 INPUT",
        "LEVEL 0 -1 0 $  ·  ANGLE 0 0 1 90  ·  RPM -1 0 0 48",
        "DO 1 0 0 PULSE  ·  TRIGGER 0 -1 0  ·  SHOW 0 0 2 $",
        "Machine steps wait for you · Power pauses the link"
    };

    private final Freight link;
    private final UUID author;
    private final String[] draft = new String[StockProgram.LINES];
    private long revision;
    private int page, tip;
    private boolean opened, loaded, fill;
    private String message = "";

    StockEditor(Freight link, UUID author) {
        this.link = link;
        this.author = author;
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
        if (!opened || index / 6 != page || index < 0 || index >= draft.length) return;
        if (value.length() > StockProgram.WIDTH || value.chars().anyMatch(Character::isISOControl)) {
            fill = true;
            message = "Use one line of up to " + StockProgram.WIDTH + " characters";
            return;
        }
        draft[index] = value;
        message = "";
    }

    void count(String id) {
        String command = "COUNT " + id;
        if (command.length() > StockProgram.WIDTH) {
            message = "This item ID is too long";
            return;
        }
        for (int i = 0; i < draft.length; i++) {
            int row = (page * 6 + i) % draft.length;
            if (!draft[row].isBlank()) continue;
            draft[row] = command;
            page = row / 6;
            fill = true;
            message = "Added COUNT on line " + (row + 1);
            return;
        }
        message = "Clear a line first";
    }

    private void example(List<ItemStack> cart, String address) {
        if (Arrays.stream(draft).anyMatch(line -> !line.isBlank())) {
            message = "Choose Blank first to replace your draft";
            return;
        }
        String id = cart.isEmpty() ? "Ingredient_Stick" : cart.getFirst().getItemId();
        int quantity = cart.isEmpty() ? 4 : Math.clamp(cart.getFirst().getQuantity(), 1, ShoppingListUse.ORDER_LIMIT);
        String to = address.isEmpty() ? "Mill" : address;
        var lines = List.of("COUNT " + id, "IF >= " + quantity + " GOTO 4", "STOP",
            "ORDER " + quantity + " " + id + " " + to, "STOP");
        String error = StockProgram.check(lines);
        if (error != null) {
            message = error;
            return;
        }
        replace(lines);
        message = "Draft only · Check the address before Run";
    }

    void click(World world, long pos, String button, List<ItemStack> cart, String address) {
        var live = StockProgram.read(link, author);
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
                message = "Blank draft · Save to remove the program";
            }
            case "SampleCode" -> example(cart, address);
            case "PageCode" -> page ^= 1;
            case "TipsCode" -> {
                tip = (tip + 1) % TIPS.length;
                message = "";
            }
            case "SaveCode", "RunCode", "StopCode" -> {
                var command = button.equals("RunCode") ? Command.RUN : button.equals("SaveCode") ? Command.SAVE : Command.STOP;
                var result = StockProgram.edit(world, pos, link, author, revision, List.of(draft), command);
                message = result.message();
                if (result.saved()) revision = StockProgram.read(link, author).revision();
            }
        }
    }

    void show(BlockScreen.View view) {
        var live = StockProgram.read(link, author);
        if (live == null && loaded) reset();
        view.visible("#Code", live != null);
        view.text("#CodeText", opened ? "Order" : "Code");
        view.visible("#CartPanel", !opened);
        view.visible("#ProgramPanel", opened);
        if (!opened || live == null) return;
        view.visible("#ProgramPage0", page == 0);
        view.visible("#ProgramPage1", page == 1);
        view.text("#PageCodeText", page == 0 ? "7–12 ›" : "‹ 1–6");
        if (fill) {
            for (int i = 0; i < draft.length; i++) view.inputValue("#Script" + i, draft[i]);
            fill = false;
        }
        String state = live.running() ? "Running" : "Stopped";
        view.text("#ProgramLine", state + " · " + (live.row() > draft.length ? "End" : "Line " + live.row()));
        view.text("#ProgramValue", "Value " + live.value());
        view.text("#ProgramStatus", live.revision() == revision ? live.status() : "Program changed · Reload first");
        view.text("#ProgramHint", !message.isEmpty() ? message : TIPS[tip]);
    }
}
