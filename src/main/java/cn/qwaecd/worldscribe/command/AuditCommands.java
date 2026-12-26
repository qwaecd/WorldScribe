package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Map;
import java.util.WeakHashMap;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Per-dispatcher browsing state. Only access the command source and this map on the game thread. */
public final class AuditCommands {
    private enum Point { LIVE, INCIDENT, LOCAL }
    private record Browse(Query next) {}
    private final Map<CommandSource, Browse> pages = new WeakHashMap<>();

    public static void register(RegisterCommandsEvent event) {
        var commands = new AuditCommands();
        LiteralArgumentBuilder<CommandSourceStack> root = literal("worldscribe")
                .requires(WorldScribeApi::mayRead)
                .executes(c -> tell(c.getSource(), "/worldscribe at|incident <x y z> [筛选] | local <方案> <实例> <x y z> [筛选] | recent [筛选] | next | show <来源> <事件ID> | status"))
                .then(literal("status").executes(c -> tell(c.getSource(), WorldScribeApi.status(c.getSource()))))
                .then(literal("next").executes(c -> commands.next(c.getSource())))
                .then(literal("recent")
                        .executes(c -> commands.search(c, Query.all(), ""))
                        .then(argument("filters", StringArgumentType.greedyString())
                                .executes(c -> commands.search(c, Query.all(), string(c, "filters")))))
                .then(literal("at").then(commands.point(Point.LIVE)))
                .then(literal("incident").then(commands.point(Point.INCIDENT)))
                .then(literal("local").then(argument("scheme", ResourceLocationArgument.id())
                        .then(argument("instance", StringArgumentType.string()).then(commands.point(Point.LOCAL)))))
                .then(literal("show").then(argument("producer", StringArgumentType.word())
                        .then(argument("id", StringArgumentType.greedyString())
                                .executes(c -> commands.show(c.getSource(), string(c, "producer"), string(c, "id"))))));
        event.getDispatcher().register(root);
    }

    private static String string(CommandContext<CommandSourceStack> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    private RequiredArgumentBuilder<CommandSourceStack, Coordinates> point(Point mode) {
        return argument("pos", BlockPosArgument.blockPos())
                .executes(c -> at(c, mode, ""))
                .then(argument("filters", StringArgumentType.greedyString())
                        .executes(c -> at(c, mode, string(c, "filters"))));
    }

    private int at(CommandContext<CommandSourceStack> c, Point mode, String filters) {
        // The dedicated console can enqueue a command before the overworld exists. A missing
        // level must not turn an exact point lookup into an unrestricted recent-events query.
        var level = c.getSource().getLevel();
        if (level == null) return fail(c.getSource(), "该命令缺少维度信息，请在世界加载后重新查点");
        var pos = BlockPosArgument.getBlockPos(c, "pos");
        try {
            Query query = switch (mode) {
                case LIVE -> Query.at(WorldScribeApi.position(level, pos));
                case INCIDENT -> {
                    tell(c.getSource(), "事发地仅含地面记录与当时已采样的局部目标");
                    yield Query.incidentAt(WorldScribeApi.world(level, pos));
                }
                case LOCAL -> Query.at(new Position(level.dimension().location().toString(),
                        ResourceLocationArgument.getId(c, "scheme").toString(), string(c, "instance"),
                        pos.getX(), pos.getY(), pos.getZ()));
            };
            return search(c, query, filters);
        } catch (BlockLocation.Unresolved ex) {
            return fail(c.getSource(), "无法定位该格位，请检查审计服务和空间解析器 " + ex.getMessage());
        }
    }

    private int search(CommandContext<CommandSourceStack> context, Query initial, String filters) {
        var source = context.getSource();
        try {
            Query query = Filters.apply(initial, filters, name -> {
                var player = source.getServer().getPlayerList().getPlayerByName(name);
                return player == null ? null : player.getUUID();
            });
            return submit(source, query, null, null);
        } catch (IllegalArgumentException ex) {
            return fail(source, ex.getMessage());
        }
    }

    private int show(CommandSourceStack source, String producer, String id) {
        return submit(source, null, producer, id);
    }

    private int next(CommandSourceStack source) {
        Browse state = pages.get(source.source);
        if (state == null || state.next() == null) return fail(source, "没有可用的下一页");
        return submit(source, state.next(), null, null);
    }

    private int submit(CommandSourceStack source, Query query, String producer, String id) {
        WorldScribeApi.History history;
        try {
            history = WorldScribeApi.history(source);
        } catch (SecurityException | IllegalStateException unavailable) {
            return fail(source, "审计服务不可用或无查询权限");
        }
        boolean detail = id != null;
        Query request = detail
                ? Query.all().key(new EventKey(history.scope(), producer, id)).limit(1)
                : query;
        // A fresh request invalidates a late result from an older one for this recipient.
        var pending = new Browse(null);
        if (!detail) pages.put(source.source, pending);
        history.reader().find(request).whenCompleteAsync((result, error) -> {
            if (!history.stillAuthorized(source)) return;
            if (!detail && pages.get(source.source) != pending) return;
            if (error != null) {
                LogUtils.getLogger().debug("Audit lookup failed", error);
                fail(source, "查询失败，请检查访问范围和服务状态");
                return;
            }
            if (result.events().isEmpty()) tell(source, "没有匹配的记录");
            for (var view : result.events()) {
                for (String line : HistoryText.render(view, detail)) tell(source, line);
            }
            if (!detail && result.next() != null) {
                pages.put(source.source, new Browse(request.after(result.next())));
                tell(source, "下一页 /worldscribe next");
            }
        }, source.getServer());
        return 1;
    }

    private static int tell(CommandSourceStack s, String message) {
        s.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private static int fail(CommandSourceStack s, String message) {
        s.sendFailure(Component.literal(message));
        return 0;
    }
}
