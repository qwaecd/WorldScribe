package cn.qwaecd.worldscribe.api.neoforge;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Server thread entry points. Never retain live Minecraft objects in a queued event. */
public final class WorldScribeApi {
    private WorldScribeApi() {}

    public record Change(BlockPos position, BlockState before, BlockState after) {
        public Change {
            position = position.immutable();
        }
    }
}
