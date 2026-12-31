package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.Query;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class Filters {
    private static final List<String> FIELDS = List.of("player", "type", "source", "tag", "from", "until", "limit");
    private static final Pattern AGE = Pattern.compile("(\\d+)(min|h|d)");

    private Filters() {}

    static List<String> suggestions(String input, Function<String, Stream<String>> values) {
        int last = input.lastIndexOf(' ') + 1;
        var used = new HashSet<String>();
        for (String token : input.substring(0, last).split("\\s+")) {
            int equals = token.indexOf('=');
            if (equals > 0) used.add(token.substring(0, equals));
        }
        String prefix = input.substring(last).toLowerCase(Locale.ROOT);
        int equals = prefix.indexOf('=');
        String key = equals < 0 ? "" : prefix.substring(0, equals);
        if (used.contains(key)) return List.of();
        Stream<String> choices = switch (key) {
            case "" -> FIELDS.stream().filter(f -> !used.contains(f)).map(f -> f + "=");
            case "limit" -> Stream.of("5", "10", "20");
            case "from", "until" -> Stream.of("5min", "1h", "1d", "7d");
            default -> values.apply(key);
        };
        return choices.map(v -> key.isEmpty() ? v : key + "=" + v)
                .filter(v -> v.toLowerCase(Locale.ROOT).startsWith(prefix)).distinct().toList();
    }

    /** A missing name must never become an unfiltered query. Do not perform network profile lookups. */
    static Query apply(Query initial, String filters, Function<String, UUID> online) {
        return apply(initial, filters, online, Instant.now());
    }

    static Query apply(Query initial, String filters, Function<String, UUID> online, Instant now) {
        Query query = initial.limit(5);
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
                case "from" -> query.range(time(value, now), query.untilMillis());
                case "until" -> query.range(query.fromMillis(), time(value, now));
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

    private static long time(String value, Instant now) {
        try {
            var match = AGE.matcher(value);
            if (match.matches()) {
                long seconds = switch (match.group(2)) {
                    case "min" -> 60;
                    case "h" -> 3600;
                    default -> 86400;
                };
                return now.minusSeconds(Math.multiplyExact(Long.parseLong(match.group(1)), seconds)).toEpochMilli();
            }
            return Instant.parse(value).toEpochMilli();
        } catch (DateTimeException | NumberFormatException | ArithmeticException invalid) {
            throw new IllegalArgumentException("请使用 5min、1h、3d 或 UTC 时间，如 2026-12-25T12:00:00Z");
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
