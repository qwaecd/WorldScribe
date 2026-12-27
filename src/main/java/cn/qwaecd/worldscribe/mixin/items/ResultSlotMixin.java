package cn.qwaecd.worldscribe.mixin.items;

import cn.qwaecd.worldscribe.capture.items.ResultCapture;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ResultSlot.class, MerchantResultSlot.class})
abstract class ResultSlotMixin {
    @Inject(method = "onTake", at = @At("RETURN"))
    private void worldscribe$take(Player player, ItemStack transferredOrRemaining, CallbackInfo ci) {
        ResultCapture.taken(player, (Slot) (Object) this, transferredOrRemaining);
    }
}
