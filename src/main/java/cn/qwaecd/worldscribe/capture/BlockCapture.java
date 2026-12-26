package cn.qwaecd.worldscribe.capture;

import cn.qwaecd.worldscribe.api.Draft;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.slf4j.Logger;

/** Only referenced by the current server-thread invocation. Game objects never enter the writer. */
public final class BlockCapture {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static long failures;

    private final ServerPlayer player;
    private final ServerLevel level;
    private final boolean placement;
    private BlockLocation removedCell;
    private final PendingChanges<BlockPos, BlockState> pending = new PendingChanges<>();

    private BlockCapture(ServerPlayer player, ServerLevel level, boolean placement) {
        this.player = player;
        this.level = level;
        this.placement = placement;
    }

    private static boolean eligible(ServerPlayer player, ServerLevel level) {
        return !(player instanceof FakePlayer) && level.getServer().isSameThread()
                && player.serverLevel() == level && !level.restoringBlockSnapshots
                && !level.captureBlockSnapshots && level.capturedBlockSnapshots.isEmpty();
    }

    public static BlockCapture removal(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        if (!eligible(player, level) || !WorldScribeApi.capturing(level, false)) return null;
        try {
            var capture = new BlockCapture(player, level, false);
            var before = capture.read(pos);
            if (before.isAir() || before.getBlock() != state.getBlock()) return null;
            capture.removedCell = WorldScribeApi.capture(level, pos);
            capture.pending.removal(pos.immutable(), before);
            return capture;
        } catch (RuntimeException problem) {
            report(problem);
            return null;
        }
    }

    public static BlockCapture placement(UseOnContext context) {
        // Check the held item before use consumes the last item in the stack. Other useOn
        // operations (e.g. hoeing) also create snapshots and must not become block placements.
        if (context.getPlayer() instanceof ServerPlayer player && context.getLevel() instanceof ServerLevel level
                && eligible(player, level) && context.getItemInHand().getItem() instanceof BlockItem
                && WorldScribeApi.capturing(level, true)) {
            return new BlockCapture(player, level, true);
        }
        return null;
    }

    public void collectPlacement() {
        try {
            var snapshots = level.capturedBlockSnapshots;
            if (snapshots.size() > Draft.MAX_FACTS) {
                throw new IllegalStateException("Too many snapshots for one placement: " + snapshots.size());
            }
            for (var snapshot : snapshots) {
                if (snapshot.getLevel() != level) throw new IllegalStateException("Mixed placement levels");
                BlockPos pos = snapshot.getPos();
                pending.placement(pos, snapshot.getState(), read(pos));
            }
        } catch (RuntimeException problem) {
            finish(false);
            report(problem);
        }
    }

    public void finish(boolean success) {
        try {
            var changes = pending.finish(success && eligible(player, level), this::read,
                    (a, b) -> a.getBlock() == b.getBlock(),
                    (pos, before, after) -> new WorldScribeApi.Change(pos, before, after, removedCell));
            if (!changes.isEmpty()) WorldScribeApi.recordBlocks(player, level, placement, changes);
        } catch (RuntimeException problem) {
            report(problem);
        }
    }

    private BlockState read(BlockPos pos) {
        if (!level.isLoaded(pos)) throw new IllegalStateException("Audit target no longer loaded");
        return level.getBlockState(pos);
    }

    // Fail open for gameplay and report the first failure and subsequent powers of two.
    private static void report(RuntimeException problem) {
        if (problem instanceof BlockLocation.Unresolved) return; // Already counted by the resolver.
        if (Long.bitCount(++failures) == 1) LOGGER.warn("Skipped block audit ({} capture failures)", failures, problem);
    }
}
