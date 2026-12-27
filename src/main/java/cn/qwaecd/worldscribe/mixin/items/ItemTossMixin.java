package cn.qwaecd.worldscribe.mixin.items;

import cn.qwaecd.worldscribe.capture.items.ItemCapture;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CommonHooks.class, remap = false)
abstract class ItemTossMixin {
    // Player.drop constructs the entity before NeoForge dispatches its cancellable event.
    @Inject(method = "onPlayerTossEvent", at = @At("RETURN"))
    private static void worldscribe$toss(Player player, ItemStack input, boolean trace,
                                         CallbackInfoReturnable<ItemEntity> result) {
        if (trace && result.getReturnValue() != null) ItemCapture.drop(player, result.getReturnValue());
    }
}
