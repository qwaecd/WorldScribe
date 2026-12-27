package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.FlightSettings;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.simulated_team.simulated.content.blocks.throttle_lever.ThrottleLeverBlockEntity;
import dev.simulated_team.simulated.network.packets.ThrottleLeverSignalPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ThrottleLeverSignalPacket.class, remap = false)
abstract class ThrottleMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Ldev/simulated_team/simulated/content/blocks/throttle_lever/ThrottleLeverBlockEntity;setSignal(I)V"))
    private void wsAir$throttle(ThrottleLeverBlockEntity block, int signal, Operation<Void> original,
                                @Local ServerPlayer player) {
        FlightSettings.throttle(block, player, () -> original.call(block, signal));
    }
}
