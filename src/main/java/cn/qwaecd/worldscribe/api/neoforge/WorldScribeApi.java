package cn.qwaecd.worldscribe.api.neoforge;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import cn.qwaecd.worldscribe.bridge.Addons;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.List;

/** Server thread entry points. Never retain live Minecraft objects in a queued event. */
public final class WorldScribeApi {
    private WorldScribeApi() {}

    public static AuditAddon attach(IEventBus modBus, ModContainer self) {
        return Addons.attach(modBus, self);
    }

    public record Change(BlockPos position, BlockState before, BlockState after, BlockLocation location) {
        public Change {
            position = position.immutable();
        }

        public Change(BlockPos position, BlockState before, BlockState after) {
            this(position, before, after, null);
        }
    }

    /** Live point lookup. Never computes a historical sample. */
    public static Position position(ServerLevel level, BlockPos pos) {
        return service(level).locations().lookup(level, pos);
    }

    /** Capture before removal, or at the moment a setting is applied. */
    public static BlockLocation capture(ServerLevel level, BlockPos pos) {
        return service(level).locations().capture(level, pos);
    }

    private static ServerAudits.Running service(ServerLevel level) {
        var server = level.getServer();
        var service = ServerAudits.current(server);
        if (!server.isSameThread() || service == null) throw new BlockLocation.Unresolved("service unavailable");
        return service;
    }

    public static Position world(ServerLevel level, BlockPos pos) {
        return Position.world(level.dimension().location().toString(), pos.getX(), pos.getY(), pos.getZ());
    }

    public static boolean capturing(ServerLevel level, boolean placement) {
        var service = ServerAudits.current(level.getServer());
        return service != null && service.enabled(placement);
    }

    /** Server-thread hook for addons that receive custom block actions outside vanilla useItemOn.
     * A true result means the action should be intercepted before mutation. It grants no read access. */
    public static boolean isInspecting(ServerPlayer player) {
        if (player == null) return false;
        var server = player.serverLevel().getServer();
        var service = ServerAudits.current(server);
        return server.isSameThread() && service != null && service.commands().isInspecting(player);
    }

    /** One confirmed vanilla action; multiple cells share one key and one acceptance decision. */
    public static void recordBlocks(ServerPlayer player, ServerLevel level, boolean placement, List<Change> changes) {
        var server = level.getServer();
        if (!server.isSameThread() || player instanceof FakePlayer || player.serverLevel() != level) return;
        var service = ServerAudits.current(server);
        if (service == null || !service.enabled(placement) || changes.isEmpty()) return;

        Draft draft = Draft.now()
                .sourceMod("minecraft")
                .executor(Ref.player(player.getUUID().toString()), Evidence.DIRECT);
        for (Change change : changes) {
            var target = placement ? change.after() : change.before();
            String model = BuiltInRegistries.BLOCK.getKey(target.getBlock()).toString();
            var location = change.location() != null ? change.location() : capture(level, change.position());
            draft.add(Fact.block(location.primary(), model, BlockStateParser.serialize(change.before()),
                    BlockStateParser.serialize(change.after())).withWorldSample(location.worldSample()));
        }
        service.submit(placement, draft);
    }

    /** The login and respawn command trees are sent before insertion into playersByUUID.
     * This predicate only controls command discovery. Never use it to authorize a read. */
    public static boolean mayDiscover(CommandSourceStack source) {
        var server = source.getServer();
        var current = ServerAudits.current(server);
        int level = current == null ? 4 : current.permissionLevel();
        if (!source.hasPermission(level)) return false;
        if (source.source == server) return true;
        return source.source instanceof ServerPlayer player && source.getPlayer() == player
                && !(player instanceof FakePlayer) && !player.hasDisconnected()
                && server.getProfilePermissions(player.getGameProfile()) >= level;
    }

    /** Require the exact live connection both when submitting and when delivering history. */
    public static boolean mayRead(CommandSourceStack source) {
        return mayDiscover(source) && (source.source == source.getServer()
                || source.source instanceof ServerPlayer player
                && source.getServer().getPlayerList().getPlayer(player.getUUID()) == player);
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
