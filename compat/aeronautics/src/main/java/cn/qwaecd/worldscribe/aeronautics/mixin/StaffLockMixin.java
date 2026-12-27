package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.ShipControls;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.simulated_team.simulated.content.physics_staff.PhysicsStaffServerHandler;
import dev.simulated_team.simulated.network.packets.physics_staff.PhysicsStaffActionPacket;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.UUID;

@Mixin(value = PhysicsStaffActionPacket.class, remap = false)
abstract class StaffLockMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Ldev/simulated_team/simulated/content/physics_staff/PhysicsStaffServerHandler;toggleLock(Ljava/util/UUID;)V"))
    private void wsAir$toggle(PhysicsStaffServerHandler handler, UUID id, Operation<Void> original, @Local Player player) {
        ShipControls.toggle(handler, id, player, () -> original.call(handler, id));
    }
}
