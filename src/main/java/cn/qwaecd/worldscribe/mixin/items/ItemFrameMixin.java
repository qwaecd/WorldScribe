package cn.qwaecd.worldscribe.mixin.items;

import cn.qwaecd.worldscribe.capture.items.ItemCapture;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ItemFrame.class)
abstract class ItemFrameMixin {
    @WrapMethod(method = "interact")
    private InteractionResult worldscribe$display(Player player, InteractionHand hand, Operation<InteractionResult> original) {
        return ItemCapture.interact((ItemFrame) (Object) this, player, () -> original.call(player, hand));
    }

    @WrapMethod(method = "hurt")
    private boolean worldscribe$remove(DamageSource source, float damage, Operation<Boolean> original) {
        return ItemCapture.remove((ItemFrame) (Object) this, source.getEntity(),
                () -> original.call(source, damage));
    }
}
