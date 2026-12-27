package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.AirAudit;
import cn.qwaecd.worldscribe.aeronautics.ShipControls;
import dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler;
import net.minecraft.server.level.ServerLevel;
import org.joml.Quaterniondc;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

@Mixin(value = PhysicsStaffServerHandler.class, remap = false)
abstract class StaffDragMixin {
    @Shadow private ServerLevel level;

    // This call only occurs after creating a session. Per-tick aim updates skip this branch.
    @Inject(method = "drag", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Ldev/simulated_team/simulated/content/physics_staff/PhysicsStaffServerHandler;markDraggingSessionsDirty()V"))
    private void wsAir$drag(UUID player, UUID ship, Vector3dc goal, Vector3dc anchor, Quaterniondc orientation,
                            CallbackInfo ci) {
        AirAudit.guard(() -> ShipControls.startDrag(level, player, ship));
    }
}
