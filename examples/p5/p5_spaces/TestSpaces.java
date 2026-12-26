package example.spaces;

import cn.qwaecd.worldscribe.api.neoforge.BlockResolver;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

/** Synthetic stable identities. Origin markers below the platform represent the current pose. */
@Mod("p5_spaces")
public final class TestSpaces {
    public TestSpaces(IEventBus bus, ModContainer self) {
        var addon = WorldScribeApi.attach(bus, self);
        addon.registerResolver("p5_spaces:grid_v1", TestSpaces::resolve);
        addon.registerResolver("p5_spaces:conflict_v1", (level, p) ->
                level.dimension() == Level.OVERWORLD && p.equals(new BlockPos(8, 64, 2))
                ? new BlockResolver.Local("other", BlockPos.ZERO, () -> p)
                : BlockResolver.NotApplicable.INSTANCE);
    }

    private static BlockResolver.Result resolve(ServerLevel level, BlockPos p) {
        if (level.dimension() != Level.OVERWORLD || p.getY() != 64) return BlockResolver.NotApplicable.INSTANCE;
        int x = p.getX(), z = p.getZ();
        if (z == 2 && x == 2) return pose(level, p, new BlockPos(1, 64, 2), false);
        if (z == 5 && x == 5) return pose(level, p, new BlockPos(5, 64, 4), true);
        if (z == 5 && (x == 8 || x == 9)) {
            return new BlockResolver.Local(x == 8 ? "beta" : "replacement", new BlockPos(1, 0, 0), () -> p);
        }
        if (z == -2 && x == 3) return new BlockResolver.Local("cargo", BlockPos.ZERO, p::east);
        if (z == 1 && x == -1) return new BlockResolver.Local("deck", BlockPos.ZERO, () -> p);
        if (z == 2 && x == 7) return new BlockResolver.Unresolved("plot not loaded");
        if (z == 2 && x == 8) return new BlockResolver.Local("overlap", BlockPos.ZERO, () -> p);
        if (z == 2 && x == 9) return new BlockResolver.Local("no_projection", BlockPos.ZERO,
                () -> { throw new IllegalStateException("pose unavailable"); });
        return BlockResolver.NotApplicable.INSTANCE;
    }

    private static BlockResolver.Result pose(ServerLevel level, BlockPos input, BlockPos origin, boolean rotated) {
        if (!level.isLoaded(origin.below())) return new BlockResolver.Unresolved("marker not loaded");
        if (!level.getBlockState(origin.below()).is(Blocks.GOLD_BLOCK)) return BlockResolver.NotApplicable.INSTANCE;
        var delta = input.subtract(origin);
        var local = rotated ? new BlockPos(delta.getZ(), delta.getY(), -delta.getX()) : delta;
        return new BlockResolver.Local("alpha", local, () -> input);
    }
}
