package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.capture.WorldChanges;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SpongeBlock;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(SpongeBlock.class)
abstract class SpongeMixin {
    @WrapMethod(method = "tryAbsorbWater")
    private void worldscribe$tryAbsorbWater(Level level, BlockPos pos, Operation<Void> original) {
        try (var scope = WorldChanges.machine(level, Action.SPONGE, pos)) {
            original.call(level, pos);
            if (scope != null) scope.finish(true);
        }
    }
}
