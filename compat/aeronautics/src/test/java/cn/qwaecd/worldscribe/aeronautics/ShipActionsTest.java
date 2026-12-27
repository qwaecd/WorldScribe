package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static cn.qwaecd.worldscribe.aeronautics.ShipChange.*;
import static org.junit.jupiter.api.Assertions.*;

class ShipActionsTest {
    private static final String DIM = "minecraft:overworld";
    private static final Position WORLD = Position.world(DIM, -12, 82, 13);
    private static final Position FIRST = new Position(DIM, "ws_sable:plot_center_v1", "ship-a", 0, 1, 2);
    private static final Position SECOND = new Position(DIM, "ws_sable:plot_center_v1", "ship-b", 2, 0, 0);

    @Test void classifiesActualMovesAndRejectsUnrelatedOrSameSpaceCalls() {
        assertEquals(ASSEMBLE, transition(WORLD, FIRST, true));
        assertEquals(DISASSEMBLE, transition(FIRST, WORLD, false));
        assertEquals(SPLIT, transition(FIRST, SECOND, true));
        assertEquals(MERGE, transition(FIRST, SECOND, false));
        assertNull(transition(FIRST, FIRST, true));
        assertNull(transition(WORLD, FIRST, false));
        assertNull(transition(FIRST, WORLD, true));
        assertNull(transition(Position.world("minecraft:the_nether", 0, 1, 2), FIRST, true));
    }

    @Test void twoSearchableEndpointsKeepTheirOwnSamplesAndPlayer() {
        var to = new BlockLocation(SECOND, null);
        var player = UUID.randomUUID();
        var event = MERGE.moved(new BlockLocation(FIRST, WORLD), to, player)
                .snapshot("test", AirAudit.ID, type(MERGE));
        assertEquals("simulated", event.sourceMod());
        assertEquals(1, event.roles().size());
        assertEquals(Ref.player(player.toString()), event.roles().getFirst().who());
        assertEquals(Evidence.DIRECT, event.roles().getFirst().evidence());
        assertEquals(List.of(FIRST, SECOND), event.facts().stream().map(f -> f.target().object().position()).toList());
        assertEquals(WORLD, event.facts().getFirst().worldSample());
        assertNull(event.facts().getLast().worldSample());
        assertEquals(List.of("origin", "destination"), event.facts().stream().map(f -> f.target().part()).toList());
        assertTrue(event.facts().stream().allMatch(f -> f.basis() == Basis.CONFIRMED));
    }

    @Test void automatedSplitHasNoInventedExecutor() {
        var event = SPLIT.moved(new BlockLocation(FIRST, null), new BlockLocation(SECOND, null), null)
                .snapshot("test", AirAudit.ID, type(SPLIT));
        assertEquals("sable", event.sourceMod());
        assertTrue(event.roles().isEmpty());
        assertEquals("ship-a", event.facts().getFirst().target().object().id());
        assertEquals("ship-b", event.facts().getLast().target().object().id());
    }

    @Test void shipControlsRequireAnIdentifiableActorAndARealChange() {
        var cell = new BlockLocation(FIRST, WORLD);
        UUID player = UUID.randomUUID();
        assertNull(ShipControls.change(RENAME, null, cell, Value.of("a"), Value.of("b"), "simulated:nameplate"));
        assertNull(ShipControls.change(LOCK, player, cell, Value.of(false), Value.of(false), null));
        var event = ShipControls.change(LOCK, player, cell, Value.of(true), Value.of(false), null)
                .snapshot("test", AirAudit.ID, type(LOCK));
        var fact = event.facts().getFirst();
        assertEquals("ship-a", fact.target().object().id());
        assertEquals(WORLD, fact.worldSample());
        assertEquals(new State(Value.of(true), Value.of(false)), fact.change());
        assertEquals(player.toString(), event.roles().getFirst().who().id());
    }

    @Test void clearingANameplateIsAnEditAndKeepsTheActualBlock() {
        var event = ShipControls.change(RENAME, UUID.randomUUID(), new BlockLocation(FIRST, null),
                        Value.of("旧名"), Value.of(""), "simulated:white_nameplate")
                .snapshot("test", AirAudit.ID, type(RENAME));
        assertEquals(new State(Value.of("旧名"), Value.of("")), event.facts().getFirst().change());
        assertEquals("simulated:white_nameplate", event.facts().getFirst().target().object().model());
    }

    @Test void nestedAndExceptionalRequestsDoNotLeakToTheNextMove() {
        var actor = UUID.randomUUID();
        var calls = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> ShipActions.as(actor, () -> {
            calls.incrementAndGet();
            assertEquals(actor, ShipActions.issuer());
            ShipActions.as(null, () -> assertNull(ShipActions.issuer()));
            assertEquals(actor, ShipActions.issuer());
            throw new IllegalStateException("game action failed");
        }));
        assertNull(ShipActions.issuer());
        assertEquals(1, calls.get());
    }

    @Test void settingsCompareAppliedQuantityAndIgnoreIdenticalOrClampedRequests() {
        var amount = new AtomicInteger(50);
        var events = new ArrayList<List<Integer>>();
        var compare = FlightSettings.compare(amount::get, (a, b) -> events.add(List.of(a, b)));
        compare.run();
        assertTrue(events.isEmpty());
        amount.set(Math.min(6 * 25, 100));
        compare.run();
        var again = FlightSettings.compare(amount::get, (a, b) -> events.add(List.of(a, b)));
        amount.set(Math.min(9 * 25, 100));
        again.run();
        assertEquals(List.of(List.of(50, 100)), events);
    }

    static TypeDef type(ShipChange kind) {
        return new TypeDef(kind.key, 1, kind.label, List.of(), null);
    }
}
