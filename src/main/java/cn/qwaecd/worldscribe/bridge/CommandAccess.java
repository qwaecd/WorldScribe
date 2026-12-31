package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.Query;
import cn.qwaecd.worldscribe.api.TypeDef;
import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import cn.qwaecd.worldscribe.command.AuditCommands;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Per-server command state and non-sensitive display data. History still requires WorldScribeApi.history. */
public interface CommandAccess {
    static CommandAccess current(MinecraftServer server) {
        return ServerAudits.current(server);
    }

    record Summary(boolean accepting, boolean faulted, int pendingEvents, long pendingBytes,
                   long oldestMillis, long committed, long rejected, long failed, long unknown, long conflicts,
                   int bufferedBatches, int bufferedClicks) {}

    AuditCommands commands();
    List<TypeDef> types();
    Set<String> schemes();
    Summary summary();
    CompletableFuture<Void> beforeQuery(Query query);
}
