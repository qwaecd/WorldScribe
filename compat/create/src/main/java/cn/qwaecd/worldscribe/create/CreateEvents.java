package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.AuditAddon;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;
import org.slf4j.Logger;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** One writer set per live server. Only immutable audit values pass to the background writer. */
public final class CreateEvents {
    private static final Logger LOG = LogUtils.getLogger();
    private static final AtomicLong FAILURES = new AtomicLong();
    private static final Map<MinecraftServer, Map<Action, AuditWriter>> SERVERS = new ConcurrentHashMap<>();

    enum Action {
        BREAK("worldscribe:block_break", "破坏"),
        WRENCH("ws_create:wrench", "扳手调整"),
        CONFIGURE("ws_create:configure", "机械设置"),
        GLUE("ws_create:glue", "超级胶粘贴"),
        UNGLUE("ws_create:unglue", "超级胶移除"),
        ASSEMBLE("ws_create:assemble", "移动结构组装"),
        DISASSEMBLE("ws_create:disassemble", "移动结构拆卸"),
        DEPLOY("ws_create:deployer", "机械手作业"),
        DRILL("ws_create:machine_break", "机械破坏"),
        TRAIN_ASSEMBLE("ws_create:train_assemble", "列车组装"),
        TRAIN_DISASSEMBLE("ws_create:train_disassemble", "列车拆卸"),
        TRAIN_EDIT("ws_create:train_edit", "列车设置"),
        STATION_EDIT("ws_create:station_edit", "车站设置");

        final String key;
        final String label;
        Action(String key, String label) {
            this.key = key;
            this.label = label;
        }
    }

    private CreateEvents() {}

    static void install(AuditAddon addon) {
        var types = new EnumMap<Action, TypeRef>(Action.class);
        for (var action : Action.values()) {
            var tags = switch (action) {
                case CONFIGURE, WRENCH, STATION_EDIT -> List.of("worldscribe:block_setting");
                default -> List.<String>of();
            };
            types.put(action, action == Action.BREAK ? addon.use(action.key, 1)
                    : addon.define(new TypeDef(action.key, 1, action.label, tags, null)));
        }
        addon.onReady(session -> {
            var writers = new EnumMap<Action, AuditWriter>(Action.class);
            types.forEach((action, type) -> writers.put(action, session.audit().bind(type)));
            SERVERS.put(session.server(), writers);
        });
        addon.onClosing(session -> SERVERS.remove(session.server()));
    }

    static boolean active(ServerLevel level) {
        return level.getServer().isSameThread() && SERVERS.containsKey(level.getServer())
                && !level.restoringBlockSnapshots;
    }

    public static boolean online(Player player, ServerLevel level) {
        return player instanceof ServerPlayer human && !(human instanceof FakePlayer) && active(level)
                && !human.isSpectator() && human.serverLevel() == level && !human.hasDisconnected()
                && level.getServer().getPlayerList().getPlayer(human.getUUID()) == human;
    }

    static void submit(ServerLevel level, Action action, Ref actor, List<Fact> changes) {
        if (changes.isEmpty() || !active(level)) return;
        var writers = SERVERS.get(level.getServer());
        if (writers == null) return;
        var admission = writers.get(action).trySubmit(Changes.draft(actor, changes));
        // The host counts and reports overload per producer. Avoid building a stack trace per missed drill.
        if (admission instanceof Admission.Rejected rejected && rejected.reason() != Admission.Reason.OVERLOADED)
            failure(new IllegalStateException(action.key + " rejected: " + rejected.reason()));
    }

    static void submit(ServerLevel level, Action action, Player player, List<Fact> changes) {
        if (online(player, level))
            submit(level, action, Ref.player(player.getUUID().toString()), changes);
    }

    static String model(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    static BlockLocation capture(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) throw new IllegalStateException("Unloaded Create target");
        return WorldScribeApi.capture(level, pos);
    }

    /** Guard only observation. Exceptions from the original game method always propagate. */
    public static Runnable begin(Supplier<Runnable> capture) {
        try {
            return capture.get();
        } catch (RuntimeException | LinkageError e) {
            failure(e);
            return null;
        }
    }

    public static void finish(Runnable completion) {
        if (completion == null) return;
        try {
            completion.run();
        } catch (RuntimeException | LinkageError e) {
            failure(e);
        }
    }

    private static void failure(Throwable cause) {
        if (cause instanceof BlockLocation.Unresolved) return; // Resolver already reports its own failures.
        long n = FAILURES.incrementAndGet();
        if (Long.bitCount(n) == 1) LOG.warn("Skipped Create operation ({} capture failures)", n, cause);
    }
}
