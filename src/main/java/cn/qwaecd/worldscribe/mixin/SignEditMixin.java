package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.BlockEdits;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import java.util.List;

@Mixin(SignBlockEntity.class)
abstract class SignEditMixin {
    @WrapMethod(method = "updateSignText")
    private void worldscribe$sign(Player player, boolean front, List<FilteredText> lines, Operation<Void> original) {
        var edit = player instanceof ServerPlayer sp ? BlockEdits.start((SignBlockEntity) (Object) this, sp, true) : null;
        original.call(player, front, lines);
        if (edit != null) edit.finish();
    }
}
