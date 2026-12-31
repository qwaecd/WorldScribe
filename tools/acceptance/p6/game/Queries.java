package p6game;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Loaded only on an audited server. Queries are concurrent, never joined on the server thread. */
final class Queries {
    private static final ConcurrentLinkedQueue<String> results = new ConcurrentLinkedQueue<>();

    static String status(MinecraftServer server) {
        var root = server.getWorldPath(LevelResource.ROOT).resolve("worldscribe");
        return ServerAudits.status(server) + " db=" + root.resolve("events.db").toFile().length()
                + " wal=" + root.resolve("events.db-wal").toFile().length();
    }

    static void run(MinecraftServer server, int tick, String ship) {
        var reader = ServerAudits.current(server).session().readerFor(Access.full());
        var tests = Map.of(
                "hot", Query.at(Position.world("minecraft:overworld", 8, -60, 8)),
                "sparse", Query.at(Position.world("minecraft:overworld", 4, -60, 4)),
                "nether", Query.at(Position.world("minecraft:the_nether", 8, -60, 8)),
                "local", Query.at(new Position("minecraft:overworld", "ws_sable:plot_center_v1", ship, 0, 0, 0)),
                "range", Query.all().range(0L, System.currentTimeMillis() + 1));
        tests.forEach((name, q) -> {
            long start = System.nanoTime();
            reader.find(q).whenComplete((page, error) -> results.add("Q " + tick + " " + name + " "
                    + (System.nanoTime() - start) + " " + (error == null ? page.events().size() : error)));
        });
    }

    static void dump() {
        results.forEach(s -> System.out.println("P6 " + s));
        Metrics.batches.forEach(s -> System.out.println("P6 " + s));
    }
}
