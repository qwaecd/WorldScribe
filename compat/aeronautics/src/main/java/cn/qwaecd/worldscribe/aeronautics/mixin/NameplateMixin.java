package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.ShipControls;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.simulated_team.simulated.content.blocks.nameplate.NameplateBlockEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = NameplateBlockEntity.class, remap = false)
abstract class NameplateMixin {
    @WrapMethod(method = "setName")
    private void wsAir$rename(String name, boolean update, Player actor, Operation<Void> original) {
        ShipControls.rename((NameplateBlockEntity) (Object) this, actor, () -> original.call(name, update, actor));
    }
}
