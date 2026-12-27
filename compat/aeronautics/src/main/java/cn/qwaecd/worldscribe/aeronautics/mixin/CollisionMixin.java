package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.ShipActions;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback.CollisionResult;
import dev.ryanhcode.sable.physics.callback.FragileBlockCallback;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = FragileBlockCallback.class, remap = false)
abstract class CollisionMixin {
    @WrapOperation(method = "sable$onCollision", at = @At(value = "INVOKE",
            target = "Ldev/ryanhcode/sable/physics/callback/FragileBlockCallback;onHit(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lorg/joml/Vector3d;)Ldev/ryanhcode/sable/api/physics/callback/BlockSubLevelCollisionCallback$CollisionResult;"))
    private CollisionResult wsAir$hit(FragileBlockCallback receiver, ServerLevel level, BlockPos pos,
                                       BlockState state, Vector3d hit, Operation<CollisionResult> original,
                                       @Local(argsOnly = true, ordinal = 1) BlockPos other) {
        return ShipActions.impact(level, pos, other, () -> original.call(receiver, level, pos, state, hit));
    }
}
