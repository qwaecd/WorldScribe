package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.EntityAudit;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
abstract class DeathMixin {
    @Inject(method = "die", at = @At(value = "FIELD", opcode = Opcodes.PUTFIELD,
            target = "Lnet/minecraft/world/entity/LivingEntity;dead:Z", shift = At.Shift.AFTER))
    private void worldscribe$death(DamageSource source, CallbackInfo ci) {
        var entity = (LivingEntity) (Object) this;
        if (!entity.level().isClientSide()) EntityAudit.died(entity, source);
    }
}
