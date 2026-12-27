package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Railway;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import com.simibubi.create.content.trains.station.StationEditPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = StationEditPacket.class, remap = false)
abstract class StationMixin {
    @Shadow @Final private Boolean tryAssemble;

    @WrapMethod(method = "applySettings(Lnet/minecraft/server/level/ServerPlayer;Lcom/simibubi/create/content/trains/station/StationBlockEntity;)V")
    private void wsCreate$station(ServerPlayer player, StationBlockEntity block, Operation<Void> original) {
        var pending = CreateEvents.begin(() -> Railway.station(player, block, Boolean.TRUE.equals(tryAssemble)));
        original.call(player, block);
        CreateEvents.finish(pending);
    }
}
