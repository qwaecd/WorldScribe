package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import java.util.function.Supplier;

public final class ShipActions {
    private record Request(UUID actor, BlockPos assembler) {}
    private static final ThreadLocal<Request> REQUEST = new ThreadLocal<>();

    private ShipActions() {}

    public static UUID issuer() {
        var request = REQUEST.get();
        return request == null ? null : request.actor;
    }

    public static void as(UUID id, Runnable operation) {
        as(id, null, operation);
    }

    public static void as(UUID id, BlockPos assembler, Runnable operation) {
        var previous = REQUEST.get();
        REQUEST.set(new Request(id, assembler));
        try {
            operation.run();
        } finally {
            if (previous == null) REQUEST.remove();
            else REQUEST.set(previous);
        }
    }

    private record Origin(BlockLocation location, BlockPos pos, BlockState state, AirAudit.Running running) {
        static Origin capture(ServerLevel level, BlockPos pos) {
            var running = AirAudit.current(level);
            if (running == null || !level.isLoaded(pos)) return null;
            var state = level.getBlockState(pos);
            if (state.isAir()) return null;
            return new Origin(WorldScribeApi.capture(level, pos), pos.immutable(), state, running);
        }

        void confirm(ServerLevel level, BlockPos destination, UUID expectedShip) {
            if (!level.isLoaded(destination) || !level.getBlockState(destination).is(state.getBlock())
                    || !level.isLoaded(pos) || !level.getBlockState(pos).isAir()) return;
            var end = WorldScribeApi.capture(level, destination);
            if (expectedShip != null && !end.primary().instance().equals(expectedShip.toString())) return;
            var kind = ShipChange.transition(location.primary(), end.primary(), expectedShip != null);
            if (kind != null) running.submit(kind, kind.moved(location, end, issuer()));
        }
    }

    public static ServerSubLevel assemble(ServerLevel level, BlockPos anchor, Iterable<BlockPos> blocks,
                                          Supplier<ServerSubLevel> original) {
        var source = AirAudit.read(() -> {
            if (AirAudit.current(level) == null) return null;
            // Simulated passes a set in arbitrary order. Prefer the actual assembler if moved.
            var request = REQUEST.get();
            if (request != null && request.assembler != null && blocks instanceof Collection<?> entries
                    && entries.contains(request.assembler)) return Origin.capture(level, request.assembler);
            // /sable assemble area can start at an air block. Check one actual moved block.
            for (var pos : blocks) {
                var captured = Origin.capture(level, pos);
                if (captured != null) return captured;
            }
            return null;
        });
        var ship = original.get();
        if (source != null && ship != null) AirAudit.guard(() -> {
            if (ship.isRemoved() || ship.getLevel() != level || ship.getMassTracker().isInvalid()
                    || !(ship.getSelfMassTracker().getMass() > 0)) return;
            var target = ship.getPlot().getCenterBlock().offset(source.pos.subtract(anchor));
            source.confirm(level, target, ship.getUniqueId());
        });
        return ship;
    }

    public static void disassemble(Level level, SubLevel ship, BlockPos source, BlockPos destination,
                                   Runnable original) {
        var before = AirAudit.read(() -> {
            if (!(level instanceof ServerLevel server) || ship == null || ship.isRemoved()) return null;
            var from = Origin.capture(server, source);
            if (from == null || !from.location.primary().instance().equals(ship.getUniqueId().toString())) return null;
            return from;
        });
        original.run();
        if (before != null) AirAudit.guard(() -> before.confirm((ServerLevel) level, destination, null));
    }

    public static <T> T impact(ServerLevel level, BlockPos pos, BlockPos other, Supplier<T> original) {
        var before = AirAudit.read(() -> Origin.capture(level, pos));
        var collider = before == null || other == null ? null : AirAudit.read(() -> WorldScribeApi.position(level, other));
        var result = original.get();
        if (before != null) AirAudit.guard(() -> {
            if (!level.isLoaded(pos)) return;
            var after = level.getBlockState(pos);
            // Bell and beehive callbacks may change state without destroying a block.
            if (after.is(before.state.getBlock())) return;
            String block = BuiltInRegistries.BLOCK.getKey(before.state.getBlock()).toString();
            var draft = Draft.at(UUID.randomUUID().toString(), Instant.now()).sourceMod("sable")
                    .add(Fact.block(before.location.primary(), block, BlockStateParser.serialize(before.state),
                            BlockStateParser.serialize(after)).withWorldSample(before.location.worldSample()));
            if (collider != null && !collider.isWorld()) {
                draft.role(new Role("collider", new Ref("ship", collider.instance(), null, collider),
                        Evidence.DIRECT, null));
            }
            before.running.submit(ShipChange.IMPACT, draft);
        });
        return result;
    }
}
