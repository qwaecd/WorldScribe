package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.core.AuditConfig;
import cn.qwaecd.worldscribe.core.AuditEngine;
import cn.qwaecd.worldscribe.core.Registry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static cn.qwaecd.worldscribe.api.CommitResult.*;
import static org.junit.jupiter.api.Assertions.*;

class EngineStorageTest {
    private static final String WORLD = "minecraft:overworld";
    private static final Position A = Position.world("minecraft:the_nether", 5, 70, -2);
    private static final Position B = Position.world(WORLD, 5, 70, -2);
    private static final TypeDef TYPE = new TypeDef("warehouse:transfer", 1, "搬运", List.of("test:pair"), "件");

    @TempDir Path dir;

    private static Draft move(String eventId) {
        Ref machine = Ref.block(A, "test:conveyor");
        return Draft.at(eventId, Instant.ofEpochMilli(200))
                .sourceMod("warehouse").correlationId("task")
                .payload(new Payload("warehouse:meta", 1, new byte[]{4, 2}))
                .executor(machine, Evidence.DIRECT)
                .role(new Role("owner", Ref.player("P"), Evidence.DIRECT, machine))
                .move(Target.of(Ref.block(A, "test:sender"), "test:inventory"),
                        Target.of(Ref.block(B, "test:receiver"), "test:inventory"),
                        new Resource("item", "minecraft:iron_ingot", null), "item", 12);
    }

    private static CompletableFuture<CommitResult> submit(AuditWriter writer, String id) {
        CompletableFuture<CommitResult> receipt = new CompletableFuture<>();
        assertInstanceOf(Admission.Accepted.class, writer.trySubmit(move(id), receipt::complete));
        return receipt;
    }

    @Test
    void generatedKeysAreTimeLocalAndRetriesKeepTheOriginalIdentity() throws Exception {
        var draft = Draft.now().add(Fact.block(A, "minecraft:stone", "minecraft:stone", "minecraft:air"));
        var original = draft.snapshot("save", "warehouse", TYPE);
        var id = java.util.UUID.fromString(original.key().eventId());
        assertEquals(7, id.version());
        assertEquals(2, id.variant());
        assertEquals(original.occurredMillis(), id.getMostSignificantBits() >>> 16);
        assertNotEquals(original.key(), Draft.now().snapshot("save", "warehouse", TYPE).key());
        var custom = move("warehouse:42").snapshot("save", "warehouse", TYPE);
        try (var storage = new SqliteStorage(dir.resolve("keys.db"))) {
            storage.register(List.of(TYPE));
            assertEquals(List.of(COMMITTED, COMMITTED, ALREADY_COMMITTED), storage.write(List.of(
                    original, custom, draft.snapshot("save", "warehouse", TYPE))));
            assertEquals("warehouse:42", custom.key().eventId());
            assertEquals(ALREADY_COMMITTED, storage.verify(custom).orElseThrow());
        }
    }

    @Test
    void committedReceiptImpliesVisibilityAndExpansionRespectsTheOperator() throws Exception {
        Path file = dir.resolve("audit.db");
        var registry = new Registry();
        registry.define("warehouse", TYPE);
        try (var engine = new AuditEngine("save", registry, new SqliteStorage(file), AuditConfig.defaults())) {
            Access admin = new Access(null, true);
            var session = engine.session("warehouse", admin);
            var writer = session.bind(TYPE);
            assertEquals(COMMITTED, submit(writer, "move").get(5, TimeUnit.SECONDS));
            var key = new EventKey("save", "warehouse", "move");
            var event = session.readerFor(admin).get(key).toCompletableFuture().get(5, TimeUnit.SECONDS).orElseThrow();
            assertEquals(move("move").snapshot("save", "warehouse", TYPE), event.event());
            assertEquals(List.of(0, 1), event.matchedFactOrdinals());
            var limited = session.readerFor(Access.dimensions(Set.of(WORLD)));
            var masked = limited.find(Query.at(B)).toCompletableFuture().get(5, TimeUnit.SECONDS).events().getFirst();
            assertEquals(List.of(0), masked.matchedFactOrdinals());
            assertEquals(List.of(event.event().facts().get(1)), masked.event().facts());
            assertTrue(masked.event().roles().isEmpty());
            assertNull(masked.event().payload());
            assertNull(masked.event().correlationId());
            assertEquals(ALREADY_COMMITTED, submit(writer, "move").get(5, TimeUnit.SECONDS));
            assertEquals(1, engine.health().committed());
            assertEquals(1, engine.health().alreadyCommitted());
        }
    }

    @Test
    void aggregationUsesTheLastOperationForTimeFiltersAndRequiresAllFactsVisible() throws Exception {
        var registry = new Registry();
        registry.define("warehouse", TYPE);
        try (var engine = new AuditEngine("save", registry, new SqliteStorage(dir.resolve("batch.db")), AuditConfig.defaults())) {
            var session = engine.session("warehouse", Access.full());
            var draft = move("batch").aggregateSince(Instant.ofEpochMilli(90), 3);
            var receipt = new CompletableFuture<CommitResult>();
            assertInstanceOf(Admission.Accepted.class, session.bind(TYPE).trySubmit(draft, receipt::complete));
            assertEquals(COMMITTED, receipt.get(5, TimeUnit.SECONDS));
            var reader = session.readerFor(Access.full());
            assertTrue(reader.find(Query.at(B).range(90L, 200L)).toCompletableFuture()
                    .get(5, TimeUnit.SECONDS).events().isEmpty());
            var query = Query.at(B).range(200L, 201L);
            var full = reader.find(query).toCompletableFuture().get(5, TimeUnit.SECONDS).events().getFirst();
            assertEquals(new AuditEvent.Aggregation(90, 3), full.event().aggregation());
            var limited = session.readerFor(Access.dimensions(Set.of(WORLD)));
            var partial = limited.find(query).toCompletableFuture().get(5, TimeUnit.SECONDS).events().getFirst();
            assertEquals(1, partial.event().facts().size());
            assertNull(partial.event().aggregation());
        }
    }

    @Test
    void retrySplitsRolledBackBatchAndKeepsTheHealthyEvent() throws Exception {
        Path file = dir.resolve("audit.db");
        var registry = new Registry();
        registry.define("warehouse", TYPE);
        var config = new AuditConfig(32, 1 << 20, 2, 1 << 20, Duration.ofSeconds(1),
                Duration.ofSeconds(5), 1, 8, 20, 1);
        try (var engine = new AuditEngine("save", registry, new SqliteStorage(file), config)) {
            try (var db = new Database(file, false)) {
                db.exec("""
                        CREATE TRIGGER reject_one BEFORE INSERT ON fact
                        WHEN NEW.ordinal=1 AND (SELECT event_id FROM event WHERE seq=NEW.seq)='bad'
                        BEGIN SELECT RAISE(ABORT,'bad second fact'); END""");
            }
            var session = engine.session("warehouse", Access.full());
            var writer = session.bind(TYPE);
            var bad = submit(writer, "bad");
            var good = submit(writer, "good");
            assertEquals(FAILED, bad.get(5, TimeUnit.SECONDS));
            assertEquals(COMMITTED, good.get(5, TimeUnit.SECONDS));
            assertEquals(1, engine.health().failed());
            assertEquals("bad", engine.health().writeProblems().get("warehouse").lastEventId());
            assertEquals(1, engine.health().committed());
            assertTrue(engine.health().retries() > 0);
            assertTrue(engine.health().accepting());
            var page = session.readerFor(Access.full()).find(Query.all()).toCompletableFuture().get(5, TimeUnit.SECONDS);
            assertEquals(1, page.events().size());
            assertEquals("good", page.events().getFirst().event().key().eventId());
            assertEquals(2, page.events().getFirst().event().facts().size());
        }
    }
}
