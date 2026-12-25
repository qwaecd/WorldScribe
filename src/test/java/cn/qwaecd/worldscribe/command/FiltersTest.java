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
        assertEquals(Query.all().limit(5), Filters.apply(null, "", n -> null));
        assertEquals(Query.all().limit(1).actor("executor", "player", id.toString()),
                Filters.apply(null, "player=AuditTester limit=1", n -> id));
    }

    @Test void offlineUuidWithMultipleCriteriaRetainsThePoint() {
        var query = Filters.apply(point, "type=worldscribe:block_place player=" + id
                + " from=1970-01-01T00:00:01Z until=1970-01-01T00:00:02Z source=minecraft tag=ws:test", n -> null);
        assertEquals(Query.at(point).limit(5).actor("executor", "player", id.toString())
                .type("worldscribe:block_place").range(1000L, 2000L).source("minecraft").tag("ws:test"), query);
    }

    @Test void noFallbackToBroaderQuery() {
        for (String filter : List.of("player=nobody", "player=", "player=1-1-1-1-1", "typo=xxx",
                "limit=1000", "limit=10 limit=1", "from=bad", "from=2026-01-02T00:00:00Z until=2026-01-01T00:00:00Z")) {
            assertThrows(IllegalArgumentException.class, () -> Filters.apply(null, filter, n -> null), filter);
        }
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
