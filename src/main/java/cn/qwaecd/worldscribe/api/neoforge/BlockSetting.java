package cn.qwaecd.worldscribe.api.neoforge;

import cn.qwaecd.worldscribe.api.Admission;
import cn.qwaecd.worldscribe.api.CommitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;

import java.util.function.Consumer;

/** Invoke synchronously at the successful server-side completion point with actual values. */
@FunctionalInterface
public interface BlockSetting<T> {
    Admission changed(ServerPlayer player, ServerLevel level, BlockPos pos, T before, T after,
                      Consumer<CommitResult> receipt);

    default Admission changed(ServerPlayer player, ServerLevel level, BlockPos pos, T before, T after) {
        return changed(player, level, pos, before, after, null);
    }

    default Admission changed(ServerPlayer player, BlockEntity block, T before, T after) {
        if (block == null || !(block.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread() || block.isRemoved()
                || !level.isLoaded(block.getBlockPos()) || level.getBlockEntity(block.getBlockPos()) != block) {
            return new Admission.Rejected(Admission.Reason.INVALID);
        }
        return changed(player, level, block.getBlockPos(), before, after);
    }
}
