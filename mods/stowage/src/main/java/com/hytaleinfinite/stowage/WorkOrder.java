package com.hytaleinfinite.stowage;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import java.util.Arrays;
import java.util.UUID;

/** The grid stores item identifiers and preferences only. Material remains in the host until delivery. */
final class WorkOrder {
    static final BuilderCodec<WorkOrder> CODEC = BuilderCodec.builder(WorkOrder.class, WorkOrder::new)
        .append(new KeyedCodec<>("Recipe", Codec.STRING), (p,v) -> p.recipe = v, p -> p.recipe).add()
        .append(new KeyedCodec<>("Grid", Codec.STRING_ARRAY), (p,v) -> p.grid = v, p -> p.grid).add()
        .append(new KeyedCodec<>("Fuel", Codec.STRING), (p,v) -> p.fuel = v, p -> p.fuel).add()
        .append(new KeyedCodec<>("Heat", Codec.INTEGER), (p,v) -> p.heat = v, p -> p.heat).add()
        .append(new KeyedCodec<>("Ash", Codec.INTEGER), (p,v) -> p.ash = v, p -> p.ash).add()
        .append(new KeyedCodec<>("Host", Codec.UUID_STRING), (p,v) -> p.host = v, p -> p.host).add()
        .append(new KeyedCodec<>("Owner", Codec.UUID_STRING), (p,v) -> p.owner = v, p -> p.owner).add()
        .append(new KeyedCodec<>("Repeat", Codec.BOOLEAN), (p,v) -> p.repeat = v, p -> p.repeat).add()
        .append(new KeyedCodec<>("Elapsed", Codec.INTEGER), (p,v) -> p.elapsed = v, p -> p.elapsed).add()
        .append(new KeyedCodec<>("Bill", Codec.STRING), (p,v) -> p.bill = v, p -> p.bill).add()
        .build();

    String recipe = "", fuel = "Ingredient_Charcoal", bill = "";
    String[] grid = new String[9];
    int heat, ash, elapsed;
    UUID host, owner;
    boolean repeat;

    WorkOrder() { Arrays.fill(grid, ""); }

    static boolean role(Fitting role) {
        return role == Fitting.GRID || role == Fitting.CUTTER || fire(role);
    }

    static boolean fire(Fitting role) {
        return role == Fitting.FURNACE || role == Fitting.SMOKER || role == Fitting.BLAST;
    }

    boolean running() { return owner != null; }

    // Detaching a running job would strand its timer at the old host.
    // Pausing suspends the timer only. Stop releases it without losing heat or grid pins.
    static boolean busy(ItemStack module) {
        if (!role(Fitting.type(module))) return false;
        var rule = FittingRule.read(module);
        return rule == null || rule.work == null || rule.work.running();
    }

    boolean valid(ItemStack module) {
        var kind = Fitting.type(module);
        if (!role(kind) || recipe == null || recipe.length() > 512 || grid == null || grid.length != 9
                || fuel == null || fuel.isBlank() || fuel.length() > 256 || bill == null || bill.length() > 8192
                || heat < 0 || heat > 600000 || ash < 0 || ash > 10000 || elapsed < -1 || elapsed > 600000
                || !fire(kind) && (heat != 0 || ash != 0) || repeat && !kind.advanced(module)) return false;
        for (var id : grid) if (id == null || id.length() > 256 || recipe.isEmpty() && !id.isEmpty()) return false;
        if (running()) return host != null && !recipe.isBlank() && !bill.isBlank();
        return host == null && !repeat && elapsed == 0 && bill.isEmpty();
    }

    void select(String id) {
        stop();
        if (!recipe.equals(id)) Arrays.fill(grid, "");
        recipe = id;
    }

    void start(UUID account, UUID destination, boolean automatic, String signature) {
        owner = account;
        host = destination;
        repeat = automatic;
        elapsed = -1; // align to the next pulse without counting time before confirmation
        bill = signature;
    }

    void stop() {
        host = owner = null;
        repeat = false;
        elapsed = 0;
        bill = "";
    }

    void paid(int remaining, int ashCount) {
        heat = remaining;
        ash = ashCount;
        if (repeat) elapsed = 0;
        else stop();
    }
}
