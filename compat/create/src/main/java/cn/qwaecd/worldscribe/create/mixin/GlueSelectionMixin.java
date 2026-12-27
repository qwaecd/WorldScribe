package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Structures;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.contraptions.glue.SuperGlueSelectionPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SuperGlueSelectionPacket.class, remap = false)
abstract class GlueSelectionMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private boolean wsCreate$selection(Level level, Entity glue, Operation<Boolean> original, ServerPlayer player) {
        boolean added = original.call(level, glue);
        if (added) CreateEvents.finish(() -> Structures.glue(player, glue, true));
        return added;
    }
}
