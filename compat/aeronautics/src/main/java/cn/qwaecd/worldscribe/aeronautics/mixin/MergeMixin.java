package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.MergeRequest;
import cn.qwaecd.worldscribe.aeronautics.ShipActions;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.simulated_team.simulated.content.blocks.merging_glue.MergingGlueBlockEntity;
import net.minecraft.world.level.block.Rotation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

import java.util.UUID;

@Mixin(value = MergingGlueBlockEntity.class, remap = false)
abstract class MergeMixin implements MergeRequest {
    @Unique private UUID wsAir$initiator;

    @Override public void wsAir$mergePlayer(UUID player) {
        wsAir$initiator = player;
    }

    @WrapMethod(method = "disassembleToPartner")
    private void wsAir$merge(Rotation rotation, Operation<Void> original) {
        ShipActions.as(wsAir$initiator, () -> original.call(rotation));
    }
}
