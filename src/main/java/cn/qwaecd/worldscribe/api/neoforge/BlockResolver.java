package cn.qwaecd.worldscribe.api.neoforge;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.function.Supplier;

/**
 * Runs on the server thread for both captures and live lookups. Never load a chunk to guess
 * ownership. Return Unresolved when ownership is uncertain. The optional projection runs
 * synchronously only on sampled writes and is never kept in the event.
 */
@FunctionalInterface
public interface BlockResolver {
    Result resolve(ServerLevel level, BlockPos input);

    sealed interface Result permits NotApplicable, Unresolved, Local {}
    enum NotApplicable implements Result { INSTANCE }
    record Unresolved(String reason) implements Result {}
    record Local(String instance, BlockPos cell, Supplier<BlockPos> projection) implements Result {}
}
