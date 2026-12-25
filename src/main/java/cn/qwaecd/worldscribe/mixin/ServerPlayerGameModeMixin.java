package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.BlockCapture;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class ServerPlayerGameModeMixin {
    @Shadow protected ServerLevel level;
    @Shadow @Final protected ServerPlayer player;

    // The outer destroyBlock may return true even when the actual removal failed.
    @Inject(method = "removeBlock", at = @At("HEAD"))
    private void worldscribe$beforeRemoval(BlockPos pos, BlockState state, boolean canHarvest,
            CallbackInfoReturnable<Boolean> cir, @Share("removal") LocalRef<BlockCapture> pending) {
        pending.set(BlockCapture.removal(player, level, pos, state));
    }

    @Inject(method = "removeBlock", at = @At("RETURN"))
    private void worldscribe$afterRemoval(BlockPos pos, BlockState state, boolean canHarvest,
            CallbackInfoReturnable<Boolean> cir, @Share("removal") LocalRef<BlockCapture> pending) {
        if (pending.get() != null) pending.get().finish(cir.getReturnValueZ());
    }
}
