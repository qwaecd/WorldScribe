package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Machines;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import com.simibubi.create.content.kinetics.deployer.DeployerFakePlayer;
import com.simibubi.create.content.kinetics.deployer.DeployerHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = DeployerHandler.class, remap = false)
abstract class DeployerMixin {
    @Inject(method = "activate", at = @At("HEAD"))
    private static void wsCreate$before(CallbackInfo ci, @Local(argsOnly = true) DeployerFakePlayer machine,
            @Local(argsOnly = true, ordinal = 0) Vec3 origin, @Local(argsOnly = true) BlockPos target,
            @Share("activation") LocalRef<Runnable> edit) {
        edit.set(CreateEvents.begin(() -> Machines.deploy(machine.serverLevel(), BlockPos.containing(origin), target)));
    }

    @Inject(method = "activate", at = @At("RETURN"))
    private static void wsCreate$after(CallbackInfo ci, @Share("activation") LocalRef<Runnable> edit) {
        CreateEvents.finish(edit.get());
    }
}
