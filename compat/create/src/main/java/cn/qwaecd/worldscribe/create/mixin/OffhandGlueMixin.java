package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Structures;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.content.contraptions.glue.SuperGlueHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SuperGlueHandler.class, remap = false)
abstract class OffhandGlueMixin {
    @WrapOperation(method = "glueInOffHandAppliesOnBlockPlace", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"))
    private static boolean wsCreate$offhand(Level level, Entity glue, Operation<Boolean> original,
            BlockEvent.EntityPlaceEvent event, BlockPos pos, Player player) {
        boolean added = original.call(level, glue);
        if (added) CreateEvents.finish(() -> Structures.glue(player, glue, true));
        return added;
    }
}
