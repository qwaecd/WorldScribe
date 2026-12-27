package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.AirAudit;
import cn.qwaecd.worldscribe.aeronautics.PendingInput;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.simulated_team.simulated.content.blocks.steering_wheel.SteeringWheelBlockEntity;
import dev.simulated_team.simulated.network.packets.SteeringWheelPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = SteeringWheelPacket.class, remap = false)
abstract class WheelInputMixin {
    @WrapOperation(method = "handle", at = @At(value = "FIELD",
            target = "Ldev/simulated_team/simulated/content/blocks/steering_wheel/SteeringWheelBlockEntity;targetAngleToUpdate:F"))
    private void wsAir$request(SteeringWheelBlockEntity wheel, float angle, Operation<Void> original,
                               @Local ServerPlayer player) {
        original.call(wheel, angle);
        AirAudit.guard(() -> ((PendingInput) wheel).wsAir$input(AirAudit.player(player), angle));
    }
}
