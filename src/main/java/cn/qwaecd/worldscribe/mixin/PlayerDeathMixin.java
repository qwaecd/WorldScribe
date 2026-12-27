package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.EntityAudit;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
abstract class PlayerDeathMixin {
    // The cancelled path returns before the final RETURN.
    @Inject(method = "die", at = @At("TAIL"))
    private void worldscribe$death(DamageSource source, CallbackInfo ci) {
        EntityAudit.died((ServerPlayer) (Object) this, source);
    }
}
