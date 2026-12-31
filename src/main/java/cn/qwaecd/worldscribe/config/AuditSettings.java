package cn.qwaecd.worldscribe.config;

import cn.qwaecd.worldscribe.api.Access;
import cn.qwaecd.worldscribe.core.AuditConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;

/** Server-local operational limits. A missing file uses defaults; an invalid file fails closed. */
public record AuditSettings(AuditConfig limits, Access toolAccess, int permissionLevel,
                            boolean placements, boolean breaks, boolean recordWorldSample,
                            Set<String> requiredResolvers, Set<String> disabledActions, int containerAggregationMs) {
    public static AuditSettings load(Path file) throws IOException {
        Properties p = new Properties();
        if (!Files.notExists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                p.load(reader);
            }
        }
        var allowed = Set.of("maxEvents", "maxBytes", "batchEvents", "batchBytes", "batchWaitMs",
                "shutdownWaitMs", "permissionLevel", "readDimensions", "placements", "breaks",
                "recordWorldSample", "requiredResolvers", "disabledActions", "containerAggregationMs");
        for (String key : p.stringPropertyNames()) {
            if (!allowed.contains(key)) throw new IllegalArgumentException("Unknown setting: " + key);
        }

        var d = AuditConfig.defaults();
        var limits = new AuditConfig(
                value(p, "maxEvents", d.maxEvents(), 1_000_000),
                value(p, "maxBytes", d.maxBytes(), Integer.MAX_VALUE),
                value(p, "batchEvents", d.batchEvents(), 65_536),
                value(p, "batchBytes", d.batchBytes(), Integer.MAX_VALUE),
                Duration.ofMillis(value(p, "batchWaitMs", d.batchWait().toMillis(), 60_000)),
                Duration.ofMillis(value(p, "shutdownWaitMs", d.shutdownWait().toMillis(), 600_000)),
                d.readThreads(), d.readBacklog(), d.maxPageSize(), d.retries());
        String dimensions = p.getProperty("readDimensions", "*").strip();
        Access access = Access.full();
        if (!dimensions.equals("*")) {
            access = Access.dimensions(keys(dimensions, "readDimensions"));
        }
        String required = p.getProperty("requiredResolvers", "").strip();
        String disabled = p.getProperty("disabledActions", "").strip();
        return new AuditSettings(limits, access, value(p, "permissionLevel", 2, 4),
                enabled(p, "placements", true), enabled(p, "breaks", true),
                enabled(p, "recordWorldSample", false),
                required.isEmpty() ? Set.of() : keys(required, "requiredResolvers"),
                disabled.isEmpty() ? Set.of() : keys(disabled, "disabledActions"),
                value(p, "containerAggregationMs", 1000, 0, 60_000));
    }

    private static Set<String> keys(String list, String setting) {
        var keys = Arrays.stream(list.split(",", -1)).map(String::strip).collect(Collectors.toUnmodifiableSet());
        if (keys.stream().anyMatch(s -> !s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))) {
            throw new IllegalArgumentException("Invalid " + setting);
        }
        return keys;
    }

    private static int value(Properties settings, String key, long fallback, int max) {
        return value(settings, key, fallback, 1, max);
    }

    private static int value(Properties settings, String key, long fallback, int min, int max) {
        int result = Integer.parseInt(settings.getProperty(key, Long.toString(fallback)).strip());
        if (result < min || result > max) throw new IllegalArgumentException("Invalid " + key);
        return result;
    }

    private static boolean enabled(Properties settings, String key, boolean fallback) {
        return switch (settings.getProperty(key, Boolean.toString(fallback)).strip()) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Invalid " + key);
        };
    }
}
