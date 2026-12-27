package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ChangesTest {
    private static final String DIM = "minecraft:overworld";
    private static final Position LOCAL = new Position(DIM, "ws_sable:plot_center_v1", "ship", 3, 1, 6);
    private static final Position SAMPLE = Position.world(DIM, -239, -59, 224);
    private static final Ref PLAYER = Ref.player("player-id");
    private static final Ref LINK = Ref.block(LOCAL, "create:redstone_link");

    private static AuditEvent freeze(Ref actor, List<Fact> facts) {
        return Changes.draft(actor, facts).snapshot("scope", "ws_create",
                new TypeDef("ws_create:test", 1, "test", List.of(), null));
    }

    @Test void ignoresUnchangedAndUnavailableSettings() {
        var settings = Map.of("link_mode", "receiver", "frequency", "minecraft:stone / empty");
        assertTrue(Changes.settings(LINK, SAMPLE, settings, settings).isEmpty());
        assertTrue(Changes.settings(LINK, SAMPLE, settings, Map.of()).isEmpty());
        assertTrue(Changes.settings(LINK, SAMPLE, Map.of(), settings).isEmpty());
    }

    @Test void orderedLinkPairRemainsOneFactOnTheShip() {
        var changes = Changes.settings(LINK, SAMPLE, Map.of("frequency", "a / b", "link_mode", "receiver"),
                Map.of("frequency", "b / a", "link_mode", "receiver"));
        var event = freeze(PLAYER, changes);
        assertEquals("create", event.sourceMod());
        assertEquals(List.of(new Role("executor", PLAYER, Evidence.DIRECT, null)), event.roles());
        assertEquals(1, event.facts().size());
        var fact = event.facts().getFirst();
        assertEquals(LINK, fact.target().object());
        assertEquals("ws_create:frequency", fact.target().facet());
        assertEquals(SAMPLE, fact.worldSample());
        assertEquals(new State(Value.of("frequency=a / b"), Value.of("frequency=b / a")), fact.change());
    }

    @Test void groupsChangedTunnelCellsAndDifferentFieldsWithoutUnchangedNeighbours() {
        var changes = new ArrayList<Fact>();
        for (int i = 0; i < 3; i++) {
            var cell = Position.world(DIM, i, 4, 0);
            var tunnel = Ref.block(cell, "create:brass_tunnel");
            var old = Map.of("filter_west", "empty", "mode", "SPLIT");
            var next = Map.of("filter_west", i == 0 ? "minecraft:coal" : "empty",
                    "mode", i == 2 ? "SPLIT" : "ROUND_ROBIN");
            changes.addAll(Changes.settings(tunnel, null, old, next));
        }
        var event = freeze(PLAYER, changes);
        assertEquals(3, event.facts().size());
        assertEquals(2, event.facts().stream().map(f -> f.target().object()).distinct().count());
        assertTrue(event.facts().stream().allMatch(f -> f.worldSample() == null));
        assertEquals(1, event.roles().size());
    }

    @Test void machineNeverBecomesOwnerAndAnUnknownActorStaysUnknown() {
        var machine = new Ref("machine", null, "create:deployer", Position.world(DIM, 0, 64, 1));
        var fact = Changes.block(new BlockLocation(LOCAL, SAMPLE), "minecraft:dirt", "minecraft:air", "minecraft:dirt");
        var event = freeze(machine, List.of(fact));
        assertEquals(List.of(new Role("executor", machine, Evidence.DIRECT, null)), event.roles());
        assertNull(event.roles().getFirst().who().id());
        assertEquals(LOCAL, fact.target().object().position());
        assertEquals(SAMPLE, fact.worldSample());
        assertTrue(freeze(null, List.of(fact)).roles().isEmpty());
    }

    @Test void presenceEventsHaveOppositeTransitionsAndPersistentObjectIds() {
        var location = new BlockLocation(LOCAL, SAMPLE);
        var added = Changes.presence(location, "glue", "entity-1", "create:super_glue", "glue", true);
        var removed = Changes.presence(location, "glue", "entity-1", "create:super_glue", "glue", false);
        assertEquals(added.target(), removed.target());
        assertEquals("entity-1", removed.target().object().id());
        assertEquals(new State(Value.ABSENT, Value.of("glue")), added.change());
        assertEquals(new State(Value.of("glue"), Value.ABSENT), removed.change());
        assertEquals(SAMPLE, removed.worldSample());
    }

    @Test void trainSettingsUseTrainIdentityWithoutBorrowingPlayerPosition() {
        var train = new Ref("train", "train-uuid", "create:train", null);
        var facts = Changes.settings(train, null, Map.of("train_name", "old", "map_color", "0"),
                Map.of("train_name", "new", "map_color", "3"));
        var event = freeze(PLAYER, facts);
        assertEquals(2, event.facts().size());
        assertTrue(event.facts().stream().allMatch(f -> f.target().object().equals(train)));
        assertNotEquals(event.key(), freeze(PLAYER, facts).key());
    }
}
