package cn.qwaecd.worldscribe.mixin.items;

import cn.qwaecd.worldscribe.capture.items.MenuCapture;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class ContainerClickMixin {
    // Called after the server verifies the menu, slot, owner and spectator flag. Ignore client snapshots.
    @WrapOperation(method = "handleContainerClick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/inventory/AbstractContainerMenu;clicked(IILnet/minecraft/world/inventory/ClickType;Lnet/minecraft/world/entity/player/Player;)V"))
    private void worldscribe$click(AbstractContainerMenu menu, int slot, int button, ClickType type,
                                   Player player, Operation<Void> original) {
        MenuCapture.click(menu, player, slot, type, () -> original.call(menu, slot, button, type, player));
    }
}
