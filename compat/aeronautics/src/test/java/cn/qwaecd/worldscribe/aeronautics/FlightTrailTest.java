package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.Basis;
import cn.qwaecd.worldscribe.api.Position;
import cn.qwaecd.worldscribe.api.State;
import cn.qwaecd.worldscribe.api.Value;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static cn.qwaecd.worldscribe.aeronautics.FlightTrail.*;
import static org.junit.jupiter.api.Assertions.*;

class FlightTrailTest {
    private static final UUID SHIP = UUID.randomUUID();
    private static final String DIM = "minecraft:overworld";
    private static final Sample INITIAL = new Sample(cell(DIM, -0.5, 20.4, 3.9), Instant.ofEpochSecond(100));
    private static final Sample LATER = new Sample(cell(DIM, -2.5, 22.0, 3.0), Instant.ofEpochSecond(200));

    @Test void rejectsNonFiniteAndOutOfBoundsPositions() {
        assertEquals(Position.world(DIM, -1, 20, 3), INITIAL.world());
        assertNull(cell(DIM, 1, Double.NaN, 1));
        assertNull(cell(DIM, 1, 1, Double.POSITIVE_INFINITY));
        assertNull(cell(DIM, Integer.MAX_VALUE + 1.0, 0, 1));
        assertNull(cell(DIM, Integer.MIN_VALUE - 0.1, 1, 1));
    }

    @Test void noSyntheticTripForStationaryUnloadedOrCrossDimensionShips() {
        assertNull(move(SHIP, null, INITIAL));
        assertNull(move(SHIP, INITIAL, new Sample(INITIAL.world(), LATER.time())));
        assertNull(move(SHIP, LATER, INITIAL));
        assertNull(move(SHIP, INITIAL, new Sample(cell("minecraft:the_end", 5, 3, 7), LATER.time())));
    }

    @Test void movementIsAnIntervalObservationAndNeverBlamesADriver() {
        var event = move(SHIP, INITIAL, LATER).snapshot("world", AirAudit.ID, ShipActionsTest.type(ShipChange.TRAIL));
        assertEquals(INITIAL.time().toEpochMilli(), event.observationStartMillis());
        assertEquals(LATER.time().toEpochMilli(), event.occurredMillis());
        assertTrue(event.roles().isEmpty());
        var fact = event.facts().getFirst();
        assertEquals(Basis.OBSERVATION, fact.basis());
        assertNull(fact.worldSample());
        assertEquals(LATER.world(), fact.target().object().position());
        assertEquals(SHIP.toString(), fact.target().object().id());
        assertEquals(new State(Value.of("(-1,20,3)"), Value.of("(-3,22,3)")), fact.change());
    }
}
