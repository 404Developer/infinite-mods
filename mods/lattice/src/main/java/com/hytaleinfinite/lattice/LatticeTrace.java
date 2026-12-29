package com.hytaleinfinite.lattice;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.world.BlockPos;
import java.util.Locale;
import java.util.stream.Collectors;

/** Diagnostic switches apply across worlds. Runtime changes never rewrite
 * the startup defaults. Avoid player IDs, item metadata and link addresses. */
enum LatticeTrace {
    BLOCK, GRID, CRAFTING, DEBUG, TRACE;
    private static final HytaleLogger LOG=HytaleLogger.forEnclosingClass();
    volatile boolean enabled;
    String label() { return name().toLowerCase(Locale.ROOT); }

    static void change(World world,long pos) {
        if (BLOCK.enabled) LOG.atInfo().log("Lattice block update %s [%d, %d, %d]",
            world.getName(),BlockPos.x(pos),BlockPos.y(pos),BlockPos.z(pos));
    }

    static void route(Grid grid,long hops) {
        if (GRID.enabled) LOG.atInfo().log("Lattice grid %s #%d routed %d nodes, %d channel hops, %s, %s",
            grid.world.getName(),grid.segment.serial,grid.nodes.size(),hops,grid.mode(),
            grid.fault.isEmpty() ? "valid" : grid.fault);
    }

    static void power(Grid grid,boolean online) {
        if (GRID.enabled) LOG.atInfo().log("Lattice grid %s #%d power %s",
            grid.world.getName(),grid.segment.serial,online ? "on" : "off");
    }

    static void rebuilt(World world,int positions,int grids,long start) {
        if (start!=0 && DEBUG.enabled) LOG.atInfo().log("Lattice debug %s rebuilt %d positions into %d grids in %d us",
            world.getName(),positions,grids,(System.nanoTime()-start)/1000);
    }

    static void order(Grid grid,String action,int batches) {
        if (CRAFTING.enabled && grid!=null) LOG.atInfo().log("Lattice crafting %s #%d %s, %d batches",
            grid.world.getName(),grid.segment.serial,action,batches);
    }

    static void previewFailure(Throwable failure) {
        if (!(failure instanceof java.util.concurrent.CancellationException))
            LOG.atWarning().withCause(failure).log("Lattice order preview failed");
    }

    static void estimate(Grid grid,CraftingQuote quote,boolean paid) {
        if (DEBUG.enabled && CRAFTING.enabled) LOG.atInfo().log(
            "Lattice crafting debug %s #%d operations %d, input types %d, outputs %d, reserved %s",
            grid.world.getName(),grid.segment.serial,quote.operations,quote.ingredients.entries.size(),
            quote.products.entries.size(),paid);
    }

    static String stack() {
        return StackWalker.getInstance().walk(path->path.skip(1)
            .map(StackWalker.StackFrame::toString).collect(Collectors.joining(" <- ")));
    }
}
