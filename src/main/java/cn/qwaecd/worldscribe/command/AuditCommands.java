package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import cn.qwaecd.worldscribe.bridge.CommandAccess;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.coordinates.Coordinates;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

import static cn.qwaecd.worldscribe.command.Chat.*;
import static net.minecraft.ChatFormatting.*;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** Per running server. All browsing, name resolution and chat delivery run on the game thread. */
public final class AuditCommands {
    private enum Point { LIVE, INCIDENT, LOCAL }
    private final Map<CommandSource, Browser> browsers = new WeakHashMap<>();
    final Inspection inspection = new Inspection();

    public boolean isInspecting(ServerPlayer player) {
        return inspection.active(player);
    }

    public static void register(RegisterCommandsEvent event) {
        var root = literal("worldscribe").requires(WorldScribeApi::mayDiscover)
                .executes(c -> help(c.getSource()))
                .then(literal("status").executes(c -> status(c.getSource(), false))
                        .then(literal("full").executes(c -> status(c.getSource(), true))))
                .then(literal("inspect").executes(live((a, c) -> a.mode(c.getSource(), null)))
                        .then(literal("on").executes(live((a, c) -> a.mode(c.getSource(), true))))
                        .then(literal("off").executes(live((a, c) -> a.mode(c.getSource(), false)))))
                .then(literal("i").executes(live((a, c) -> a.mode(c.getSource(), null))))
                .then(literal("next").executes(live((a, c) -> a.next(c.getSource(), null)))
                        .then(argument("page", LongArgumentType.longArg())
                                .executes(live((a, c) -> a.next(c.getSource(), LongArgumentType.getLong(c, "page"))))))
                .then(literal("recent")
                        .executes(live((a, c) -> a.search(c.getSource(), Query.all(), "")))
                        .then(filters((a, c) -> a.search(c.getSource(), Query.all(), string(c, "filters")))))
                .then(literal("at").then(point(Point.LIVE)))
                .then(literal("incident").then(point(Point.INCIDENT)))
                .then(literal("local").then(argument("scheme", ResourceLocationArgument.id())
                        .suggests((c, b) -> {
                            var service = CommandAccess.current(c.getSource().getServer());
                            if (service != null && WorldScribeApi.mayRead(c.getSource())) {
                                service.schemes().stream().filter(s -> s.startsWith(b.getRemaining()))
                                        .forEach(b::suggest);
                            }
                            return b.buildFuture();
                        })
                        .then(argument("instance", StringArgumentType.string()).then(point(Point.LOCAL)))))
                .then(literal("show").then(argument("producer", StringArgumentType.word())
                        .then(argument("id", StringArgumentType.greedyString())
                                .executes(live((a, c) -> a.show(c.getSource(), string(c, "producer"), string(c, "id")))))))
                .then(literal("detail").then(argument("row", LongArgumentType.longArg())
                        .executes(live((a, c) -> a.detail(c, 1)))
                        .then(argument("part", IntegerArgumentType.integer(1))
                                .executes(live((a, c) -> a.detail(c, IntegerArgumentType.getInteger(c, "part")))))));
        var dispatcher = event.getDispatcher();
        var target = dispatcher.register(root);
        if (dispatcher.getRoot().getChild("ws") == null) {
            dispatcher.register(literal("ws").requires(WorldScribeApi::mayDiscover)
                    .executes(target.getCommand()).redirect(target));
        }
    }

    private interface Handler {
        int execute(AuditCommands commands, CommandContext<CommandSourceStack> context)
                throws com.mojang.brigadier.exceptions.CommandSyntaxException;
    }

    private static Command<CommandSourceStack> live(Handler handler) {
        return c -> {
            var source = c.getSource();
            var service = CommandAccess.current(source.getServer());
            if (service == null || !WorldScribeApi.mayRead(source)) return fail(source, "审计服务不可用或无查询权限");
            return handler.execute(service.commands(), c);
        };
    }

    private static int help(CommandSourceStack source) {
        if (!WorldScribeApi.mayRead(source)) return 0;
        if (!(source.source instanceof ServerPlayer player)) {
            return tell(source, "/worldscribe at|incident <x y z> [筛选] | local <方案> <实例> <x y z> [筛选] | recent [筛选] | next | show <来源> <事件ID> | status");
        }
        var service = CommandAccess.current(source.getServer());
        Chat.help(service != null && service.commands().inspection.active(player)).forEach(line -> tell(source, line));
        return 1;
    }

    private static int status(CommandSourceStack source, boolean full) {
        if (!WorldScribeApi.mayRead(source)) return 0;
        var service = CommandAccess.current(source.getServer());
        if (full || service == null || !(source.source instanceof ServerPlayer)) {
            return tell(source, WorldScribeApi.status(source));
        }
        Chat.status(service.summary()).forEach(line -> tell(source, line));
        return 1;
    }

    private int mode(CommandSourceStack source, Boolean value) {
        if (!(source.source instanceof ServerPlayer player)) return fail(source, "请在游戏内开启查点");
        boolean on = inspection.toggle(player, value);
        Chat.mode(on).forEach(line -> tell(source, line));
        return 1;
    }

    private static String string(CommandContext<CommandSourceStack> c, String name) {
        return StringArgumentType.getString(c, name);
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> filters(Handler handler) {
        return argument("filters", StringArgumentType.greedyString())
                .suggests(AuditCommands::suggest).executes(live(handler));
    }

    private static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> c, SuggestionsBuilder b) {
        var source = c.getSource();
        var service = CommandAccess.current(source.getServer());
        if (service == null || !WorldScribeApi.mayRead(source)) return b.buildFuture();
        String input = b.getRemaining();
        var token = b.createOffset(b.getStart() + input.lastIndexOf(' ') + 1);
        Filters.suggestions(input, field -> switch (field) {
            case "type" -> service.types().stream().map(TypeDef::key);
            case "tag" -> service.types().stream().flatMap(t -> t.tags().stream());
            case "player" -> source.getOnlinePlayerNames().stream();
            case "source" -> ModList.get().getMods().stream().map(m -> m.getModId());
            default -> Stream.empty();
        }).forEach(token::suggest);
        return token.buildFuture();
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Coordinates> point(Point mode) {
        return argument("pos", BlockPosArgument.blockPos())
                .executes(live((a, c) -> a.at(c, mode, "")))
                .then(filters((a, c) -> a.at(c, mode, string(c, "filters"))));
    }

    private int at(CommandContext<CommandSourceStack> c, Point mode, String filters)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var level = c.getSource().getLevel();
        if (level == null) return fail(c.getSource(), "该命令缺少维度信息，请在世界加载后重新查点");
        var pos = BlockPosArgument.getBlockPos(c, "pos");
        try {
            Query query = switch (mode) {
                case LIVE -> Query.at(WorldScribeApi.position(level, pos));
                case INCIDENT -> Query.incidentAt(WorldScribeApi.world(level, pos));
                case LOCAL -> Query.at(new Position(level.dimension().location().toString(),
                        ResourceLocationArgument.getId(c, "scheme").toString(), string(c, "instance"),
                        pos.getX(), pos.getY(), pos.getZ()));
            };
            return search(c.getSource(), query, filters);
        } catch (BlockLocation.Unresolved ex) {
            return fail(c.getSource(), "无法定位该格位，请检查审计服务和空间解析器 " + ex.getMessage());
        }
    }

    private int search(CommandSourceStack source, Query initial, String filters) {
        try {
            Query query = Filters.apply(initial, filters, name -> {
                var player = source.getServer().getPlayerList().getPlayerByName(name);
                return player == null ? null : player.getUUID();
            });
            return submit(source, query, 1, 0);
        } catch (IllegalArgumentException ex) {
            return fail(source, ex.getMessage());
        }
    }

    void inspect(CommandSourceStack source, Query query) {
        submit(source, query, 1, 0);
    }

    private Browser browser(CommandSourceStack source) {
        return browsers.computeIfAbsent(source.source, unused -> new Browser());
    }

    private int show(CommandSourceStack source, String producer, String id) {
        var key = new EventKey(WorldScribeApi.history(source).scope(), producer, id);
        return submit(source, Query.all().key(key).limit(1), 1, browser(source).link(key));
    }

    private int detail(CommandContext<CommandSourceStack> c, int part) {
        long link = LongArgumentType.getLong(c, "row");
        var key = browser(c.getSource()).key(link);
        if (key == null) return fail(c.getSource(), "这条记录的链接已过期，请重新查询");
        return submit(c.getSource(), Query.all().key(key).limit(1), part, link);
    }

    private int next(CommandSourceStack source, Long page) {
        var browser = browser(source);
        if (page != null && browser.request != page) return fail(source, "这是之前的查询，请使用最新一页的按钮");
        if (browser.next == null) return fail(source, "没有可用的下一页");
        return submit(source, browser.next, browser.number + 1, 0);
    }

    private int submit(CommandSourceStack source, Query request, int number, long link) {
        WorldScribeApi.History history;
        try {
            history = WorldScribeApi.history(source);
        } catch (SecurityException | IllegalStateException unavailable) {
            return fail(source, "审计服务不可用或无查询权限");
        }
        var browser = browser(source);
        boolean detail = request.key() != null;
        long serial = detail ? browser.request : browser.start(number);
        var service = CommandAccess.current(source.getServer());
        if (service == null) return fail(source, "审计服务不可用");
        service.beforeQuery(request).thenCompose(ignored -> history.reader().find(request)).whenCompleteAsync((result, error) -> {
            if (!history.stillAuthorized(source) || browser.request != serial) return;
            if (error != null) {
                LogUtils.getLogger().debug("Audit lookup failed", error);
                fail(source, "查询失败，请检查访问范围和服务状态");
                return;
            }
            if (!detail && result.next() != null) browser.next = request.after(result.next());
            if (!(source.source instanceof ServerPlayer player)) {
                if (request.incident()) tell(source, "事发地仅含地面记录与当时已采样的局部目标");
                if (result.events().isEmpty()) tell(source, "没有匹配的记录");
                for (var view : result.events()) HistoryText.render(view, detail).forEach(line -> tell(source, line));
                if (!detail && browser.next != null) tell(source, "下一页 /worldscribe next");
                return;
            }
            var chat = HistoryChat.current(player);
            if (detail) {
                if (result.events().isEmpty()) tell(source, "没有匹配的记录");
                else chat.details(result.events().getFirst(), link, number).forEach(line -> tell(source, line));
                return;
            }
            var header = title(Inspection.title(request));
            if (request.position() != null) header.append("   ").append(chat.point(request));
            if (inspection.active(player)) header.append("   ").append(exit());
            tell(source, header);
            if (request.incident()) tell(source, text("仅含地面记录与当时已采样的局部目标", GRAY));
            if (result.events().isEmpty()) tell(source, text("  没有匹配的记录", GRAY));
            for (var view : result.events()) tell(source, chat.row(view, browser.link(view.event().key())).render());
            if (browser.next != null) {
                tell(source, text("第 " + number + " 页   ", GRAY)
                        .append(button("下一页", "next " + serial, "继续这次查询")));
            }
        }, source.getServer());
        return 1;
    }

    private static int tell(CommandSourceStack s, String message) {
        return tell(s, Component.literal(message));
    }

    private static int tell(CommandSourceStack s, Component message) {
        s.sendSuccess(() -> message, false);
        return 1;
    }

    private static int fail(CommandSourceStack s, String message) {
        s.sendFailure(Component.literal(message));
        return 0;
    }
}
