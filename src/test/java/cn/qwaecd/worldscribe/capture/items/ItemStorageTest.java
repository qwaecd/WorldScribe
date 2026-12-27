package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.capture.Action;
import cn.qwaecd.worldscribe.core.AuditConfig;
import cn.qwaecd.worldscribe.core.AuditEngine;
import cn.qwaecd.worldscribe.core.Registry;
import cn.qwaecd.worldscribe.storage.sqlite.SqliteStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class ItemStorageTest {
    private static final Position POINT = Position.world("minecraft:overworld", -30, 42, 17);
    private static final Resource IRON = new Resource("item", "minecraft:iron_ingot", null);

    @Test void primaryAndIncidentQueriesKeepTheSameInventoryChange(@TempDir Path test) throws Exception {
        var cell = new Position(POINT.dimension(), "ws_sable:plot_center_v1", "ship", 3, -2, 1);
        var endpoint = new ItemEndpoint(Ref.block(cell, "minecraft:chest"), POINT);
        var out = endpoint.stock(null, IRON, -17);
        var sword = new Resource("item", "minecraft:iron_sword", "damage=12");
        var in = endpoint.stock(null, sword, 1);
        assertEquals(new Amount(IRON, "item", -17, Measure.STOCK, null), out.change());
        assertEquals(Basis.BEFORE_AFTER, out.basis());

        var registry = new Registry();
        registry.define("worldscribe", Action.CONTAINER.type());
        try (var engine = new AuditEngine("world", registry, new SqliteStorage(test.resolve("audit.db")), AuditConfig.defaults())) {
            var session = engine.session("worldscribe", Access.full());
            var writer = session.bind(Action.CONTAINER.type());
            var receipt = new CompletableFuture<CommitResult>();
            var click = Draft.at("click", Instant.now()).sourceMod("minecraft")
                    .executor(Ref.player("dev"), Evidence.DIRECT).add(out).add(in);
            assertInstanceOf(Admission.Accepted.class, writer.trySubmit(click, receipt::complete));
            assertEquals(CommitResult.COMMITTED, receipt.get(5, TimeUnit.SECONDS));

            var reader = session.readerFor(Access.full());
            for (var query : List.of(Query.at(cell), Query.incidentAt(POINT))) {
                var result = reader.find(query.actor("executor", "player", "dev")).toCompletableFuture()
                        .get(5, TimeUnit.SECONDS).events();
                assertEquals(1, result.size());
                var event = result.getFirst().event();
                assertEquals(new EventKey("world", "worldscribe", "click"), event.key());
                assertEquals(List.of(out, in), event.facts());
                assertEquals("worldscribe:container", event.type().key());
            }
            assertInstanceOf(Admission.Rejected.class,
                    writer.trySubmit(Draft.at("zero", Instant.now()).add(endpoint.stock(null, IRON, 0))));
        }
    }

    @Test void tossAndPickupAreHandledQuantitiesWithoutInventedStockOrOppositeEndpoint() {
        var dropped = new ItemEndpoint(new Ref("entity", "dropped", "minecraft:item", POINT), null);
        var toss = dropped.transfer(IRON, -11);
        var pickup = dropped.transfer(IRON, 4);
        assertEquals(new Amount(IRON, "item", -11, Measure.HANDLED, null), toss.change());
        assertEquals(new Amount(IRON, "item", 4, Measure.HANDLED, null), pickup.change());
        assertEquals("dropped", pickup.target().object().id());
        assertEquals(Basis.CONFIRMED, toss.basis());
        assertNull(pickup.worldSample());
    }

    @Test void equipmentSlotRemovalAndRotationKeepDistinctMeanings() {
        var stand = new ItemEndpoint(new Ref("entity", "stand", "minecraft:armor_stand", POINT), null);
        var helmet = Value.of("minecraft:iron_helmet × 1");
        Fact take = stand.equipment("head", helmet, Value.ABSENT);
        assertEquals(new State(helmet, Value.ABSENT), take.change());
        assertEquals("head", take.target().part());
        var frame = new ItemEndpoint(new Ref("entity", "frame", "minecraft:glow_item_frame", POINT), null);
        Fact wrap = frame.equipment("rotation", Value.of(7), Value.of(0));
        assertEquals(new State(Value.of(7), Value.of(0)), wrap.change());
        assertEquals("rotation", wrap.target().part());
    }
}
