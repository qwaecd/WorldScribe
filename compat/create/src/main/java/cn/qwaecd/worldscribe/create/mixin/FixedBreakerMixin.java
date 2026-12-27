package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Machines;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = BlockBreakingKineticBlockEntity.class, remap = false)
abstract class FixedBreakerMixin {
    @Shadow protected BlockPos breakingPos;

    @WrapMethod(method = "onBlockBroken")
    private void wsCreate$break(BlockState state, Operation<Void> original) {
        var machine = (BlockBreakingKineticBlockEntity) (Object) this;
        var pending = CreateEvents.begin(() -> Machines.fixedBreaker(machine, breakingPos));
        original.call(state);
        CreateEvents.finish(pending);
    }
}
