package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.core.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class StorageFaultTest {
    @TempDir Path root;
    private static final TypeDef TYPE = new TypeDef("test:place", 1, "Place", List.of(), null);

    private static Draft event(String id) {
        return Draft.at(id, Instant.EPOCH).add(Fact.block(Position.world("minecraft:overworld", 0, 64, 1),
                "minecraft:stone", "minecraft:air", "minecraft:stone"));
    }

    private static CommitResult write(AuditWriter writer, Draft draft) throws Exception {
        var result = new CompletableFuture<CommitResult>();
        assertInstanceOf(Admission.Accepted.class, writer.trySubmit(draft, result::complete));
        return result.get(5, TimeUnit.SECONDS);
    }

    private static AuditEngine open(SqliteStorage store) throws Exception {
        var registry = new Registry();
        registry.define("test", TYPE);
        return new AuditEngine("save", registry, store, AuditConfig.defaults());
    }

    // Connection-local PRAGMAs. Do not alter permissions, fill a drive or expose a production SQL hook.
    private static Database connection(SqliteStorage store) throws ReflectiveOperationException {
        var field = SqliteStorage.class.getDeclaredField("writer");
        field.setAccessible(true);
        return (Database) field.get(store);
    }

    @Test
    void writerTuningKeepsFullSyncOnNewAndReopenedDatabases() throws Exception {
        var path = root.resolve("writer.db");
        for (int pass = 0; pass < 2; pass++) {
            try (var store = new SqliteStorage(path)) {
                var db = connection(store);
                assertEquals(2L, db.scalar("PRAGMA synchronous"));
                assertEquals(1L, db.scalar("PRAGMA foreign_keys"));
                assertEquals(-16384L, db.scalar("PRAGMA cache_size"));
                assertEquals(4096L, db.scalar("PRAGMA wal_autocheckpoint"));
            }
        }
    }

    @Test
    void pageLimitStopsAdmissionAndPreservesCommittedPrefix() throws Exception {
        permanentFailure(true);
    }

    @Test
    void readOnlyStopsAdmissionAndPreservesCommittedPrefix() throws Exception {
        permanentFailure(false);
    }

    private void permanentFailure(boolean full) throws Exception {
        Path file = root.resolve("test.db");
        var store = new SqliteStorage(file);
        try (var engine = open(store)) {
            var writer = engine.session("test").bind(TYPE);
            assertEquals(CommitResult.COMMITTED, write(writer, event("before")));
            var db = connection(store);
            if (full) {
                long pages = db.scalar("PRAGMA page_count");
                assertEquals(pages, db.scalar("PRAGMA max_page_count=" + pages));
            } else {
                db.exec("PRAGMA query_only=ON");
            }
            var failing = event("during").payload(new Payload("test:blob", 1, new byte[65536]));
            assertEquals(CommitResult.FAILED, write(writer, failing));
            assertTrue(engine.health().faulted());
            assertEquals(1, engine.health().failed());
            assertEquals(0, engine.health().pendingEvents());
            assertTrue(engine.lastFailure().contains(full ? "SQLITE_FULL" : "SQLITE_READONLY"), engine.lastFailure());
            assertEquals(new Admission.Rejected(Admission.Reason.STORAGE_UNAVAILABLE), writer.trySubmit(event("late")));
        }
        try (var restored = new SqliteStorage(file); var engine = open(restored)) {
            assertEquals(CommitResult.COMMITTED, write(engine.session("test").bind(TYPE), event("after")));
            assertEquals(List.of("after", "before"), restored.find("save", Query.all()).events().stream()
                    .map(v -> v.event().key().eventId()).toList());
        }
    }

    @Test
    void heldWriteLockExhaustsOnlyTheRetryBudgetAndAllowsLaterTraffic() throws Exception {
        Path file = root.resolve("test.db");
        var store = new SqliteStorage(file);
        try (var engine = open(store); var lock = new Database(file, false)) {
            var writer = engine.session("test").bind(TYPE);
            lock.exec("BEGIN IMMEDIATE");
            try {
                assertEquals(CommitResult.FAILED, write(writer, event("busy")));
                assertEquals(AuditConfig.defaults().retries(), engine.health().retries());
                assertTrue(engine.health().accepting());
                assertEquals(0, engine.health().unknown());
            } finally {
                lock.exec("ROLLBACK");
            }
            assertEquals(CommitResult.COMMITTED, write(writer, event("busy")));
            assertEquals(CommitResult.ALREADY_COMMITTED, write(writer, event("busy")));
            assertEquals(1, engine.health().committed());
            assertEquals(1, engine.health().failed());
        }
    }
}
