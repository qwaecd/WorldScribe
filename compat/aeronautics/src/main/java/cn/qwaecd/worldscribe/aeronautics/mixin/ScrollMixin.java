package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.FlightSettings;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;
import dev.eriksonn.aeronautics.content.blocks.hot_air.hot_air_burner.HotAirBurnerValueBehaviour;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = {HotAirBurnerValueBehaviour.class, ScrollValueBehaviour.class}, remap = false)
abstract class ScrollMixin {
    @WrapMethod(method = "setValueSettings", require = 1, allow = 1)
    private void wsAir$scroll(Player player, ValueSettings setting, boolean ctrl, Operation<Void> original) {
        FlightSettings.scroll((ScrollValueBehaviour) (Object) this, player, () -> original.call(player, setting, ctrl));
    }
}
