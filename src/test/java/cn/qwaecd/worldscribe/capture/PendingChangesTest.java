package cn.qwaecd.worldscribe.capture;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

class PendingChangesTest {
    private record Change(int cell, String before, String after) {}

    private static List<Change> finish(PendingChanges<Integer, String> pending, boolean success,
                                       Function<Integer, String> read) {
        return pending.finish(success, read,
                (a, b) -> a.split(":")[0].equals(b.split(":")[0]), Change::new);
    }

    @Test
    void failedRemovalAndCanceledPlacementNeverReportEvenIfWorldChanged() {
        var removal = new PendingChanges<Integer, String>();
        removal.removal(1, "stone");
        assertTrue(finish(removal, false, cell -> fail("failed removal should not read")).isEmpty());
        assertTrue(finish(removal, true, cell -> "air").isEmpty());
        var placement = new PendingChanges<Integer, String>();
        placement.placement(1, "air", "stone");
        assertTrue(finish(placement, false, cell -> "stone").isEmpty());
    }

    @Test
    void successfulRemovalUsesActualReplacementAndSubmitsOnlyOnce() {
        var pending = new PendingChanges<Integer, String>();
        pending.removal(1, "waterlogged_slab");
        assertEquals(List.of(new Change(1, "waterlogged_slab", "water")), finish(pending, true, cell -> "water"));
        assertTrue(finish(pending, true, cell -> "water").isEmpty());
    }

    @Test
    void noChangeProducesNoEvent() {
        var pending = new PendingChanges<Integer, String>();
        pending.placement(1, "stone", "slab");
        assertTrue(finish(pending, true, cell -> "stone").isEmpty());
        var failed = new PendingChanges<Integer, String>();
        failed.removal(1, "stone");
        assertTrue(finish(failed, true, cell -> "stone").isEmpty());
    }

    @Test
    void doorHasOneOrderedGroupUsingEarliestBeforeAndFinalProperties() {
        var pending = new PendingChanges<Integer, String>();
        pending.placement(2, "air", "door:lower");
        pending.placement(2, "door:initial", "door:lower");
        pending.placement(3, "air", "door:upper");
        assertEquals(List.of(new Change(2, "air", "door:lower_open"), new Change(3, "air", "door:upper_open")),
                finish(pending, true, Map.of(2, "door:lower_open", 3, "door:upper_open")::get));
    }

    @Test
    void twoChangesAtSamePositionInSameTickRemainIndependent() {
        var place = new PendingChanges<Integer, String>();
        place.placement(1, "air", "stone");
        assertEquals(List.of(new Change(1, "air", "stone")), finish(place, true, cell -> "stone"));
        var remove = new PendingChanges<Integer, String>();
        remove.removal(1, "stone");
        assertEquals(List.of(new Change(1, "stone", "air")), finish(remove, true, cell -> "air"));
    }

    @Test
    void nestedReplacementCannotBeAttributedToOuterActor() {
        var outer = new PendingChanges<Integer, String>();
        outer.placement(1, "air", "door:lower");
        outer.placement(2, "air", "door:upper");
        var nested = new PendingChanges<Integer, String>();
        nested.placement(2, "door:upper", "stone");
        assertEquals(List.of(new Change(2, "door:upper", "stone")), finish(nested, true, cell -> "stone"));
        assertThrows(IllegalStateException.class,
                () -> finish(outer, true, Map.of(1, "door:lower", 2, "stone")::get));
        assertTrue(finish(outer, true, cell -> "door").isEmpty());
    }

    @Test
    void readFailureDoesNotPublishTheFirstHalfOrPoisonNextInvocation() {
        var first = new PendingChanges<Integer, String>();
        first.placement(1, "air", "bed");
        first.placement(2, "air", "bed");
        assertThrows(IllegalStateException.class, () -> finish(first, true, cell -> {
            if (cell == 2) throw new IllegalStateException("unloaded");
            return "bed";
        }));
        assertTrue(finish(first, true, cell -> "bed").isEmpty());
        var next = new PendingChanges<Integer, String>();
        next.placement(1, "air", "bed");
        assertEquals(List.of(new Change(1, "air", "bed")), finish(next, true, cell -> "bed"));
    }
}
