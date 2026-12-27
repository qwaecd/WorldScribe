package cn.qwaecd.worldscribe.create.mixin;

import cn.qwaecd.worldscribe.create.CreateEvents;
import cn.qwaecd.worldscribe.create.Structures;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.Contraption;
import com.simibubi.create.content.contraptions.StructureTransform;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = Contraption.class, remap = false)
abstract class ContraptionMixin {
    // Transient and per instance. Loading a contraption from disk never marks a new assembly.
    @Unique private BlockPos wsCreate$removedAt;

    @Inject(method = "removeBlocksFromWorld", at = @At("RETURN"))
    private void wsCreate$removed(Level level, BlockPos offset, CallbackInfo ci) {
        var moving = (Contraption) (Object) this;
        if (level instanceof ServerLevel && moving.anchor != null)
            wsCreate$removedAt = moving.anchor.offset(offset).immutable();
    }

    @Inject(method = "onEntityInitialize", at = @At("RETURN"))
    private void wsCreate$assembled(Level level, AbstractContraptionEntity entity, CallbackInfo ci) {
        var anchor = wsCreate$removedAt;
        wsCreate$removedAt = null;
        if (anchor != null && level instanceof ServerLevel server)
            CreateEvents.finish(() -> Structures.contraption(server, (Contraption) (Object) this, anchor, true));
    }

    @WrapMethod(method = "addBlocksToWorld")
    private void wsCreate$disassembled(Level level, StructureTransform transform, Operation<Void> original) {
        var moving = (Contraption) (Object) this;
        boolean active = !moving.disassembled;
        original.call(level, transform);
        if (active && moving.disassembled && level instanceof ServerLevel server)
            CreateEvents.finish(() -> Structures.contraption(server, moving, transform.apply(BlockPos.ZERO), false));
    }
}
