package cn.qwaecd.worldscribe.sable;

import cn.qwaecd.worldscribe.api.neoforge.BlockResolver;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** Resolves Sable storage addresses on the server thread without loading chunks. */
final class PlotResolver {
    private PlotResolver() {}

    static BlockResolver.Result resolve(Level level, BlockPos input) {
        var grid = SubLevelContainer.getContainer(level);
        if (grid == null || grid.getLevel() != level) return new BlockResolver.Unresolved("missing or foreign Sable container");
        if (!grid.inBounds(input)) return BlockResolver.NotApplicable.INSTANCE;

        // An unoccupied or unloaded plot is still inside Sable's reserved storage area.
        var plot = grid.getPlot(new ChunkPos(input));
        if (plot == null || !plot.contains(input.getX(), input.getZ())) {
            return new BlockResolver.Unresolved("no loaded plot at storage position");
        }
        var sub = plot.getSubLevel();
        if (sub == null || sub.isRemoved() || sub.getLevel() != level || sub.getPlot() != plot) {
            return new BlockResolver.Unresolved("inactive or inconsistent plot owner");
        }
        var id = sub.getUniqueId();
        if (id == null || grid.getSubLevel(id) != sub) return new BlockResolver.Unresolved("inconsistent sub-level UUID index");

        var storage = input.immutable();
        var cell = storage.subtract(plot.getCenterBlock());
        return new BlockResolver.Local(id.toString(), cell, () -> project(sub.logicalPose(), storage));
    }

    private static BlockPos project(Pose3dc pose, BlockPos storage) {
        // The pose's pivot is in storage coordinates, independent of the plot-center offset.
        var world = pose.transformPosition(Vec3.atCenterOf(storage));
        if (!fitsCell(world.x) || !fitsCell(world.y) || !fitsCell(world.z)) return null;
        return BlockPos.containing(world);
    }

    private static boolean fitsCell(double value) {
        // Half-open bounds also reject NaN and infinities before Minecraft's narrowing cast.
        return value >= Integer.MIN_VALUE && value < (double) Integer.MAX_VALUE + 1;
    }
}
