package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class FiltersTest {
    private final Position point = Position.world("minecraft:overworld", 1, 65, -2);
    private final UUID id = UUID.randomUUID();

    @Test void recentDoesNotNeedAPointAndStillRestrictsThePlayerKind() {
        assertEquals(Query.all().limit(5), Filters.apply(Query.all(), "", n -> null));
        assertEquals(Query.all().limit(1).actor("executor", "player", id.toString()),
                Filters.apply(Query.all(), "player=AuditTester limit=1", n -> id));
    }

    @Test void offlineUuidWithMultipleCriteriaRetainsThePoint() {
        var query = Filters.apply(Query.at(point), "type=worldscribe:block_place player=" + id
                + " from=1970-01-01T00:00:01Z until=1970-01-01T00:00:02Z source=minecraft tag=ws:test", n -> null);
        assertEquals(Query.at(point).limit(5).actor("executor", "player", id.toString())
                .type("worldscribe:block_place").range(1000L, 2000L).source("minecraft").tag("ws:test"), query);
    }

    @Test void noFallbackToBroaderQuery() {
        for (String filter : List.of("player=nobody", "player=", "player=1-1-1-1-1", "typo=xxx",
                "limit=1000", "limit=10 limit=1", "from=bad", "from=2026-01-02T00:00:00Z until=2026-01-01T00:00:00Z")) {
            assertThrows(IllegalArgumentException.class, () -> Filters.apply(Query.all(), filter, n -> null), filter);
        }
    }

    @Test void incidentAndLocalQueriesKeepTheirModeAndHistoricalMetadata() {
        var local = new Position(point.dimension(), "test:ship", "A", 4, 5, 6);
        for (var start : List.of(Query.incidentAt(point), Query.at(local))) {
            assertEquals(start.limit(5).tag("worldscribe:block_setting"),
                    Filters.apply(start, "tag=worldscribe:block_setting", n -> null));
        }
        var type = new TypeDef("test:rate", 1, "转速", List.of(), "RPM");
        var fact = Fact.state(Target.of(Ref.block(local, "test:motor"), type.key()),
                Value.of(42), Value.of(99), Basis.BEFORE_AFTER);
        var event = Draft.at("a", Instant.EPOCH).add(fact).add(fact.withWorldSample(point))
                .snapshot("save", "test", type);
        var lines = HistoryText.render(new EventView(event, List.of(1)), true);
        assertTrue(lines.getFirst().contains("转速"));
        assertTrue(lines.get(1).contains("无事发地样本"));
        assertTrue(lines.get(2).contains("test:ship/A (4,5,6)"));
        assertTrue(lines.get(2).contains("事发地 minecraft:overworld (1,65,-2)"));
        assertTrue(lines.get(2).endsWith("42 → 99 RPM"));
    }

    @Test void summaryShowsTheMatchedHalfOfTheDoorAndDetailsShowBoth() {
        var type = new TypeDef("worldscribe:block_place", 1, "放置", List.of(), null);
        var event = Draft.at("action", Instant.EPOCH)
                .add(Fact.block(point, "minecraft:oak_door", "air", "lower"))
                .add(Fact.block(Position.world(point.dimension(), 1, 66, -2), "minecraft:oak_door", "air", "upper"))
                .snapshot("save", "worldscribe", type);
        var view = new EventView(event, List.of(1));
        assertTrue(HistoryText.render(view, false).getFirst().contains("upper"));
        assertFalse(HistoryText.render(view, false).getFirst().contains("lower"));
        assertEquals(3, HistoryText.render(view, true).size());
    }
}
