package cn.qwaecd.worldscribe.mixin.items;

import cn.qwaecd.worldscribe.capture.items.ItemCapture;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ArmorStand.class)
abstract class ArmorStandMixin {
    @WrapMethod(method = "swapItem")
    private boolean worldscribe$equip(Player player, EquipmentSlot slot, ItemStack stack, InteractionHand hand,
                                      Operation<Boolean> original) {
        return ItemCapture.equip((ArmorStand) (Object) this, player, slot,
                () -> original.call(player, slot, stack, hand));
    }
}
