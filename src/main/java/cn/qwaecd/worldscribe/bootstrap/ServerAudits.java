package cn.qwaecd.worldscribe.bootstrap;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.bridge.Addons;
import cn.qwaecd.worldscribe.bridge.CommandAccess;
import cn.qwaecd.worldscribe.bridge.Locations;
import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.capture.items.ContainerBuffer;
import cn.qwaecd.worldscribe.command.AuditCommands;
import cn.qwaecd.worldscribe.config.AuditSettings;
import cn.qwaecd.worldscribe.core.AuditEngine;
import cn.qwaecd.worldscribe.core.AuditConfig;
import cn.qwaecd.worldscribe.core.Health;
import cn.qwaecd.worldscribe.core.Registry;
import cn.qwaecd.worldscribe.storage.sqlite.SqliteStorage;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CompletableFuture;

import static cn.qwaecd.worldscribe.WorldScribe.MODID;

/** Composition root. Static definitions have no references to a server, level or player. */
public final class ServerAudits {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Registry TYPES = new Registry();
    private static final TypeDef PLACE = TYPES.define(MODID, "worldscribe:block_place", 1, "放置");
    private static final TypeDef BREAK = TYPES.define(MODID, "worldscribe:block_break", 1, "破坏");
    static {
        for (Action action : Action.values()) TYPES.define(MODID, action.type());
    }
    private static final Map<MinecraftServer, Running> ACTIVE = new ConcurrentHashMap<>();
    private static final Map<MinecraftServer, String> ERRORS = new ConcurrentHashMap<>();
    private static volatile Addons declarations;

    private ServerAudits() {}

    public static void collectAddons() {
        declarations = Addons.collect(TYPES);
    }

    public static final class Running implements AutoCloseable, CommandAccess {
        private final AuditCommands commands = new AuditCommands();
        private final List<TypeDef> types = TYPES.freeze();
        private final AuditEngine engine;
        private final Object token = new Object();
        private final AuditSession session;
        private final AuditWriter place, destroy;
        private final Map<Action, AuditWriter> actions = new EnumMap<>(Action.class);
        private final AuditSettings settings;
        private final ContainerBuffer containers;
        private final Addons.Bindings addons;
        private final Locations locations;
        private long lastReported;
        private boolean faultReported;
        private boolean backlog;

        private Running(MinecraftServer server, AuditEngine engine, AuditSettings settings) {
            this.engine = engine;
            this.settings = settings;
            session = engine.session(MODID, settings.toolAccess());
            place = session.bind(PLACE);
            destroy = session.bind(BREAK);
            for (Action action : Action.values()) {
                if (!settings.disabledActions().contains(action.type().key())) {
                    actions.put(action, session.bind(action.type()));
                }
            }
            containers = new ContainerBuffer(settings.containerAggregationMs(), settings.limits().maxBytes(),
                    actions.get(Action.CONTAINER));
            addons = declarations.bind(server, engine);
            locations = declarations.locations(settings.requiredResolvers(), settings.recordWorldSample());
        }

        public Addons.Bindings addons() { return addons; }
        public Locations locations() { return locations; }
        public ContainerBuffer containers() { return containers; }
        @Override public AuditCommands commands() { return commands; }
        @Override public List<TypeDef> types() { return types; }
        @Override public Set<String> schemes() { return locations.schemes(); }

        @Override public Summary summary() {
            var h = engine.health();
            return new Summary(h.accepting(), h.faulted(), h.pendingEvents(), h.pendingBytes(), h.oldestMillis(),
                    h.committed(), h.rejected(), h.failed(), h.unknown(), h.conflicts(),
                    containers.pendingBatches(), containers.pendingClicks());
        }

        @Override public CompletableFuture<Void> beforeQuery(Query query) {
            return containers.beforeQuery(query, settings.toolAccess().dimensions());
        }

        public Object token() { return token; }
        public int permissionLevel() { return settings.permissionLevel(); }
        public AuditSession session() { return session; }

        public boolean enabled(boolean placement) {
            return placement ? settings.placements() : settings.breaks();
        }

        public void submit(boolean placement, Draft draft) {
            if (enabled(placement)) (placement ? place : destroy).trySubmit(draft);
        }

        public void submit(Action action, Draft draft) {
            var writer = actions.get(action);
            if (writer != null) writer.trySubmit(draft);
        }

        public String status() {
            return status(engine.health());
        }

        private String status(Health h) {
            return "WorldScribe " + (h.faulted() ? "FAULT" : h.accepting() ? "READY" : "CLOSED")
                    + " scope=" + session.scope() + " pending=" + h.pendingEvents() + "/" + h.pendingBytes()
                    + "B oldest=" + h.oldestMillis() + "ms committed=" + h.committed()
                    + " existing=" + h.alreadyCommitted() + " rejected=" + h.rejected()
                    + " failed=" + h.failed() + " unknown=" + h.unknown() + " conflicts=" + h.conflicts()
                    + " retries=" + h.retries() + " observerFailures=" + h.observerFailures()
                    + " containerBatches=" + containers.pendingBatches() + " containerClicks=" + containers.pendingClicks()
                    + " containerBytes=" + containers.pendingBytes()
                    + locations.status()
                    + (h.rejections().isEmpty() ? "" : " " + h.rejections())
                    + writeProblems(h.writeProblems(), settings.toolAccess().dimensions() == null)
                    + (engine.lastFailure() == null ? "" : " lastFailure=" + engine.lastFailure());
        }

        // Check backlog every second. Aggregate losses less often, and always report them on close.
        private void reportProblems(boolean reportLosses) {
            var h = engine.health();
            if (h.accepting()) {
                boolean congested = congested(backlog, h.pendingEvents(), h.pendingBytes(), h.oldestMillis(),
                        settings.limits());
                if (congested && !backlog) LOG.warn("Audit backlog rising: {}", status(h));
                if (!congested && backlog) LOG.info("Audit backlog recovered: {}", status(h));
                backlog = congested;
            }
            if (!reportLosses && !h.faulted()) return;
            long count = h.failed() + h.rejected() + h.unknown() + h.conflicts() + h.observerFailures();
            if (count != lastReported || h.faulted() && !faultReported) {
                lastReported = count;
                faultReported = h.faulted();
                LOG.warn("Audit service needs attention: {}", status(h));
            }
        }

        @Override public void close() {
            containers.drain();
            engine.stopAccepting();
            addons.closing();
            engine.close();
            reportProblems(true);
            if (engine.health().pendingEvents() > 0) {
                LOG.error("Shutdown deadline reached. Unconfirmed in-memory events may be lost. {}", status());
            } else {
                LOG.info("Audit shutdown: {}", status());
            }
        }
    }

    // Use separate recovery thresholds so a queue near the warning boundary does not spam the log.
    static boolean congested(boolean active, int events, long bytes, long oldestMs, AuditConfig limits) {
        if (events == 0) return false;
        double fraction = Math.max((double) events / limits.maxEvents(), (double) bytes / limits.maxBytes());
        return active ? fraction >= 0.5 || oldestMs >= 125 : fraction >= 0.75 || oldestMs >= 250;
    }

    // Health counters are session-wide. A failed draft has no persisted targets to authorize by dimension.
    static String writeProblems(Map<String, Health.WriteProblems> problems, boolean includeIds) {
        if (problems.isEmpty()) return "";
        var summary = new StringJoiner(", ", " writeProblems={", "}");
        problems.forEach((producer, p) -> {
            String detail = producer + " retries=" + p.retries() + " failed=" + p.failed()
                    + " unknown=" + p.unknown() + " conflicts=" + p.conflicts();
            if (p.lastOutcome() != null) {
                detail += " lastOutcome=" + p.lastOutcome();
                if (includeIds) detail += " lastEventId=" + p.lastEventId().replace("\r", "\\r").replace("\n", "\\n");
            }
            summary.add(detail);
        });
        return summary.toString();
    }

    public static Running current(MinecraftServer server) {
        return ACTIVE.get(server);
    }

    public static String status(MinecraftServer server) {
        Running current = current(server);
        if (current != null) return current.status();
        return "WorldScribe UNAVAILABLE " + ERRORS.getOrDefault(server, "service not ready");
    }

    public static void start(ServerStartingEvent event) {
        MinecraftServer server = event.getServer();
        try {
            if (declarations == null) throw new IllegalStateException("Missing IMC registration phase");
            var settings = AuditSettings.load(FMLPaths.CONFIGDIR.get().resolve("worldscribe.properties"));
            var save = SaveScope.open(server.getWorldPath(LevelResource.ROOT).resolve(MODID));
            var engine = new AuditEngine(save.id(), TYPES, new SqliteStorage(save.database()), settings.limits());
            try {
                var running = new Running(server, engine, settings);
                ACTIVE.put(server, running);
                running.addons().ready();
            } catch (RuntimeException | LinkageError error) {
                ACTIVE.remove(server);
                engine.close();
                throw error;
            }
            LOG.info("WorldScribe READY scope={} database={}", save.id(), save.database());
        } catch (Exception | LinkageError failure) {
            ERRORS.put(server, failure.toString());
            LOG.error("Cannot open audit history. Recording disabled for this server.", failure);
        }
    }

    public static void tick(ServerTickEvent.Post event) {
        int tick = event.getServer().getTickCount();
        Running current = current(event.getServer());
        if (current == null) return;
        current.containers.tick();
        if (tick % 20 == 0) current.reportProblems(tick % 200 == 0);
    }

    public static void stop(ServerStoppingEvent event) {
        close(event.getServer());
    }

    public static void close(MinecraftServer server) {
        ERRORS.remove(server);
        Running running = ACTIVE.remove(server);
        if (running != null) running.close();
    }
}
