package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.Ref;
import cn.qwaecd.worldscribe.create.CreateEvents.Action;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.kinetics.base.BlockBreakingKineticBlockEntity;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static cn.qwaecd.worldscribe.create.CreateEvents.*;

/** A DeployerFakePlayer may share a real player's UUID. Only the acting machine is known here. */
public final class Machines {
    private Machines() {}

    public static Runnable fixedBreaker(BlockBreakingKineticBlockEntity machine, BlockPos target) {
        if (!(machine.getLevel() instanceof ServerLevel level) || !active(level) || machine.isRemoved()) return null;
        return change(level, machine.getBlockPos(), model(machine.getBlockState()), target, Action.DRILL);
    }

    public static Runnable mobileBreaker(MovementContext context, BlockPos target) {
        if (!(context.world instanceof ServerLevel level) || !active(level)
                || context.contraption.entity == null) return null;
        // Create adds the tool's active-area offset to context.position. The executor
        // belongs at the transformed block centre, not the cell being destroyed.
        Vec3 center = context.contraption.entity.toGlobalVector(Vec3.atCenterOf(context.localPos), 1);
        return change(level, BlockPos.containing(center), model(context.state), target, Action.DRILL);
    }

    public static Runnable deploy(ServerLevel level, BlockPos origin, BlockPos target) {
        if (!active(level)) return null;
        return change(level, origin, "create:deployer", target, Action.DEPLOY);
    }

    private static Runnable change(ServerLevel level, BlockPos origin, String machine, BlockPos target, Action action) {
        if (target == null || !level.isLoaded(target)) return null;
        var cell = target.immutable();
        var before = level.getBlockState(cell);
        if (action == Action.DRILL && before.isAir()) return null;
        var location = capture(level, cell);
        var actor = new Ref("machine", null, machine, capture(level, origin).primary());
        return () -> {
            if (!level.isLoaded(cell)) return;
            var after = level.getBlockState(cell);
            if (before.equals(after) || (action == Action.DRILL && before.is(after.getBlock()))) return;
            var model = model(before.isAir() ? after : before);
            submit(level, action, actor, List.of(Changes.block(location, model,
                    BlockStateParser.serialize(before), BlockStateParser.serialize(after))));
        };
    }
}
