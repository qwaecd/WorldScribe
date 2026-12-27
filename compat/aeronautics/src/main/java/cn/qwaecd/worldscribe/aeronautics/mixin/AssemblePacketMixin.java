package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.AirAudit;
import cn.qwaecd.worldscribe.aeronautics.ShipActions;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.simulated_team.simulated.content.blocks.physics_assembler.PhysicsAssemblerBlockEntity;
import dev.simulated_team.simulated.network.packets.AssemblePacket;
import foundry.veil.api.network.handler.ServerPacketContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = AssemblePacket.class, remap = false)
abstract class AssemblePacketMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Ldev/simulated_team/simulated/content/blocks/physics_assembler/PhysicsAssemblerBlockEntity;assembleOrDisassemble()V"))
    private void wsAir$request(PhysicsAssemblerBlockEntity assembler, Operation<Void> original,
                               ServerPacketContext context) {
        var player = AirAudit.read(() -> AirAudit.player(context.player()));
        ShipActions.as(player, assembler.getBlockPos(), () -> original.call(assembler));
    }
}
