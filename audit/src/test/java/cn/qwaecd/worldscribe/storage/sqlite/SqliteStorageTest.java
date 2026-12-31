package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static cn.qwaecd.worldscribe.api.CommitResult.*;
import static org.junit.jupiter.api.Assertions.*;

class SqliteStorageTest {
    private static final String WORLD = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final Position A = Position.world(WORLD, 120, 70, -8);
    private static final Position B = new Position(WORLD, "test:plot_v1", "ship", 3, 1, -2);
    private static final Position OTHER = Position.world(NETHER, A.x(), A.y(), A.z());
    private static final TypeDef TYPE = new TypeDef("warehouse:transfer", 1, "仓储搬运",
            List.of("audit:item", "audit:transfer"), "件");
    private static final Resource IRON = new Resource("item", "minecraft:iron_ingot", "std");
    private static final Ref MACHINE = new Ref("machine", "sorter-42", "test:sorter", OTHER);

    @TempDir Path dir;

    private Path file() {
        return dir.resolve("测试 world.db");
    }

    private SqliteStorage open() throws Exception {
        SqliteStorage storage = new SqliteStorage(file());
        storage.register(List.of(TYPE));
        return storage;
    }

    private static Target target(Position cell) {
        return Target.of(Ref.block(cell, "minecraft:chest"), "test:inventory");
    }

    private static Draft draft(String id, long time) {
        return Draft.at(id, Instant.ofEpochMilli(time)).sourceMod("warehouse");
    }

    private static AuditEvent transfer(String id, long time) {
        return draft(id, time)
                .correlationId("job").parent(new EventKey("save", "test", "parent"))
                .payload(new Payload("warehouse:route", 1, new byte[]{0, 1, -1}))
                .executor(MACHINE, Evidence.DIRECT)
                .role(new Role("owner", Ref.player("P"), Evidence.DIRECT, MACHINE))
                .role(new Role("initiator", Ref.player("Q"), Evidence.INFERRED, null))
                .add(new Fact(target(B), Basis.BEFORE_AFTER, new Amount(IRON, "item", 12, Measure.STOCK, 0), A))
                .add(new Fact(target(A), Basis.BEFORE_AFTER, new Amount(IRON, "item", -12, Measure.STOCK, 0), null))
                .snapshot("save", "collector", TYPE);
    }

    private static AuditEvent state(String id, String scope, Position pos) {
        return draft(id, 100).executor(Ref.player("P"), Evidence.DIRECT)
                .add(Fact.block(pos, "minecraft:stone", "minecraft:stone", "minecraft:air"))
                .snapshot(scope, "collector", TYPE);
    }

    private static List<String> find(SqliteStorage storage, Query query) throws SQLException {
        return storage.find("save", query).events().stream().map(view -> view.event().key().eventId()).toList();
    }

    @Test
    void atomicRollbackIncludesDirectoriesSamplesAndPriorFacts() throws Exception {
        AuditEvent event = transfer("transfer", 100);
        try (var storage = open(); var db = new Database(file(), false)) {
            db.exec("""
                    CREATE TRIGGER bad_second BEFORE INSERT ON fact WHEN NEW.ordinal=1
                    BEGIN SELECT RAISE(ABORT,'bad fact'); END""");
            assertThrows(SQLException.class, () -> storage.write(List.of(event)));
            assertEquals(Optional.empty(), storage.verify(event));
            for (String table : List.of("event", "role", "fact", "space", "world_sample")) {
                assertEquals(0L, db.scalar("SELECT count(*) FROM " + table), table);
            }
            db.exec("DROP TRIGGER bad_second");
            assertEquals(List.of(COMMITTED, ALREADY_COMMITTED), storage.write(List.of(event, event)));
            assertEquals(1L, db.scalar("SELECT count(*) FROM world_sample"));
            assertEquals(2L, db.scalar("SELECT count(*) FROM fact"));
            assertEquals(3L, db.scalar("SELECT count(*) FROM role"));
        }
    }

    @Test
    void exactLogicalIdentitySurvivesRestartAndRejectsContentConflict() throws Exception {
        var event = transfer("move", 100);
        var payloadChange = new AuditEvent(event.key(), event.type(), event.sourceMod(), event.occurredMillis(),
                event.correlationId(), event.parent(), null, event.roles(), event.facts(),
                new Payload("warehouse:route", 1, new byte[]{0, 1, 2}));
        try (var storage = open()) {
            assertEquals(List.of(COMMITTED), storage.write(List.of(event)));
        }
        try (var storage = open()) {
            assertEquals(Optional.of(ALREADY_COMMITTED), storage.verify(transfer("move", 100)));
            assertEquals(Optional.of(CONFLICT), storage.verify(payloadChange));
            assertEquals(List.of(ALREADY_COMMITTED, CONFLICT, CONFLICT),
                    storage.write(List.of(transfer("move", 100), transfer("move", 101), payloadChange)));
            TypeDef incompatible = new TypeDef(TYPE.key(), TYPE.revision(), TYPE.fallbackName(), TYPE.tags(), "箱");
            assertThrows(SQLException.class, () -> storage.register(List.of(incompatible)));
            assertEquals(event, storage.find("save", Query.all()).events().getFirst().event());
        }
    }

    @Test
    void allTargetFiltersMustMatchTheSameFact() throws Exception {
        try (var storage = open()) {
            var event = transfer("move", 100);
            storage.write(List.of(event));
            var query = Query.at(A).actor("executor", "sorter-42").tag("audit:item")
                    .source("warehouse").type(TYPE.key(), 1).range(100L, 101L).key(event.key());
            assertEquals(List.of("move"), find(storage, query.resource(IRON.key(), Direction.NEGATIVE)));
            assertEquals(List.of(), find(storage, query.resource(IRON.key(), Direction.POSITIVE)));
            assertEquals(List.of(), find(storage, query.resource("minecraft:copper_ingot", Direction.NEGATIVE)));
            assertEquals(List.of(), find(storage, query.type(TYPE.key(), 2)));
            assertEquals(List.of(), find(storage, query.tag("audit:other")));
            assertEquals(List.of(), find(storage, query.source("other")));
            assertEquals(List.of(), find(storage, query.range(null, 100L)));
            assertEquals(List.of(), find(storage, query.actor("executor", "P")));
            assertEquals(List.of(), find(storage, query.actor("executor", "player", "sorter-42")));
            assertEquals(List.of("move"), find(storage, query.actor("executor", "machine", "sorter-42")));
            assertEquals(List.of(), find(storage, query.actor("initiator", "Q")));
            assertEquals(List.of("move"), find(storage, Query.all().actor("owner", "P")));
            assertEquals(List.of("move"), find(storage, Query.at(B).resource(IRON.key(), Direction.POSITIVE)));
            assertEquals(List.of(1), storage.find("save", query).events().getFirst().matchedFactOrdinals());
            Page incident = storage.find("save", Query.incidentAt(A));
            assertEquals(1, incident.events().size());
            assertEquals(List.of(0, 1), incident.events().getFirst().matchedFactOrdinals());
            assertEquals(List.of(0), storage.find("save", Query.incidentAt(A).resource(IRON.key(), Direction.POSITIVE))
                    .events().getFirst().matchedFactOrdinals());
        }
    }

    @Test
    void typeGroupsAndTargetKindsApplyBeforePagingAndKeepOnlyMatchingOrdinals() throws Exception {
        var placement = new TypeDef("test:place", 1, "放置", List.of(), null);
        var placed = draft("place", 1).add(Fact.block(A, "test:chest", "air", "chest"))
                .snapshot("save", "test", placement);
        var entity = Fact.occurrence(Target.of(new Ref("entity", "pig", null, A), "test:edit"), Basis.CONFIRMED);
        var mixed = draft("mixed", 4).add(entity).add(Fact.occurrence(target(A), Basis.CONFIRMED))
                .snapshot("save", "test", TYPE);
        var unrelated = draft("other", 5).add(entity).snapshot("save", "test", TYPE);
        try (var storage = open()) {
            storage.register(List.of(placement));
            storage.write(List.of(placed, transfer("a", 2), transfer("b", 3), mixed, unrelated));
            var types = Set.of(placement.key(), "test:break");
            var point = Query.at(A).objectKind("block").limit(1);
            var left = point.typeGroup(types, false);
            var right = point.typeGroup(types, true).tag("audit:item");
            assertEquals(List.of("place"), find(storage, left));
            assertNull(storage.find("save", left).next());
            var page = storage.find("save", right);
            assertEquals(List.of(new EventView(mixed, List.of(1))), page.events());
            assertEquals(List.of("b"), find(storage, right.after(page.next())));
            assertEquals(List.of("other", "mixed"), find(storage, Query.all().objectKind("entity")));
            assertEquals(List.of(), find(storage, left.type(TYPE.key())));
            assertEquals(List.of("b"), find(storage, right.resource(IRON.key(), Direction.NEGATIVE)));
        }
    }

    @Test
    void statesOccurrencesAmountsAndSubjectsRoundTripWithoutFakePositions() throws Exception {
        var member = new Target(new Ref("claim", "C7", null, null), "test:permission", Ref.player("M"), "north");
        var event = draft("change", 100).executor(Ref.player("P"), Evidence.DIRECT)
                .add(Fact.state(member, Value.ABSENT, Value.of("guest"), Basis.BEFORE_AFTER))
                .add(Fact.state(member, Value.UNKNOWN, Value.of(99), Basis.CONFIRMED))
                .add(Fact.occurrence(target(A), Basis.CONFIRMED))
                .add(Fact.amount(target(B), IRON, "item", 12, Measure.HANDLED, Basis.INTERFACE_RESULT))
                .snapshot("save", "collector", TYPE);
        try (var storage = open()) {
            storage.write(List.of(event));
            var query = Query.all().object("C7").subject("M").actor("executor", "P");
            assertEquals(List.of(new EventView(event, List.of(0, 1))), storage.find("save", query).events());
            assertEquals(List.of(), find(storage, query.actor("executor", "M")));
            assertEquals(List.of(), find(storage, query.resource(IRON.key(), Direction.POSITIVE)));
            assertEquals(List.of(), find(storage, query.dimensions(Set.of(WORLD))));
            assertEquals(List.of(3), storage.find("save", Query.all().resource(IRON.key(), Direction.POSITIVE))
                    .events().getFirst().matchedFactOrdinals());
        }
    }

    @Test
    void permissionsAreAppliedToRolesTheirRelationsAndSubjectsBeforePaging() throws Exception {
        Target hidden = target(A).subject(MACHINE);
        var event = draft("hidden", 110).add(Fact.occurrence(hidden, Basis.CONFIRMED))
                .snapshot("save", "collector", TYPE);
        try (var storage = open()) {
            storage.write(List.of(transfer("move", 100), event));
            Query visible = Query.all().dimensions(Set.of(WORLD)).limit(1);
            assertEquals(List.of("move"), find(storage, visible));
            assertNull(storage.find("save", visible).next());
            assertEquals(List.of(), find(storage, visible.actor("executor", "sorter-42")));
            assertEquals(List.of(), find(storage, visible.actor("owner", "P")));
            assertEquals(List.of(), find(storage, visible.subject("sorter-42")));
            assertEquals(List.of(), find(storage, visible.dimensions(Set.of(NETHER))));
            assertEquals(List.of(), find(storage, Query.at(A).dimensions(Set.of())));
        }
    }

    @Test
    void stablePaginationSkipsLaterInsertsIncludingBackfilledTimestamps() throws Exception {
        try (var storage = open()) {
            var initial = IntStream.range(0, 49).mapToObj(i -> transfer("e" + i, 100 + i / 8)).toList();
            storage.write(initial);
            List<String> ids = new ArrayList<>();
            var query = Query.incidentAt(A).limit(7);
            Page page = storage.find("save", query);
            assertEquals(7, page.events().size());
            storage.write(List.of(transfer("new", 200), transfer("backfill", 100), transfer("late", 103)));
            while (true) {
                for (var view : page.events()) ids.add(view.event().key().eventId());
                if (page.next() == null) break;
                page = storage.find("save", query.after(page.next()));
            }
            Collections.reverse(ids);
            assertEquals(initial.stream().map(e -> e.key().eventId()).toList(), ids);
            assertEquals("new", find(storage, query).getFirst());
        }
    }

    @Test
    void cellsAndScopesAreIsolatedAndMissesDoNotCreateDirectories() throws Exception {
        try (var storage = open(); var db = new Database(file(), true)) {
            storage.write(List.of(state("first", "save", A), state("second", "save", OTHER), state("third", "branch", A)));
            assertEquals(List.of("first"), find(storage, Query.at(A)));
            assertEquals(List.of("second"), find(storage, Query.at(OTHER)));
            assertEquals(List.of(), find(storage, Query.at(B)));
            assertEquals(List.of(), find(storage, Query.at(A).key(new EventKey("branch", "collector", "third"))));
            assertEquals(0L, db.scalar("SELECT count(*) FROM world_sample"));
            assertEquals(3L, db.scalar("SELECT count(*) FROM space"));
            assertEquals(0L, db.scalar("SELECT count(*) FROM fact WHERE space_id IS NULL"));
        }
    }

    @Test
    void wholeEventRetentionPreservesSurvivingSpaceMappings() throws Exception {
        try (var storage = open()) {
            storage.write(List.of(transfer("old", 10), transfer("new", 20), state("other", "branch", A)));
            assertEquals(1, storage.purge("save", 20));
            assertEquals(List.of("new"), find(storage, Query.incidentAt(A)));
            assertEquals(1, storage.find("branch", Query.at(A)).events().size());
            try (var db = new Database(file(), true)) {
                assertEquals(2L, db.scalar("SELECT count(*) FROM event"));
                assertEquals(3L, db.scalar("SELECT count(*) FROM fact"));
                assertEquals(1L, db.scalar("SELECT count(*) FROM world_sample"));
                assertEquals(4L, db.scalar("SELECT count(*) FROM role"));
                assertNull(db.scalar("PRAGMA foreign_key_check"));
            }
        }
    }

    @Test
    void pointQueryUsesOrderedIndexForHotSparseAndMissingCells() throws Exception {
        try (var storage = open()) {
            storage.write(IntStream.range(0, 300).mapToObj(i -> state("e" + i, "save", A)).toList());
            Position sparse = Position.world(WORLD, 123, 4, 5);
            Position missing = Position.world(WORLD, 345, 6, 7);
            storage.write(List.of(state("e", "save", sparse)));
            try (var db = new Database(file(), true)) {
                for (Position pos : List.of(A, sparse, missing)) {
                    var plan = Search.page("save", Query.at(pos), EventWriter.spaceId(db, "save", pos), 1000);
                    List<String> steps = new ArrayList<>();
                    try (var rows = db.query("EXPLAIN QUERY PLAN " + plan.sql(), plan.args())) {
                        while (rows.next()) steps.add(rows.getString("detail"));
                    }
                    assertTrue(steps.stream().anyMatch(s -> s.contains("SEARCH f") && s.contains("fact_position")), steps.toString());
                    assertFalse(steps.stream().anyMatch(s -> s.contains("ORDER BY")), steps.toString());
                }
            }
            assertEquals(20, find(storage, Query.at(A)).size());
            assertEquals(1, find(storage, Query.at(sparse)).size());
            assertEquals(0, find(storage, Query.at(missing)).size());
        }
    }

    @Test
    void v2UpgradeAddsSparseAggregationMetadataAndVerifiesItOnRetry() throws Exception {
        var old = transfer("before", 8);
        try (var storage = open()) {
            storage.write(List.of(old));
        }
        try (var db = new Database(file(), false)) {
            db.exec("DROP TABLE aggregation");
            db.exec("PRAGMA user_version = 2");
        }
        var batch = draft("after", 100).add(Fact.amount(target(A), IRON, "item", -128, Measure.STOCK, Basis.BEFORE_AFTER));
        var event = batch.aggregateSince(Instant.ofEpochMilli(50), 2).snapshot("save", "collector", TYPE);
        try (var storage = open()) {
            assertEquals(old, storage.find("save", Query.at(A)).events().getFirst().event());
            assertEquals(List.of(COMMITTED), storage.write(List.of(event)));
        }
        try (var storage = open(); var db = new Database(file(), true)) {
            assertEquals(3L, db.scalar("PRAGMA user_version"));
            assertEquals(1L, db.scalar("SELECT count(*) FROM aggregation"));
            assertEquals(event, storage.find("save", Query.at(A)).events().getFirst().event());
            assertEquals(List.of(ALREADY_COMMITTED), storage.write(List.of(event)));
            var changed = batch.aggregateSince(Instant.ofEpochMilli(50), 3).snapshot("save", "collector", TYPE);
            assertEquals(List.of(CONFLICT), storage.write(List.of(changed)));
        }
        try (var files = Files.list(dir);
             var db = new Database(files.filter(p -> p.getFileName().toString().contains(".pre-v3-"))
                     .findFirst().orElseThrow(), true)) {
            assertEquals(2L, db.scalar("PRAGMA user_version"));
            assertEquals(1L, db.scalar("SELECT count(*) FROM event"));
        }
    }

    @Test
    void migrationRollbackAndBackupPreserveHistory() throws Exception {
        try (var db = new Database(file(), false);
             var snapshot = getClass().getResourceAsStream("/worldscribe/history-v1.sql")) {
            assertNotNull(snapshot);
            for (String statement : new String(snapshot.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                if (!statement.isBlank()) db.exec(statement);
            }
            db.exec("CREATE INDEX fact_subject ON event(seq)"); // deliberate name collision halfway through v2
        }
        SQLException failure = assertThrows(SQLException.class, () -> new SqliteStorage(file()));
        assertTrue(failure.getMessage().contains("backup"), failure.toString());
        Path backup;
        try (var files = Files.list(dir)) {
            backup = files.filter(p -> p.getFileName().toString().contains(".pre-v")).findFirst().orElseThrow();
        }
        for (Path source : List.of(file(), backup)) {
            try (var db = new Database(source, true)) {
                assertEquals(1L, db.scalar("PRAGMA user_version"));
                assertEquals(0L, db.scalar("SELECT count(*) FROM sqlite_schema WHERE name='event_time'"));
                assertEquals(2L, db.scalar("SELECT count(*) FROM fact"));
            }
        }
        Path restored = Files.copy(backup, dir.resolve("restored.db"));
        try (var db = new Database(restored, false)) {
            db.exec("DROP INDEX fact_subject");
        }
        try (var storage = new SqliteStorage(restored); var db = new Database(restored, true)) {
            assertEquals(Schema.VERSION, db.scalar("PRAGMA user_version"));
            assertEquals(transfer("old", 10), storage.find("save", Query.at(A)).events().getFirst().event());
        }
    }

    @Test
    void startupRefusesForeignNewerAndIncompleteSchemas() throws Exception {
        Path foreign = dir.resolve("other.db");
        try (var db = new Database(foreign, false)) {
            db.exec("CREATE TABLE other_app(id INTEGER PRIMARY KEY)");
        }
        assertThrows(SQLException.class, () -> new SqliteStorage(foreign));
        try (var storage = open()) {
            storage.write(List.of(transfer("move", 10)));
        }
        try (var db = new Database(file(), false)) {
            db.exec("PRAGMA user_version = 999");
        }
        assertThrows(SQLException.class, () -> new SqliteStorage(file()));
        try (var db = new Database(file(), false)) {
            assertEquals(999L, db.scalar("PRAGMA user_version"));
            db.exec("PRAGMA user_version = " + Schema.VERSION);
            db.exec("ALTER TABLE fact RENAME TO incomplete");
        }
        assertThrows(SQLException.class, () -> new SqliteStorage(file()));
    }

    @Test
    void aSecondJvmCanReadHistoricalDefinitionsWithNoProducerRegistration() throws Exception {
        try (var storage = open()) {
            storage.write(List.of(transfer("old", 10)));
        }
        String classpath = String.join(File.pathSeparator, location(HistoryProbe.class),
                location(SqliteStorage.class), location(org.sqlite.JDBC.class));
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Process process = new ProcessBuilder(java.toString(), "-cp", classpath,
                HistoryProbe.class.getName(), file().toString()).inheritIO().start();
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue());
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    private static String location(Class<?> type) throws Exception {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    }
}
