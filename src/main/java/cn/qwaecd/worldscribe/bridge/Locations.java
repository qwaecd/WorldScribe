package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.Position;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.BlockResolver;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/** Per-server lookup policy. All calls and diagnostics run on the server thread. */
public final class Locations {
    private static final Logger LOG = LogUtils.getLogger();
    private final Map<String, BlockResolver> resolvers;
    private final boolean sample;
    private final Set<String> missing;
    private final Map<String, Long> problems = new TreeMap<>();

    Locations(Map<String, BlockResolver> resolvers, Set<String> required, boolean sample) {
        this.resolvers = new TreeMap<>(resolvers);
        this.sample = sample;
        missing = new TreeSet<>(required);
        missing.removeAll(resolvers.keySet());
        if (!missing.isEmpty()) LOG.error("Missing required resolvers {}. Live block locations disabled.", missing);
    }

    public Set<String> schemes() {
        return Set.copyOf(resolvers.keySet());
    }

    public String status() {
        return " recordWorldSample=" + sample + " resolvers=" + resolvers.keySet()
                + (missing.isEmpty() ? "" : " missing=" + missing)
                + (problems.isEmpty() ? "" : " locationProblems=" + problems);
    }

    public BlockLocation capture(ServerLevel level, BlockPos input) {
        return resolve(level, level.dimension().location().toString(), input, sample);
    }

    public Position lookup(ServerLevel level, BlockPos input) {
        return resolve(level, level.dimension().location().toString(), input, false).primary();
    }

    BlockLocation resolve(ServerLevel level, String dimension, BlockPos input, boolean project) {
        if (!missing.isEmpty()) throw reject("missing", missing.toString());
        if (resolvers.isEmpty()) return new BlockLocation(world(dimension, input), null);
        String owner = null;
        BlockResolver.Local local = null;
        for (var entry : resolvers.entrySet()) {
            String scheme = entry.getKey();
            BlockResolver.Result result;
            try {
                result = entry.getValue().resolve(level, input.immutable());
            } catch (RuntimeException | LinkageError error) {
                throw reject(scheme, error.toString());
            }
            if (result == BlockResolver.NotApplicable.INSTANCE) continue;
            if (result instanceof BlockResolver.Unresolved unknown) throw reject(scheme, unknown.reason());
            if (!(result instanceof BlockResolver.Local claim) || claim.cell() == null
                    || claim.instance() == null || claim.instance().isBlank() || claim.instance().length() > 4096) {
                throw reject(scheme, "invalid local cell");
            }
            if (owner != null) throw reject("conflict", owner + " and " + scheme);
            owner = scheme;
            local = claim;
        }
        if (local == null) return new BlockLocation(world(dimension, input), null);
        var cell = local.cell();
        var primary = new Position(dimension, owner, local.instance(), cell.getX(), cell.getY(), cell.getZ());
        Position projection = null;
        if (project && sample) {
            try {
                if (local.projection() != null) {
                    var pos = local.projection().get();
                    if (pos != null) projection = world(dimension, pos);
                }
                if (projection == null) report(owner + "/sample", "projection unavailable");
            } catch (RuntimeException | LinkageError failure) {
                report(owner + "/sample", failure.toString());
            }
        }
        return new BlockLocation(primary, projection);
    }

    private static Position world(String dimension, BlockPos p) {
        return Position.world(dimension, p.getX(), p.getY(), p.getZ());
    }

    private BlockLocation.Unresolved reject(String source, String reason) {
        report(source, reason);
        return new BlockLocation.Unresolved(source);
    }

    private void report(String source, String reason) {
        long count = problems.merge(source, 1L, Long::sum);
        if (Long.bitCount(count) == 1) LOG.warn("WorldScribe location {} ({}): {}", source, count, reason);
    }
}
