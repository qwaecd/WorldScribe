package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.BlockEdits;
import cn.qwaecd.worldscribe.capture.WorldChanges;
import cn.qwaecd.worldscribe.command.Inspection;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ServerPlayerGameMode.class)
abstract class InteractionMixin {
    @WrapMethod(method = "useItemOn")
    private InteractionResult worldscribe$interact(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                                   BlockHitResult hit, Operation<InteractionResult> original) {
        if (Inspection.right(player, hand, hit.getBlockPos(), hit.getDirection())) return InteractionResult.FAIL;
        try (var scope = WorldChanges.use(player, level, stack, hit)) {
            var edit = scope == null ? null : BlockEdits.at(player, hit.getBlockPos(), false);
            var result = original.call(player, level, stack, hand, hit);
            if (scope != null) scope.finish(result.consumesAction());
            if (edit != null && result.consumesAction()) edit.finish();
            return result;
        }
    }

    @WrapMethod(method = "useItem")
    private InteractionResult worldscribe$use(ServerPlayer player, Level level, ItemStack stack, InteractionHand hand,
                                             Operation<InteractionResult> original) {
        if (Inspection.right(player, hand, null, null)) return InteractionResult.FAIL;
        try (var scope = WorldChanges.use(player, level, stack, null)) {
            var result = original.call(player, level, stack, hand);
            if (scope != null) scope.finish(result.consumesAction());
            return result;
        }
    }
}
