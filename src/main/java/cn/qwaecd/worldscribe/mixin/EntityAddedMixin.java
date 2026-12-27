package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.WorldChanges;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
abstract class EntityAddedMixin {
    @Inject(method = "addFreshEntity", at = @At("RETURN"))
    private void worldscribe$added(Entity entity, CallbackInfoReturnable<Boolean> result) {
        if (result.getReturnValueZ() && !entity.isRemoved()) WorldChanges.added((ServerLevel) (Object) this, entity);
    }
}
