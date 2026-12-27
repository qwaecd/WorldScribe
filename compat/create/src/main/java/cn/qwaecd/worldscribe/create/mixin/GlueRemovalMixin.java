package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Structures;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.contraptions.glue.SuperGlueRemovalPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SuperGlueRemovalPacket.class, remap = false)
abstract class GlueRemovalMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;discard()V"))
    private void wsCreate$remove(Entity glue, Operation<Void> original, ServerPlayer player) {
        boolean live = !glue.isRemoved();
        original.call(glue);
        if (live) CreateEvents.finish(() -> Structures.glue(player, glue, false));
    }
}
