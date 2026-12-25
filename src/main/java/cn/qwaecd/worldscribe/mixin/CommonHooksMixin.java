package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.BlockCapture;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CommonHooks.class, remap = false)
abstract class CommonHooksMixin {
    // @Share gives each invocation its own local, including nested calls and exceptional exits.
    @Inject(method = "onPlaceItemIntoWorld", at = @At("HEAD"))
    private static void worldscribe$beforeUse(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir,
            @Share("placement") LocalRef<BlockCapture> pending) {
        pending.set(BlockCapture.placement(context));
    }

    // NeoForge 21.1 clones and clears the snapshot list before dispatching the cancellable event.
    @Inject(method = "onPlaceItemIntoWorld",
            at = @At(value = "INVOKE", target = "Ljava/util/ArrayList;clone()Ljava/lang/Object;"))
    private static void worldscribe$collectSnapshots(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir,
            @Share("placement") LocalRef<BlockCapture> pending) {
        if (pending.get() != null) pending.get().collectPlacement();
    }

    // Wait for cancellation, rollback, onPlace and neighbor updates to finish in this call.
    @Inject(method = "onPlaceItemIntoWorld", at = @At("RETURN"))
    private static void worldscribe$afterUse(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir,
            @Share("placement") LocalRef<BlockCapture> pending) {
        if (pending.get() != null) pending.get().finish(cir.getReturnValue().consumesAction());
    }
}
