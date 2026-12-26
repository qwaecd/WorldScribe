package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;

import java.util.Objects;

/**
 * One server instance. Construct only after the save identity is known. Ownership of the
 * storage connection passes to the engine, including on registration failure.
 */
public final class AuditEngine implements AutoCloseable {
    private final String scope;
    private final Registry registry;
    private final WriteQueue writes;
    private final ReadService reads;

    public AuditEngine(String scope, Registry registry, AuditStore store, AuditConfig config) throws Exception {
        try {
            this.scope = Objects.requireNonNull(scope);
            this.registry = Objects.requireNonNull(registry);
            if (scope.isBlank()) throw new IllegalArgumentException("Missing save identity");
            store.register(registry.freeze());
            writes = new WriteQueue(scope, store, config);
            reads = new ReadService(scope, store, config, writes::accepting);
            writes.start(reads);
        } catch (Exception failure) {
            try {
                store.close();
            } catch (Exception closing) {
                failure.addSuppressed(closing);
            }
            throw failure;
        }
    }

    /** Grant write-only access by default. Binding still requires a registered producer/type pair. */
    public AuditSession session(String producer) {
        return session(producer, Access.none());
    }

    public AuditSession session(String producer, Access tool) {
        Validation.producer(producer);
        Objects.requireNonNull(tool);
        requireOpen();
        return new AuditSession() {
            @Override
            public String scope() {
                return scope;
            }

            @Override
            public AuditWriter bind(TypeDef type) {
                requireOpen();
                registry.requireGrant(producer, type);
                return (draft, observer) -> writes.submit(producer, type, draft, observer);
            }

            @Override
            public AuditWriter bind(TypeRef type) {
                requireOpen();
                return bind(registry.resolve(producer, type));
            }

            @Override
            public AuditReader readerFor(Access operator) {
                requireOpen();
                return reads.reader(tool.intersect(operator));
            }
        };
    }

    private void requireOpen() {
        if (!writes.accepting()) throw new IllegalStateException("Audit session closed");
    }

    public Health health() {
        return writes.health();
    }

    public String lastFailure() {
        return writes.lastFailure();
    }

    /** Invalidates all handles before any shutdown callbacks run. */
    public void stopAccepting() {
        writes.stop();
    }

    /** Returns after the configured time even for stalled storage. Check health for outstanding work. */
    @Override
    public void close() {
        writes.close();
    }
}
