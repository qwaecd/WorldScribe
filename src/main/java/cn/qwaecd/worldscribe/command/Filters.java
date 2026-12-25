package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.Query;
import cn.qwaecd.worldscribe.api.Position;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.UUID;
import java.util.function.Function;

final class Filters {
    private Filters() {}

    /** A missing name must never become an unfiltered query. Do not perform network profile lookups. */
    static Query apply(Position position, String filters, Function<String, UUID> online) {
        Query query = (position == null ? Query.all() : Query.at(position)).limit(5);
        var seen = new HashSet<String>();
        if (filters.length() > 1024) throw new IllegalArgumentException("筛选条件过长");
        if (filters.isBlank()) return query;

        for (String token : filters.strip().split("\\s+")) {
            int separator = token.indexOf('=');
            if (separator < 1 || separator == token.length() - 1) {
                throw new IllegalArgumentException("请使用 字段=值");
            }
            String key = token.substring(0, separator);
            String value = token.substring(separator + 1);
            if (!seen.add(key)) throw new IllegalArgumentException("同一条件只能指定一次");
            query = switch (key) {
                case "player" -> query.actor("executor", "player", resolve(value, online));
                case "type" -> query.type(value);
                case "source" -> query.source(value);
                case "tag" -> query.tag(value);
                case "from" -> query.range(time(value), query.untilMillis());
                case "until" -> query.range(query.fromMillis(), time(value));
                case "limit" -> query.limit(limit(value));
                default -> throw new IllegalArgumentException("支持 player、type、source、tag、from、until、limit");
            };
        }
        if (query.fromMillis() != null && query.untilMillis() != null && query.fromMillis() >= query.untilMillis()) {
            throw new IllegalArgumentException("开始时间须早于结束时间");
        }
        return query;
    }

    private static String resolve(String value, Function<String, UUID> online) {
        UUID player = online.apply(value);
        if (player != null) return player.toString();
        try {
            String id = UUID.fromString(value).toString();
            if (id.equalsIgnoreCase(value)) return id;
        } catch (IllegalArgumentException ignored) {
            // Unknown name, or an invalid UUID.
        }
        throw new IllegalArgumentException("找不到该在线玩家，离线玩家请使用完整 UUID");
    }

    private static long time(String value) {
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (DateTimeParseException | ArithmeticException invalid) {
            throw new IllegalArgumentException("请使用 ISO 8601 时间，如 2026-12-25T12:00:00Z");
        }
    }

    private static int limit(String value) {
        try {
            int parsed = Integer.parseInt(value);
            if (parsed >= 1 && parsed <= 20) return parsed;
        } catch (NumberFormatException ignored) {
            // Same error for an out-of-range or malformed number.
        }
        throw new IllegalArgumentException("每页可查看 1 到 20 条事件");
    }
}
