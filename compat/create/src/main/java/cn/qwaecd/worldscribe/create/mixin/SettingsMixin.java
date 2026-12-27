package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.PlayerEdits;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsPacket;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = ValueSettingsPacket.class, remap = false)
abstract class SettingsMixin {
    @WrapMethod(method = "applySettings(Lnet/minecraft/server/level/ServerPlayer;Lcom/simibubi/create/foundation/blockEntity/SmartBlockEntity;)V")
    private void wsCreate$settings(ServerPlayer player, SmartBlockEntity block, Operation<Void> original) {
        var edit = CreateEvents.begin(() -> PlayerEdits.configure(player, block));
        original.call(player, block);
        CreateEvents.finish(edit);
    }
}
