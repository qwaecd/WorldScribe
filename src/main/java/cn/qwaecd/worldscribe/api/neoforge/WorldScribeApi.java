package cn.qwaecd.worldscribe.api.neoforge;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Server thread entry points. Never retain live Minecraft objects in a queued event. */
public final class WorldScribeApi {
    private WorldScribeApi() {}

    public record Change(BlockPos position, BlockState before, BlockState after) {
        public Change {
            position = position.immutable();
        }
    }

    public static Position position(ServerLevel level, BlockPos pos) {
        return Position.world(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    /** One confirmed vanilla action; multiple cells share one key and one acceptance decision. */
    public static void recordBlocks(ServerPlayer player, ServerLevel level, boolean placement, List<Change> changes) {
        var server = level.getServer();
        if (!server.isSameThread() || player instanceof FakePlayer || player.serverLevel() != level) return;
        var service = ServerAudits.current(server);
        if (service == null || changes.isEmpty()) return;

        Draft draft = Draft.at(UUID.randomUUID().toString(), Instant.now())
                .sourceMod("minecraft")
                .executor(Ref.player(player.getUUID().toString()), Evidence.DIRECT);
        for (Change change : changes) {
            var target = placement ? change.after() : change.before();
            String model = BuiltInRegistries.BLOCK.getKey(target.getBlock()).toString();
            draft.add(Fact.block(position(level, change.position()), model,
                    BlockStateParser.serialize(change.before()), BlockStateParser.serialize(change.after())));
        }
        service.submit(placement, draft);
    }

    /** Only direct players and the server console are eligible. Recheck the live player, not just
     * the command stack's original permission snapshot, immediately before displaying a page. */
    public static boolean mayRead(CommandSourceStack source) {
        var server = source.getServer();
        var current = ServerAudits.current(server);
        int level = current == null ? 4 : current.permissionLevel();
        if (!source.hasPermission(level)) return false;
        if (source.source == server) return true;
        return source.source instanceof ServerPlayer player && source.getPlayer() == player
                && !(player instanceof FakePlayer) && !player.hasDisconnected()
                && server.getPlayerList().getPlayer(player.getUUID()) == player
                && server.getProfilePermissions(player.getGameProfile()) >= level;
    }

    public record History(String scope, Object token, AuditReader reader) {
        public boolean stillAuthorized(CommandSourceStack source) {
            var service = ServerAudits.current(source.getServer());
            return service != null && service.token() == token && mayRead(source);
        }
    }

    public static History history(CommandSourceStack source) {
        if (!mayRead(source)) throw new SecurityException("Audit history access denied");
        var service = ServerAudits.current(source.getServer());
        if (service == null) throw new IllegalStateException("Audit service unavailable");
        return new History(service.session().scope(), service.token(), service.session().readerFor(Access.full()));
    }

    public static String status(CommandSourceStack source) {
        if (!mayRead(source)) throw new SecurityException("Audit status access denied");
        return ServerAudits.status(source.getServer());
    }
}
