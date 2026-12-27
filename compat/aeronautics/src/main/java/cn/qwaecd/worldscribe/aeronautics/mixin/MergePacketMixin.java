package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.AirAudit;
import cn.qwaecd.worldscribe.aeronautics.MergeRequest;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.simulated_team.simulated.content.blocks.merging_glue.MergingGlueBlockEntity;
import dev.simulated_team.simulated.network.packets.PlaceMergingGluePacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = PlaceMergingGluePacket.class, remap = false)
abstract class MergePacketMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
            target = "Ldev/simulated_team/simulated/content/blocks/merging_glue/MergingGlueBlockEntity;startControlling(Ldev/simulated_team/simulated/content/blocks/merging_glue/MergingGlueBlockEntity;)V"))
    private void wsAir$start(MergingGlueBlockEntity controller, MergingGlueBlockEntity partner, Operation<Void> original,
                             @Local ServerPlayer player) {
        original.call(controller, partner);
        AirAudit.guard(() -> {
            var actor = AirAudit.player(player);
            // The lighter ship may be the controller or the partner.
            ((MergeRequest) controller).wsAir$mergePlayer(actor);
            ((MergeRequest) partner).wsAir$mergePlayer(actor);
        });
    }
}
