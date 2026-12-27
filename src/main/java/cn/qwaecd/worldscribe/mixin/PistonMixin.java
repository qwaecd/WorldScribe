package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.capture.WorldChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(PistonBaseBlock.class)
abstract class PistonMixin {
    @WrapMethod(method = "moveBlocks")
    private boolean worldscribe$moveBlocks(Level level, BlockPos pos, Direction facing, boolean extending, Operation<Boolean> original) {
        try (var scope = WorldChanges.machine(level, Action.PISTON, pos)) {
            boolean moved = original.call(level, pos, facing, extending);
            if (scope != null) scope.finish(moved);
            return moved;
        }
    }
}
