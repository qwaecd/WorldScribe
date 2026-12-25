package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

/** Deterministic storage double. Overridden operations model delays, rollback and lost commits. */
class MemoryStore implements AuditStore {
    final Map<EventKey, AuditEvent> saved = new LinkedHashMap<>();
    final List<List<AuditEvent>> batches = new CopyOnWriteArrayList<>();
    volatile List<TypeDef> definitions;
    volatile boolean closed;

    @Override
    public void register(List<TypeDef> types) throws Exception {
        definitions = types;
    }

    @Override
    public List<CommitResult> write(List<AuditEvent> batch) throws Exception {
        batches.add(batch);
        return batch.stream().map(event -> {
            AuditEvent old = saved.putIfAbsent(event.key(), event);
            return old == null ? CommitResult.COMMITTED
                    : old.equals(event) ? CommitResult.ALREADY_COMMITTED : CommitResult.CONFLICT;
        }).toList();
    }

    @Override
    public Optional<CommitResult> verify(AuditEvent event) throws Exception {
        return Optional.ofNullable(saved.get(event.key())).map(old ->
                old.equals(event) ? CommitResult.ALREADY_COMMITTED : CommitResult.CONFLICT);
    }

    @Override
    public Page find(String scope, Query query) throws Exception {
        return new Page(List.of(), null);
    }

    @Override
    public int purge(String scope, long beforeMillis) {
        return 0;
    }

    @Override
    public void close() {
        closed = true;
    }
}
