package cn.qwaecd.worldscribe.sable;

import cn.qwaecd.worldscribe.api.neoforge.BlockResolver;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.Pose3d;
import dev.ryanhcode.sable.mixinterface.plot.SubLevelContainerHolder;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PlotResolverTest {
    private static final UUID ID = UUID.fromString("4fd23661-48a6-439b-b5d4-eb1bfd3934c6");
    private static final BlockPos ORIGIN = new BlockPos(20_481_032, 128, 20_481_032);
    private static final BlockPos TARGET = ORIGIN.offset(-2, 1, 3);

    private final Level level = mock(Level.class, withSettings().extraInterfaces(SubLevelContainerHolder.class));
    private final SubLevelContainer grid = mock(SubLevelContainer.class, withSettings()
            .useConstructor(level, SubLevelContainer.DEFAULT_LOG_SIZE_LENGTH, SubLevelContainer.DEFAULT_LOG_PLOT_SIZE,
                    SubLevelContainer.DEFAULT_ORIGIN, SubLevelContainer.DEFAULT_ORIGIN)
            .defaultAnswer(CALLS_REAL_METHODS));
    private final SubLevel sub = mock(SubLevel.class);
    private final LevelPlot plot = mock(LevelPlot.class);
    private final SubLevelContainer loaded = mock(SubLevelContainer.class);

    @BeforeEach
    void attach() {
        when(((SubLevelContainerHolder) level).sable$getPlotContainer()).thenReturn(grid);
    }

    @Test
    void absentOrForeignGridDoesNotClaimGround() {
        var holder = (SubLevelContainerHolder) level;
        when(holder.sable$getPlotContainer()).thenReturn(null);
        unresolved(BlockPos.ZERO);
        when(holder.sable$getPlotContainer()).thenReturn(mock(SubLevelContainer.class));
        unresolved(BlockPos.ZERO);
    }

    @Test
    void reservedAreaIsHalfOpenAndEmptySlotsDoNotFallBackToGround() {
        for (var pos : new BlockPos[]{BlockPos.ZERO, new BlockPos(20_479_999, 0, 20_480_000),
                new BlockPos(20_480_000, 0, 20_742_144)}) {
            assertSame(BlockResolver.NotApplicable.INSTANCE, PlotResolver.resolve(level, pos));
        }
        unresolved(new BlockPos(20_480_000, -60, 20_480_000));
        unresolved(new BlockPos(20_742_143, 319, 20_742_143));
    }

    private void load() {
        when(((SubLevelContainerHolder) level).sable$getPlotContainer()).thenReturn(loaded);
        when(loaded.getLevel()).thenReturn(level);
        when(loaded.inBounds(TARGET)).thenReturn(true);
        when(loaded.getPlot(new ChunkPos(TARGET))).thenReturn(plot);
        when(plot.contains(TARGET.getX(), TARGET.getZ())).thenReturn(true);
        when(plot.getCenterBlock()).thenReturn(ORIGIN);
        when(plot.getSubLevel()).thenReturn(sub);
        when(sub.getPlot()).thenReturn(plot);
        when(sub.getLevel()).thenReturn(level);
        when(sub.getUniqueId()).thenReturn(ID);
        when(loaded.getSubLevel(ID)).thenReturn(sub);
    }

    private void unresolved(BlockPos pos) {
        assertInstanceOf(BlockResolver.Unresolved.class, PlotResolver.resolve(level, pos));
    }

    private BlockResolver.Local local() {
        return assertInstanceOf(BlockResolver.Local.class, PlotResolver.resolve(level, TARGET));
    }

    @Test
    void rejectsMissingOrMismatchedPlot() {
        load();
        when(plot.contains(TARGET.getX(), TARGET.getZ())).thenReturn(false);
        unresolved(TARGET);
        when(plot.contains(TARGET.getX(), TARGET.getZ())).thenReturn(true);
        when(plot.getSubLevel()).thenReturn(null);
        unresolved(TARGET);
        when(plot.getSubLevel()).thenReturn(sub);
        when(sub.getPlot()).thenReturn(mock(LevelPlot.class));
        unresolved(TARGET);
    }

    @Test
    void rejectsRemovedOrForeignOwner() {
        load();
        when(sub.isRemoved()).thenReturn(true);
        unresolved(TARGET);
        when(sub.isRemoved()).thenReturn(false);
        when(sub.getLevel()).thenReturn(null);
        unresolved(TARGET);
        verify(sub, never()).logicalPose();
    }

    @Test
    void rejectsIncompleteOrStaleUuidIndex() {
        load();
        when(loaded.getSubLevel(ID)).thenReturn(null);
        unresolved(TARGET);
        when(loaded.getSubLevel(ID)).thenReturn(mock(SubLevel.class));
        unresolved(TARGET);
        when(sub.getUniqueId()).thenReturn(null);
        unresolved(TARGET);
    }

    @Test
    void cellUsesPlotOriginAndSlotReuseChangesIdentityWithoutReadingPose() {
        load();
        var first = local();
        assertEquals(ID.toString(), first.instance());
        assertEquals(new BlockPos(-2, 1, 3), first.cell());
        var replacement = UUID.fromString("05f6ed75-53ac-4300-938e-36633d4e18ed");
        when(sub.getUniqueId()).thenReturn(replacement);
        when(loaded.getSubLevel(replacement)).thenReturn(sub);
        assertEquals(first.cell(), local().cell());
        assertEquals(replacement.toString(), local().instance());
        // A different storage origin must not be inferred from fixed overworld dimensions.
        when(plot.getCenterBlock()).thenReturn(ORIGIN.below(64));
        assertEquals(new BlockPos(-2, 65, 3), local().cell());
        verify(sub, never()).logicalPose();
    }

    @Test
    void realPoseUsesOriginalCellCenterIncludingNegativeFractionRotationAndScale() {
        load();
        var pose = new Pose3d();
        pose.rotationPoint().set(ORIGIN.getX() + .5, ORIGIN.getY() + .5, ORIGIN.getZ() + .5);
        when(sub.logicalPose()).thenReturn(pose);
        pose.position().set(-10.25, 70.25, 20.75);
        var first = local();
        verify(sub, never()).logicalPose();
        var sample = first.projection().get();
        assertEquals(new BlockPos(-13, 71, 23), sample);
        pose.orientation().rotationY(Math.PI / 2);
        pose.position().set(100.25, 70.25, -10.75);
        var second = local();
        assertEquals(first.instance(), second.instance());
        assertEquals(first.cell(), second.cell());
        assertEquals(new BlockPos(103, 71, -9), second.projection().get());
        pose.scale().set(.5, 2, 1.5);
        assertEquals(new BlockPos(104, 72, -10), local().projection().get());
        assertEquals(new BlockPos(-13, 71, 23), sample);
    }

    @Test
    void invalidProjectionLosesOnlyTheSample() {
        load();
        var pose = new Pose3d();
        when(sub.logicalPose()).thenReturn(pose);
        pose.rotationPoint().set(TARGET.getX() + .5, TARGET.getY() + .5, TARGET.getZ() + .5);
        for (double value : new double[]{Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY,
                Integer.MIN_VALUE - 0.5, Integer.MAX_VALUE + 1.0}) {
            pose.position().set(1, value, 2);
            var primary = local();
            assertEquals(new BlockPos(-2, 1, 3), primary.cell());
            assertNull(primary.projection().get());
        }
        pose.position().set(Integer.MIN_VALUE, -.1, Integer.MAX_VALUE + .75);
        assertEquals(new BlockPos(Integer.MIN_VALUE, -1, Integer.MAX_VALUE), local().projection().get());
    }
}
