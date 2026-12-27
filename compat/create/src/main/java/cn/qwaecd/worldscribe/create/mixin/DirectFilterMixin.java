package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.PlayerEdits;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsInputHandler;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Non-scrollable filters are applied directly, outside ValueSettingsPacket. */
@Mixin(value = ValueSettingsInputHandler.class, remap = false)
abstract class DirectFilterMixin {
    @WrapOperation(method = "onBlockActivated", at = @At(value = "INVOKE", target =
            "Lcom/simibubi/create/foundation/blockEntity/behaviour/ValueSettingsBehaviour;onShortInteract(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/InteractionHand;Lnet/minecraft/core/Direction;Lnet/minecraft/world/phys/BlockHitResult;)V"))
    private static void wsCreate$filter(ValueSettingsBehaviour behaviour, Player player, InteractionHand hand,
                                        Direction face, BlockHitResult hit, Operation<Void> original) {
        var edit = behaviour instanceof FilteringBehaviour filter
                ? CreateEvents.begin(() -> PlayerEdits.configure(player, filter.blockEntity)) : null;
        original.call(behaviour, player, hand, face, hit);
        CreateEvents.finish(edit);
    }
}
