package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;

import static cn.qwaecd.worldscribe.command.Chat.*;
import static net.minecraft.ChatFormatting.*;

/** Render only the permission-filtered view. Server names are resolved locally, game names by the client. */
final class HistoryChat {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("yyyy/MM/dd-HH:mm:ss", Locale.ROOT);
    private static final Pattern SWITCH = Pattern.compile("(?:\\[|,)(open|powered)=(true|false)(?=,|])");
    private static final Pattern PROHIBITED = Pattern.compile("[\\p{Cntrl}§]");
    private static final int DETAILS = 5;
    private final long now;
    private final ZoneId zone;
    private final Function<UUID, String> players;
    private final String dimension;
    private final Function<String, String> itemKeys;

    HistoryChat(long now, ZoneId zone, Function<UUID, String> players, String dimension, Function<String, String> itemKeys) {
        this.now = now;
        this.zone = zone;
        this.players = players;
        this.dimension = dimension;
        this.itemKeys = itemKeys;
    }

    static HistoryChat current(ServerPlayer player) {
        var server = player.serverLevel().getServer();
        return new HistoryChat(System.currentTimeMillis(), ZoneId.systemDefault(), id -> {
            var online = server.getPlayerList().getPlayer(id);
            if (online != null) return online.getGameProfile().getName();
            var cache = server.getProfileCache();
            return cache == null ? null : cache.get(id).map(p -> p.getName()).orElse(null);
        }, player.serverLevel().dimension().location().toString(), key -> {
            var id = ResourceLocation.tryParse(key);
            // Block items use their block's translation key (for example block.minecraft.stone).
            return id == null ? null : BuiltInRegistries.ITEM.getOptional(id)
                    .map(item -> item.getDescriptionId()).orElse(null);
        });
    }

    static String age(long millis) {
        if (millis < 0) return "未来";
        if (millis < 60_000) return "刚刚";
        if (millis < 3_600_000) return (millis / 60_000) + "min";
        if (millis < 86_400_000) return (millis / 3_600_000) + "h";
        return (millis / 86_400_000) + "d";
    }

    static String compact(String raw, int max) {
        String clean = PROHIBITED.matcher(raw).replaceAll(" ");
        return clean.codePointCount(0, clean.length()) <= max ? clean
                : clean.substring(0, clean.offsetByCodePoints(0, max)) + "…";
    }

    private MutableComponent coordinates(Position p, boolean incident) {
        String label = (p.isWorld() ? "" : "局部 ") + p.x() + " " + p.y() + " " + p.z();
        var value = text(label, YELLOW);
        if (!dimension.equals(p.dimension())) return value;
        String mode = incident ? "incident" : "at";
        if (!p.isWorld()) {
            if (!p.scheme().matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || !p.instance().matches("[a-zA-Z0-9.+_-]+")) return value;
            mode = "local " + p.scheme() + " " + p.instance();
        }
        String command = "/worldscribe " + mode + " " + p.x() + " " + p.y() + " " + p.z();
        if (command.length() > 256) return value;
        return value.withStyle(s -> s.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command)));
    }

    MutableComponent point(Query request) {
        var value = coordinates(request.position(), request.incident());
        var tip = text(compact(HistoryText.cell(request.position()), 220), GRAY);
        if (value.getStyle().getClickEvent() != null) tip.append(text("\n点击填入坐标查询", GREEN));
        return hover(value, tip);
    }

    private String exact(AuditEvent e) {
        return CLOCK.format(Instant.ofEpochMilli(e.occurredMillis()).atZone(zone));
    }

    static String aggregateNote(AuditEvent e) {
        var group = e.aggregation();
        String seconds = BigDecimal.valueOf(e.occurredMillis(), 3).subtract(BigDecimal.valueOf(group.startMillis(), 3))
                .stripTrailingZeros().toPlainString();
        return "共 " + group.operationCount() + " 次操作，持续 " + seconds + " 秒";
    }

    private Component model(String kind, String value) {
        if (value == null) return text("未知", WHITE);
        int colon = value.indexOf(':');
        String fallback = compact(value.substring(colon + 1).replace('_', ' '), 22);
        if (colon < 1 || value.length() > 128) return Component.literal(fallback);
        String path = value.replace(':', '.').replace('/', '.');
        String key = kind.equals("item") ? itemKeys.apply(value) : null;
        return Component.translatableWithFallback(key == null ? kind + "." + path : key, fallback);
    }

    private Component name(Ref ref) {
        if ("player".equals(ref.kind()) && ref.id() != null) {
            try {
                String name = players.apply(UUID.fromString(ref.id()));
                if (name != null) return Component.literal(compact(name, 24));
            } catch (IllegalArgumentException ignored) {
                // A third-party historical reference can use a non-UUID identifier.
            }
            return Component.literal("未知玩家");
        }
        if (ref.model() != null) return model("entity".equals(ref.kind()) ? "entity" : "block", ref.model());
        return Component.literal(switch (ref.kind()) {
            case "ship" -> "船体";
            case "train" -> "列车";
            case "command" -> ref.id() == null ? "指令" : compact(ref.id(), 24);
            default -> compact(ref.kind(), 20);
        });
    }

    private Component actor(AuditEvent e) {
        for (var r : e.roles()) {
            if ("executor".equals(r.key())) {
                var actor = Component.empty().withStyle(AQUA).append(name(r.who()));
                if (r.evidence() != Evidence.DIRECT) actor.append(text(" (推断)", GRAY));
                return actor;
            }
        }
        String cause = switch (e.type().key()) {
            case "worldscribe:explosion" -> "爆炸";
            case "ws_aeronautics:impact" -> "船体碰撞";
            default -> e.sourceMod() == null || e.sourceMod().equals("minecraft")
                    ? "来源未知" : compact(e.sourceMod(), 18);
        };
        return text(cause, LIGHT_PURPLE);
    }

    private MutableComponent metadata(AuditEvent e) {
        var tip = text(exact(e) + "  " + zone, GOLD)
                .append(text("\n" + compact(e.type().key(), 90) + "@" + e.type().revision(), GRAY));
        if (e.sourceMod() != null) tip.append(text("  ·  " + compact(e.sourceMod(), 32), GRAY));
        if (e.aggregation() != null) tip.append(text("\n" + aggregateNote(e), YELLOW));
        for (var role : e.roles().stream().limit(6).toList()) {
            String key = role.key().equals("executor") ? "执行者" : compact(role.key(), 25);
            if (role.who().kind().equals("player")) key += " UUID";
            tip.append(text("\n" + key + (role.evidence() == Evidence.DIRECT ? "  " : " (推断)  "), AQUA))
                    .append(text(compact(HistoryText.ref(role.who()), 145), WHITE));
        }
        return tip.append(text("\n事件  ", GRAY)).append(text(compact(e.key().producer(), 40)
                + " " + compact(e.key().eventId(), 116), WHITE));
    }

    record Entry(MutableComponent label, Component tip) {
        Component render() {
            return hover(label, tip);
        }
    }

    Entry row(EventView view, long link) {
        var e = view.event();
        var matched = view.matchedFactOrdinals();
        Fact first = e.facts().get(matched.getFirst());
        var line = Component.empty().append(actor(e))
                .append("  ").append(action(e, first));
        int shown = 1;
        if (e.aggregation() != null && e.type().key().equals("worldscribe:container") && matched.size() > 1
                && first.change() instanceof Amount one
                && e.facts().get(matched.get(1)).change() instanceof Amount two
                && (one.signedDelta() > 0) == (two.signedDelta() > 0)) {
            line.append(text("、", GRAY)).append(quantity(two));
            shown++;
        }
        if (matched.size() > shown) line.append(text("  +" + (matched.size() - shown), YELLOW));
        line.append(text("  " + age(now - e.occurredMillis()), GRAY));
        var tip = metadata(e);
        var pos = first.target().object().position();
        if (pos != null) tip.append(text("\n位置  " + compact(HistoryText.cell(pos), 175), YELLOW));
        tip.append(text("\n点击查看详情", GREEN));
        if (e.facts().size() > 1) tip.append(text("  ·  共 " + e.facts().size() + " 项", GRAY));
        return new Entry(run(line, "detail " + link), tip);
    }

    private MutableComponent quantity(Amount a) {
        return Component.empty().withStyle(WHITE).append(model("item", a.resource().key()))
                .append(text(" ×" + BigInteger.valueOf(a.signedDelta()).abs()
                        + ("item".equals(a.unit()) ? "" : " " + compact(a.unit(), 8)), YELLOW));
    }

    private MutableComponent action(AuditEvent e, Fact fact) {
        String key = e.type().key();
        var object = fact.target().object();
        var label = compact(e.type().fallbackName(), 16);
        if (fact.change() instanceof Amount a) {
            boolean gain = a.signedDelta() > 0;
            if (key.equals("worldscribe:container")) label = gain ? "放入" : "取出";
            else if (key.equals("worldscribe:craft") || key.equals("worldscribe:trade")) {
                label = gain ? label : "消耗";
            } else if (key.equals("worldscribe:dispense")) label = gain ? "补入" : "发射";
            return text(label + "  ", gain ? GREEN : GOLD).append(quantity(a));
        }
        var color = YELLOW;
        switch (key) {
            case "worldscribe:block_place" -> color = GREEN;
            case "worldscribe:block_break", "ws_create:machine_break", "ws_aeronautics:impact",
                 "worldscribe:explosion" -> {
                label = key.equals("worldscribe:explosion") ? "炸毁" : "破坏";
                color = RED;
            }
            case "worldscribe:interact" -> {
                if (fact.change() instanceof State s) label = interaction(s);
            }
            case "worldscribe:entity_death" -> {
                label = e.roles().stream().anyMatch(r -> r.key().equals("executor")) ? "击杀" : "死亡";
                color = RED;
            }
        }
        var line = text(label + "  ", color);
        if (fact.change() instanceof State s && numeric(s.before()) && numeric(s.after())) {
            return line.append(text(number(s.before()) + " → " + number(s.after()), WHITE))
                    .append(text(e.type().unit() == null ? "" : " " + compact(e.type().unit(), 10), GRAY));
        }
        return line.append(Component.empty().withStyle(WHITE).append(name(object)));
    }

    private static String interaction(State state) {
        if (state.before().text() != null && state.after().text() != null) {
            var flags = SWITCH.matcher(state.after().text());
            while (flags.find()) {
                boolean active = Boolean.parseBoolean(flags.group(2));
                if (state.before().text().contains(flags.group(1) + "=" + !active)) {
                    if (flags.group(1).equals("open")) return active ? "打开" : "关闭";
                    return active ? "启用" : "停用";
                }
            }
        }
        return "交互";
    }

    private static boolean numeric(Value v) {
        return v.kind() == Value.Kind.INTEGER || v.kind() == Value.Kind.BOOLEAN;
    }

    private static String number(Value v) {
        return v.kind() == Value.Kind.INTEGER ? v.text() : Boolean.parseBoolean(v.text()) ? "开" : "关";
    }

    Entry detail(AuditEvent e, int ordinal) {
        Fact f = e.facts().get(ordinal);
        Position p = f.target().object().position();
        var line = text("  ", GRAY);
        if (f.target().object().kind().equals("block") && (f.change() instanceof Amount
                || f.change() instanceof State s && numeric(s.before()) && numeric(s.after()))) {
            line.append(name(f.target().object())).append("  ");
        }
        line.append(action(e, f));
        var tip = text(compact(f.target().facet(), 85), AQUA)
                .append(text("\n" + compact(HistoryText.fact(e, ordinal), 950), WHITE));
        if (p != null) {
            var coords = coordinates(p, false);
            line.append("   ").append(coords);
            if (coords.getStyle().getClickEvent() != null) tip.append(text("\n点击坐标填入查点命令", GREEN));
        }
        return new Entry(line, tip);
    }

    List<Component> details(EventView view, long link, int page) {
        var e = view.event();
        int pages = (e.facts().size() + DETAILS - 1) / DETAILS;
        if (page < 1 || page > pages) return List.of(text("没有这一页明细", RED));
        var result = new ArrayList<Component>();
        result.add(hover(Component.empty().append(actor(e))
                .append(text("  " + compact(e.type().fallbackName(), 22), GOLD))
                .append(text("  " + exact(e), GRAY)), metadata(e)));
        for (int i = (page - 1) * DETAILS; i < Math.min(e.facts().size(), page * DETAILS); i++) {
            result.add(detail(e, i).render());
        }
        if (e.aggregation() != null) result.add(text("  " + aggregateNote(e), YELLOW));
        var footer = text("  悬停查看原始值", GRAY);
        if (pages > 1) footer.append(text("  " + page + "/" + pages, WHITE));
        if (page > 1) footer.append("  ").append(button("上一页", "detail " + link + " " + (page - 1), "上一页明细"));
        if (page < pages) footer.append("  ").append(button("下一页", "detail " + link + " " + (page + 1), "下一页明细"));
        result.add(footer);
        return result;
    }
}
