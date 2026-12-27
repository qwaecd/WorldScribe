package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.AirAudit;
import cn.qwaecd.worldscribe.aeronautics.FlightSettings;
import cn.qwaecd.worldscribe.aeronautics.PendingInput;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.simulated_team.simulated.content.blocks.steering_wheel.SteeringWheelBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(value = SteeringWheelBlockEntity.class, remap = false)
abstract class WheelMixin implements PendingInput {
    @Unique private UUID wsAir$issuer;
    @Unique private float wsAir$requested;

    @Override public void wsAir$input(UUID actor, float angle) {
        wsAir$issuer = actor;
        wsAir$requested = angle;
    }

    // Intermediate packets can be replaced while the previous movement is still in progress.
    @WrapMethod(method = "updateTargetAngle")
    private void wsAir$apply(float target, Operation<Void> original) {
        var wheel = (SteeringWheelBlockEntity) (Object) this;
        var actor = wsAir$issuer;
        wsAir$issuer = null;
        float previous = wheel.targetAngle;
        boolean matched = actor != null && Float.isFinite(target) && target == wsAir$requested;
        original.call(target);
        if (matched) AirAudit.guard(() -> FlightSettings.wheel(wheel, actor, previous));
    }
}
