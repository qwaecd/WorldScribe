package cn.qwaecd.worldscribe.mixin;

import cn.qwaecd.worldscribe.capture.BlockEdits;
import cn.qwaecd.worldscribe.capture.CommandAudit;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.commands.data.BlockDataAccessor;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(BlockDataAccessor.class)
abstract class BlockDataMixin {
    @Shadow @Final private BlockEntity entity;

    @WrapMethod(method = "setData")
    private void worldscribe$data(CompoundTag tag, Operation<Void> original) {
        var edit = BlockEdits.start(entity, CommandAudit.current(), false);
        original.call(tag);
        if (edit != null) edit.finish();
    }
}
