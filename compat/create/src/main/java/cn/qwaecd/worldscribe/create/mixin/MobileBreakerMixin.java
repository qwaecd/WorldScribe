package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Machines;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.kinetics.base.BlockBreakingMovementBehaviour;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = BlockBreakingMovementBehaviour.class, remap = false)
abstract class MobileBreakerMixin {
    @WrapMethod(method = "destroyBlock")
    private void wsCreate$break(MovementContext context, BlockPos target, Operation<Void> original) {
        var pending = CreateEvents.begin(() -> Machines.mobileBreaker(context, target));
        original.call(context, target);
        CreateEvents.finish(pending);
    }
}
