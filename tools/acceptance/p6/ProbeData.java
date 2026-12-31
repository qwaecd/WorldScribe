package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.core.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.BitSet;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Rebuild exactly the same expected events outside the writer process, including both inventory endpoints. */
final class ProbeData {
    enum Mode { GROUND, LOCAL, SAMPLED }
    static final String SCOPE = id(101);
    static final String WORLD = "minecraft:overworld";
    static final String NETHER = "minecraft:the_nether";
    static final long START = 1_750_000_000_000L;
    static final String PLAYER = id(42);
    static final TypeDef PLACE = new TypeDef("worldscribe:block_place", 1, "放置", List.of(), null);
    static final TypeDef STOCK = new TypeDef("worldscribe:container", 1, "容器存取", List.of(), null);
    static final TypeDef DRILL = new TypeDef("ws_create:machine_break", 1, "机械破坏", List.of(), null);
    static final Resource IRON = new Resource("item", "minecraft:iron_ingot", null);

    static Path folder(String name) throws Exception {
        var root = Files.createDirectories(Path.of("temp", "p6")).toAbsolutePath();
        var path = Files.createTempDirectory(root, name + "-");
        System.out.println("Evidence: " + path);
        return path;
    }

    static String id(int n) {
        var random = new SplittableRandom(n);
        return new UUID(random.nextLong(), random.nextLong()).toString();
    }

    static Registry registry() {
        var registry = new Registry();
        registry.define("worldscribe", PLACE);
        registry.define("worldscribe", STOCK);
        registry.define("ws_create", DRILL);
        return registry;
    }

    static TypeDef type(int i) {
        return switch (i % 4) {
            case 0 -> STOCK;
            case 1 -> DRILL;
            default -> PLACE;
        };
    }

    static String producer(int i) {
        return type(i) == DRILL ? "ws_create" : "worldscribe";
    }

    static AuditWriter[] writers(AuditEngine engine) {
        var main = engine.session("worldscribe");
        return new AuditWriter[]{main.bind(STOCK), engine.session("ws_create").bind(DRILL),
                main.bind(PLACE), main.bind(PLACE)};
    }

    // One hot cell in each dimension, unique cold cells, 20 ships.
    static Position cell(Mode mode, int i, int offset) {
        String dim = i % 16 == 2 ? NETHER : WORLD;
        int x = i % 4 == 3 ? i : 0;
        if (mode == Mode.GROUND) return Position.world(dim, x + offset, 64, 0);
        return new Position(dim, "ws_sable:plot_center_v1", id(1000 + (i / 16) % 20), x + offset, 64, 0);
    }

    static Position sample(Mode mode, int i, int offset) {
        return mode == Mode.SAMPLED ? cell(Mode.GROUND, i, offset) : null;
    }

    static Draft draft(Mode mode, int i) {
        var a = cell(mode, i, 0);
        var draft = Draft.at(id(i + 5000), Instant.ofEpochMilli(START + i));
        if (type(i) == DRILL) {
            return draft.sourceMod("create")
                    .executor(new Ref("machine", null, "create:mechanical_drill", cell(mode, i, -1)), Evidence.DIRECT)
                    .add(Fact.block(a, "minecraft:stone", "minecraft:stone", "minecraft:air")
                            .withWorldSample(sample(mode, i, 0)));
        }
        draft.sourceMod("minecraft").executor(Ref.player(PLAYER), Evidence.DIRECT);
        if (type(i) == STOCK) {
            return draft.move(Target.of(Ref.block(a, "minecraft:chest"), "worldscribe:inventory"),
                    Target.of(Ref.block(cell(mode, i, 1), "minecraft:chest"), "worldscribe:inventory"),
                    IRON, "item", 1 + i % 63, sample(mode, i, 0), sample(mode, i, 1));
        }
        return draft.add(Fact.block(a, "minecraft:stone", "minecraft:air", "minecraft:stone")
                .withWorldSample(sample(mode, i, 0)));
    }

    static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    static void integrity(Path file) throws Exception {
        try (var db = new Database(file, true);
             var rows = db.query("PRAGMA integrity_check")) {
            check(rows.next() && "ok".equals(rows.getString(1)) && !rows.next(), "SQLite integrity");
            check(db.scalar("PRAGMA foreign_key_check") == null, "foreign keys");
        }
    }

    // A complete ordered scan checks role, source, position, values, grouping, samples and missing/duplicate IDs.
    static void verify(Path file, Mode mode, int count) throws Exception {
        verify(file, mode, count, new BitSet());
    }

    static void verify(Path file, Mode mode, int count, BitSet rejected) throws Exception {
        integrity(file);
        try (var engine = new AuditEngine(SCOPE, registry(), new SqliteStorage(file), AuditConfig.defaults())) {
            var reader = engine.session("worldscribe", Access.full()).readerFor(Access.full());
            Query query = Query.all().limit(100);
            int expected = rejected.previousClearBit(count - 1);
            while (true) {
                var page = reader.find(query).toCompletableFuture().get(15, TimeUnit.SECONDS);
                for (var row : page.events()) {
                    int i = expected;
                    check(i >= 0 && row.event().equals(draft(mode, i).snapshot(SCOPE, producer(i), type(i))),
                            "Mismatch at event " + i);
                    expected = rejected.previousClearBit(i - 1);
                }
                if (page.next() == null) break;
                query = query.after(page.next());
            }
            check(expected < 0, "Missing event " + expected);
        }
    }
}
