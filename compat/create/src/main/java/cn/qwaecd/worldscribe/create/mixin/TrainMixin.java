package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Railway;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.trains.station.TrainEditPacket;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.UUID;

@Mixin(value = TrainEditPacket.class, remap = false)
abstract class TrainMixin {
    @Shadow @Final protected UUID id;

    @WrapMethod(method = "handleSided")
    private void wsCreate$train(Player player, Operation<Void> original) {
        var pending = CreateEvents.begin(() -> Railway.train(player, id));
        original.call(player);
        CreateEvents.finish(pending);
    }
}
