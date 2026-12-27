package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.PlayerEdits;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerPlayerGameMode.class)
abstract class RightClickMixin {
    @Inject(method = "useItemOn", at = @At("HEAD"))
    private void wsCreate$before(ServerPlayer player, Level level, ItemStack held, InteractionHand hand,
            BlockHitResult hit, CallbackInfoReturnable<InteractionResult> result, @Share("edit") LocalRef<Runnable> edit) {
        edit.set(CreateEvents.begin(() -> PlayerEdits.rightClick(player, level, hit.getBlockPos(), held)));
    }

    @Inject(method = "useItemOn", at = @At("RETURN"))
    private void wsCreate$after(CallbackInfoReturnable<InteractionResult> result, @Share("edit") LocalRef<Runnable> edit) {
        if (result.getReturnValue().consumesAction()) CreateEvents.finish(edit.get());
    }
}
