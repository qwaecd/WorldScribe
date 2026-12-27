package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.ShipActions;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = SubLevelAssemblyHelper.class, remap = false)
abstract class AssemblyMixin {
    @WrapMethod(method = "assembleBlocks")
    private static ServerSubLevel wsAir$assembly(ServerLevel level, BlockPos anchor, Iterable<BlockPos> blocks,
                                                BoundingBox3ic bounds, Operation<ServerSubLevel> original) {
        return ShipActions.assemble(level, anchor, blocks, () -> original.call(level, anchor, blocks, bounds));
    }
}
