package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Scope and authority are enforced both in the storage query and in the expanded view. */
final class ReadService {
    private final String scope;
    private final AuditStore store;
    private final int maxPage;
    private final BooleanSupplier open;
    private final Object token = new Object();
    private final ThreadPoolExecutor readers;

    ReadService(String scope, AuditStore store, AuditConfig config, BooleanSupplier open) {
        this.scope = scope;
        this.store = store;
        this.open = open;
        this.maxPage = config.maxPageSize();
        this.readers = new ThreadPoolExecutor(config.readThreads(), config.readThreads(), 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(config.readBacklog()),
                Thread.ofPlatform().daemon().name("WorldScribe-read-", 0).factory());
    }

    AuditReader reader(Access access) {
        if (access.denied()) throw new SecurityException("No audit history permission");
        return query -> {
            try {
                requireOpen();
                Query effective = authorize(query, access);
                return CompletableFuture.supplyAsync(() -> {
                    requireOpen();
                    try {
                        Page page = store.find(scope, effective);
                        Page visible = restrict(page, effective, access);
                        requireOpen();
                        return visible;
                    } catch (Exception failure) {
                        throw new CompletionException(failure);
                    }
                }, readers);
            } catch (RuntimeException failure) {
                return CompletableFuture.failedFuture(failure);
            }
        };
    }

    private void requireOpen() {
        if (!open.getAsBoolean()) throw new IllegalStateException("Audit session closed");
    }

    private Query authorize(Query query, Access access) {
        if (query.limit() <= 0 || query.limit() > maxPage
                || query.fromMillis() != null && query.untilMillis() != null && query.fromMillis() >= query.untilMillis()
                || query.incident() && (query.position() == null || !query.position().isWorld())) {
            throw new IllegalArgumentException("Invalid query bounds");
        }
        if (query.key() != null && !scope.equals(query.key().scope())) {
            throw new SecurityException("Event outside this save");
        }
        Access permitted = access.intersect(new Access(query.dimensions(), false));
        if (permitted.denied() || query.position() != null && !visible(query.position(), permitted.dimensions())) {
            throw new SecurityException("Query outside authorized dimensions");
        }
        Query effective = query.dimensions(permitted.dimensions());
        Validation.query(effective);
        if (query.cursor() != null && !query.cursor().validFor(token, effective)) {
            throw new IllegalArgumentException("Invalid or expired audit cursor");
        }
        return effective;
    }

    private Page restrict(Page page, Query query, Access access) {
        List<EventView> views = new ArrayList<>(page.events().size());
        for (EventView view : page.events()) {
            AuditEvent event = view.event();
            if (!scope.equals(event.key().scope())) throw new SecurityException("Wrong save in store response");
            Set<String> dims = query.dimensions();
            List<Fact> facts = new ArrayList<>();
            List<Integer> matches = new ArrayList<>();
            BitSet hit = new BitSet(event.facts().size());
            view.matchedFactOrdinals().forEach(hit::set);
            for (int i = 0; i < event.facts().size(); i++) {
                Fact fact = event.facts().get(i);
                if (dims != null && (!visible(fact.target().object().position(), dims)
                        || !visible(fact.target().subject(), dims))) continue;
                if (hit.get(i)) matches.add(facts.size());
                facts.add(fact);
            }
            if (matches.isEmpty()) continue;
            List<Role> roles = event.roles().stream()
                    .filter(role -> visible(role.who(), dims) && visible(role.relatedTo(), dims)).toList();
            AuditEvent masked = new AuditEvent(event.key(), event.type(), event.sourceMod(), event.occurredMillis(),
                    dims == null ? event.correlationId() : null, dims == null ? event.parent() : null,
                    event.observationStartMillis(), roles, facts,
                    dims == null && access.privatePayload() ? event.payload() : null,
                    facts.size() == event.facts().size() ? event.aggregation() : null);
            views.add(new EventView(masked, matches));
        }
        return new Page(views, page.next() == null ? null : page.next().bind(token, query));
    }

    private static boolean visible(Ref ref, Set<String> dims) {
        return ref == null || ref.position() == null || visible(ref.position(), dims);
    }

    private static boolean visible(Position position, Set<String> dims) {
        return dims == null || position != null && dims.contains(position.dimension());
    }

    void shutdown() {
        readers.shutdown();
    }

    void awaitTermination() throws InterruptedException {
        readers.awaitTermination(Long.MAX_VALUE, TimeUnit.NANOSECONDS);
    }
}
