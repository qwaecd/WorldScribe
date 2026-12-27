package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.capture.WorldChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(FireBlock.class)
abstract class SpreadMixin {
    @WrapMethod(method = "tick")
    private void worldscribe$tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, Operation<Void> original) {
        try (var scope = WorldChanges.machine(level, Action.FIRE_SPREAD, pos)) {
            original.call(state, level, pos, random);
            if (scope != null) scope.finish(true);
        }
    }
}
