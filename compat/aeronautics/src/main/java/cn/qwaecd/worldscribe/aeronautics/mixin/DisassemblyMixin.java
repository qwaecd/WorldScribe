package cn.qwaecd.worldscribe.aeronautics.mixin;

import cn.qwaecd.worldscribe.aeronautics.ShipActions;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.util.SimAssemblyHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = SimAssemblyHelper.class, remap = false)
abstract class DisassemblyMixin {
    @WrapMethod(method = "disassembleSubLevel")
    private static void wsAir$disassembly(Level level, SubLevel ship, BlockPos anchor, BlockPos goal,
                                         Rotation rotation, boolean sound, Operation<Void> original) {
        ShipActions.disassemble(level, ship, anchor, goal,
                () -> original.call(level, ship, anchor, goal, rotation, sound));
    }
}
