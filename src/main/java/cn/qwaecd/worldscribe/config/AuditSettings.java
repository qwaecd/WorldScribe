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
                            boolean placements, boolean breaks) {
    public static AuditSettings load(Path file) throws IOException {
        Properties p = new Properties();
        if (!Files.notExists(file)) {
            try (var reader = Files.newBufferedReader(file)) {
                p.load(reader);
            }
        }
        var allowed = Set.of("maxEvents", "maxBytes", "batchEvents", "batchBytes", "batchWaitMs",
                "shutdownWaitMs", "permissionLevel", "readDimensions", "placements", "breaks");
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
            var names = Arrays.stream(dimensions.split(",", -1)).map(String::strip).collect(Collectors.toSet());
            if (names.stream().anyMatch(s -> !s.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))) {
                throw new IllegalArgumentException("Invalid readDimensions");
            }
            access = Access.dimensions(names);
        }
        return new AuditSettings(limits, access, value(p, "permissionLevel", 2, 4),
                enabled(p, "placements"), enabled(p, "breaks"));
    }

    private static int value(Properties settings, String key, long fallback, int max) {
        int result = Integer.parseInt(settings.getProperty(key, Long.toString(fallback)).strip());
        if (result < 1 || result > max) throw new IllegalArgumentException("Invalid " + key);
        return result;
    }

    private static boolean enabled(Properties settings, String key) {
        return switch (settings.getProperty(key, "true").strip()) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Invalid " + key);
        };
    }
}
