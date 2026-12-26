package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateAudit;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.kinetics.motor.KineticScrollValueBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = KineticScrollValueBehaviour.class, remap = false)
abstract class KineticScrollValueBehaviourMixin {
    // Both the settings board and non-simulated clipboard pastes enter this method.
    @WrapMethod(method = "setValueSettings(Lnet/minecraft/world/entity/player/Player;"
            + "Lcom/simibubi/create/foundation/blockEntity/behaviour/ValueSettingsBehaviour$ValueSettings;Z)V",
            remap = false, require = 1, allow = 1)
    private void wsCreate$observeSpeed(Player player, ValueSettings settings, boolean ctrl, Operation<Void> original) {
        CreateAudit.observe((KineticScrollValueBehaviour) (Object) this, player,
                () -> original.call(player, settings, ctrl));
    }
}
