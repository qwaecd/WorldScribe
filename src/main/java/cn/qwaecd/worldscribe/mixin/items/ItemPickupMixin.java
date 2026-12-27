package cn.qwaecd.worldscribe.mixin.items;

import cn.qwaecd.worldscribe.capture.items.ItemCapture;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemEntity.class)
abstract class ItemPickupMixin {
    // In 1.21.1 add() can shrink the stack and still return false. NeoForge then skips
    // Pickup.Post. Use its existing pre-insertion copy, after the cancellable Pre event.
    @WrapOperation(method = "playerTouch", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private boolean worldscribe$pickup(Inventory inventory, ItemStack stack, Operation<Boolean> original,
                                       @Local(argsOnly = true) Player player, @Local(ordinal = 1) ItemStack before) {
        boolean result = original.call(inventory, stack);
        ItemCapture.pickup(player, (ItemEntity) (Object) this, before, stack);
        return result;
    }
}
