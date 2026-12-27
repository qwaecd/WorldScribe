package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.ArmEdit;
import cn.qwaecd.worldscribe.create.CreateEvents;
import com.simibubi.create.content.kinetics.mechanicalArm.ArmPlacementPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ArmPlacementPacket.class, remap = false)
abstract class ArmPacketMixin {
    @Inject(method = "handle", at = @At("TAIL"))
    private void wsCreate$placed(ServerPlayer player, CallbackInfo ci) {
        var packet = (ArmPlacementPacket) (Object) this;
        CreateEvents.finish(() -> {
            var level = player.serverLevel();
            if (CreateEvents.online(player, level) && level.isLoaded(packet.pos())
                    && level.getBlockEntity(packet.pos()) instanceof ArmEdit.Sink arm)
                arm.wsCreate$placed(player, packet.tag());
        });
    }
}
