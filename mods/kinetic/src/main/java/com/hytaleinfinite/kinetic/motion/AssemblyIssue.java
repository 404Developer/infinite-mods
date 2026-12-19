package com.hytaleinfinite.kinetic.motion;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hytaleinfinite.api.Format;
import com.hytaleinfinite.api.world.BlockPos;
import com.hytaleinfinite.api.world.Fluids;

/** First failed check on an actual drive attempt. Never hold a world or chunk reference. */
public record AssemblyIssue(String reason, String block, long pos) {
    private static final ScopedValue<LinearDrive> REPORT = ScopedValue.newInstance();

    static ScopedValue.Carrier watching(LinearDrive drive) {
        return ScopedValue.where(REPORT, drive);
    }

    static boolean fail(World world, long pos, String reason) {
        if (REPORT.isBound()) report(REPORT.get(), world, pos, reason);
        return false;
    }

    static void report(LinearDrive drive, World world, long pos, String reason) {
        if (drive.issue == null) drive.issue = at(world, pos, reason);
    }

    public static AssemblyIssue at(World world, long pos, String reason) {
        String name = LinearMotion.id(world, pos);
        if (name.isEmpty()) {
            reason = LinearMotion.inBounds(world, pos) ? "Section unloaded" : "Outside the world";
        } else if (BlockType.EMPTY_KEY.equals(name)) {
            var fluid = Fluids.fluid(world, BlockPos.x(pos), BlockPos.y(pos), BlockPos.z(pos));
            name = fluid == null ? "" : fluid.getId();
        }
        return new AssemblyIssue(reason, name, pos);
    }

    /** Only a physical obstruction ends a stroke. Unloaded sections and temporary claims just wait. */
    boolean obstruction() {
        return switch (reason) {
            case "Path blocked", "Cannot move", "Rack blocked", "Head obstructed", "Outside the world",
                "Check support and attachments", "Attached to the drive" -> true;
            default -> false;
        };
    }

    public String location() {
        return "X " + BlockPos.x(pos) + "  Y " + BlockPos.y(pos) + "  Z " + BlockPos.z(pos);
    }

    public String name(String language) {
        if (block.isEmpty()) return "";
        var item = Item.getAssetMap().getAsset(block);
        return item == null ? block.replace('_', ' ') : Format.name(item, language);
    }

    public String summary() {
        return summary(I18nModule.DEFAULT_LANGUAGE);
    }

    public String summary(String language) {
        return block.isEmpty() ? reason : reason + " · " + name(language);
    }
}
