package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.ShipActions;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.simulated_team.simulated.content.blocks.physics_assembler.PhysicsAssemblerBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(value = PhysicsAssemblerBlockEntity.class, remap = false)
abstract class AssemblerMixin {
    @Unique private UUID wsAir$initiator;

    // Only an accepted request starts alignment. A failed or cancelled alignment produces no event.
    @Inject(method = "startDisassembling", at = @At("RETURN"))
    private void wsAir$begin(CallbackInfo ci) {
        wsAir$initiator = ShipActions.issuer();
    }

    @WrapMethod(method = "placeIntoWorld")
    private void wsAir$finish(Operation<Void> original) {
        ShipActions.as(wsAir$initiator, () -> original.call());
    }

    @Inject(method = "stopDisassembling", at = @At("HEAD"))
    private void wsAir$release(CallbackInfo ci) {
        wsAir$initiator = null;
    }
}
