package cn.qwaecd.worldscribe.config;

import cn.qwaecd.worldscribe.api.Access;
import cn.qwaecd.worldscribe.core.AuditConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Immutable for a server session. Never reload permissions or the storage location mid-session. */
public record AuditSettings(AuditConfig limits, Access toolAccess, int permissionLevel,
                            boolean placements, boolean breaks, boolean recordWorldSample,
                            Set<String> requiredResolvers, Set<String> disabledActions, int containerAggregationMs,
                            Path databaseDirectory) {
    private static final Pattern KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    public static final class Spec {
        public final ModConfigSpec config;
        private final Supplier<AuditSettings> values;

        public Spec() {
            var b = new ModConfigSpec.Builder();
            var d = AuditConfig.defaults();

            b.push("storage");
            var directory = b.comment("Directory for events.db and scope. Relative to the world folder or absolute.",
                    "Use a separate directory per world. Changing this does not move any data.")
                    .worldRestart().define("databaseDirectory", "worldscribe");
            var maxEvents = b.comment("Queue capacity including writes in progress, in events.")
                    .worldRestart().defineInRange("maxEvents", d.maxEvents(), 1, 1_000_000);
            var maxBytes = b.comment("Estimated queue capacity in bytes.")
                    .worldRestart().defineInRange("maxBytes", (int) d.maxBytes(), 1, Integer.MAX_VALUE);
            var batchEvents = b.comment("Maximum number of events per transaction.")
                    .worldRestart().defineInRange("batchEvents", d.batchEvents(), 1, 65_536);
            var batchBytes = b.comment("Estimated target bytes per transaction.")
                    .worldRestart().defineInRange("batchBytes", (int) d.batchBytes(), 1, Integer.MAX_VALUE);
            var batchWait = b.comment("Maximum time to wait for a batch in milliseconds.")
                    .worldRestart().defineInRange("batchWaitMs", (int) d.batchWait().toMillis(), 1, 60_000);
            var shutdownWait = b.comment("Milliseconds to drain accepted writes on server stop.")
                    .worldRestart().defineInRange("shutdownWaitMs", (int) d.shutdownWait().toMillis(), 1, 600_000);
            b.pop();

            b.push("capture");
            var placements = b.comment("Record player block placements.").worldRestart().define("placements", true);
            var breaks = b.comment("Record player block breaks.").worldRestart().define("breaks", true);
            var disabled = b.comment("Built-in actions to skip, e.g. worldscribe:piston. Does not affect addons.")
                    .worldRestart().defineListAllowEmpty("disabledActions", List.<String>of(),
                            () -> "worldscribe:piston", String.class::isInstance);
            var window = b.comment("Merge consecutive container operations in this many milliseconds. 0 disables merging.")
                    .worldRestart().defineInRange("containerAggregationMs", 1000, 0, 60_000);
            b.pop();

            b.push("locations");
            var required = b.comment("Required location resolvers. A missing resolver disables live block locations.")
                    .worldRestart().defineListAllowEmpty("requiredResolvers", List.<String>of(),
                            () -> "ws_sable:plot_center_v1", String.class::isInstance);
            var sample = b.comment("Also store the world cell at the time of a moving-space action.")
                    .worldRestart().define("recordWorldSample", false);
            b.pop();

            b.push("query");
            var permission = b.comment("Minimum player permission level to query history.")
                    .worldRestart().defineInRange("permissionLevel", 2, 1, 4);
            var dimensions = b.comment("Allowed dimension IDs. Use [\"*\"] for all or [] for none.")
                    .worldRestart().defineListAllowEmpty("readDimensions", List.of("*"),
                            () -> "minecraft:overworld", String.class::isInstance);
            b.pop();
            config = b.build();

            values = () -> {
                var limits = new AuditConfig(maxEvents.get(), maxBytes.get(), batchEvents.get(), batchBytes.get(),
                        Duration.ofMillis(batchWait.get()), Duration.ofMillis(shutdownWait.get()),
                        d.readThreads(), d.readBacklog(), d.maxPageSize(), d.retries());
                var access = dimensions.get().equals(List.of("*")) ? Access.full()
                        : Access.dimensions(keys(dimensions.get(), "readDimensions"));
                String path = directory.get().strip();
                if (path.isEmpty()) throw new IllegalArgumentException("Empty databaseDirectory");
                return new AuditSettings(limits, access, permission.get(), placements.get(), breaks.get(), sample.get(),
                        keys(required.get(), "requiredResolvers"), keys(disabled.get(), "disabledActions"),
                        window.get(), Path.of(path));
            };
        }

        public AuditSettings snapshot() {
            return values.get();
        }
    }

    // Reject malformed IDs instead of silently removing an access restriction or required resolver.
    private static Set<String> keys(List<? extends String> list, String setting) {
        if (list.stream().anyMatch(s -> !KEY.matcher(s).matches())) {
            throw new IllegalArgumentException("Invalid key in " + setting);
        }
        return Set.copyOf(list);
    }
}
