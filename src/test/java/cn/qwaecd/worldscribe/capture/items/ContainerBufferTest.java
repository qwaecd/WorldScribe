package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.capture.Action;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ContainerBufferTest {
    private static final UUID A = UUID.randomUUID(), B = UUID.randomUUID();
    private static final Position LEFT = Position.world("minecraft:overworld", 1, 2, 3);
    private static final Position RIGHT = Position.world(LEFT.dimension(), 2, 2, 3);
    private static final Resource IRON = new Resource("item", "minecraft:iron_ingot", null);
    private static final Resource GOLD = new Resource("item", "minecraft:gold_ingot", null);
    private static final Fact TAKE = stock(LEFT, IRON, -64);
    private static final Fact PUT = stock(LEFT, IRON, 64);
    private final List<AuditEvent> submitted = new ArrayList<>();
    private final List<Consumer<CommitResult>> receipts = new ArrayList<>();
    private final ContainerBuffer buffer = new ContainerBuffer(1000, 4 << 20, this::write);

    private Admission write(Draft draft, Consumer<CommitResult> observer) {
        var event = draft.snapshot("save", "worldscribe", Action.CONTAINER.type());
        submitted.add(event);
        if (observer != null) receipts.add(observer);
        return new Admission.Accepted(event.key());
    }

    private static Fact stock(Position pos, Resource item, long delta) {
        return new ItemEndpoint(Ref.block(pos, "minecraft:chest"), null).stock(null, item, delta);
    }

    private void click(long ms, Fact... facts) {
        buffer.record(A, 4, List.of(facts), ms, TimeUnit.MILLISECONDS.toNanos(ms));
    }

    @Test void sumsPerResourceAndExpiresFromTheFirstClickEvenIfClicksContinue() {
        click(100, TAKE);
        click(500, stock(LEFT, GOLD, -12));
        click(1099, TAKE);
        assertEquals(1, buffer.pendingBatches());
        assertEquals(3, buffer.pendingClicks());
        buffer.expire(TimeUnit.MILLISECONDS.toNanos(1099));
        assertTrue(submitted.isEmpty());
        buffer.expire(TimeUnit.MILLISECONDS.toNanos(1100));
        var event = submitted.getFirst();
        assertEquals(1099, event.occurredMillis());
        assertEquals(new AuditEvent.Aggregation(100, 3), event.aggregation());
        assertNull(event.observationStartMillis());
        assertEquals(List.of(stock(LEFT, IRON, -128), stock(LEFT, GOLD, -12)), event.facts());
        assertEquals(0, buffer.pendingClicks());
        assertEquals(0, buffer.pendingBytes());
        assertEquals(0, buffer.pendingBatches());
    }

    @Test void boundaryAndClockRollbackDoNotExtendOrReverseAWindow() {
        click(0, TAKE);
        click(1000, TAKE);
        buffer.record(A, 4, List.of(TAKE), 900, TimeUnit.MILLISECONDS.toNanos(1100));
        buffer.drain();
        assertEquals(List.of(0L, 1000L, 900L), submitted.stream().map(AuditEvent::occurredMillis).toList());
        assertTrue(submitted.stream().allMatch(e -> e.aggregation() == null));
    }

    @Test void oppositeDirectionsAndSwapsCannotCancelOrSplit() {
        click(10, TAKE);
        click(20, PUT);
        var swap = List.of(TAKE, stock(LEFT, GOLD, 4));
        click(30, swap.getFirst(), swap.getLast());
        assertEquals(List.of(List.of(TAKE), List.of(PUT), swap), submitted.stream().map(AuditEvent::facts).toList());
        assertEquals(0, buffer.pendingClicks());
    }

    @Test void viewersDoNotMergeAcrossAnotherPlayersOperationEvenAtEqualTimestamps() {
        click(0, TAKE);
        buffer.record(B, 4, List.of(PUT), 0, 0);
        click(0, TAKE);
        buffer.drain();
        assertEquals(List.of(A, B, A), submitted.stream()
                .map(e -> UUID.fromString(e.roles().getFirst().who().id())).toList());
        assertEquals(3, submitted.stream().map(AuditEvent::key).distinct().count());
    }

    @Test void menuSwitchCloseLogoutAndShutdownFlushExactlyOnce() {
        click(0, TAKE);
        buffer.record(A, 5, List.of(TAKE), 1, 1);
        buffer.flush(A);
        buffer.flush(A);
        click(2, TAKE);
        buffer.record(B, 1, List.of(stock(RIGHT, GOLD, 8)), 3, 3);
        buffer.drain();
        buffer.drain();
        assertEquals(4, submitted.size());
        assertEquals(0, buffer.pendingBytes());
    }

    @Test void oneDoubleChestClickRemainsAtomicAndSeparateHalvesKeepTheirLocations() {
        Fact right = stock(RIGHT, IRON, -2);
        click(0, TAKE);
        click(10, right);
        click(20, TAKE, right);
        assertEquals(List.of(List.of(TAKE), List.of(right), List.of(TAKE, right)),
                submitted.stream().map(AuditEvent::facts).toList());
    }

    @Test void variantsDoNotShareQuantitiesAndSlotPartsRemainDistinct() {
        var first = stock(LEFT, new Resource("item", "minecraft:book", "variant=abc"), 1);
        var second = stock(LEFT, new Resource("item", "minecraft:book", "variant=def"), 1);
        click(10, first);
        click(20, second);
        var horse = new ItemEndpoint(new Ref("entity", "horse", "minecraft:horse", LEFT), null);
        click(30, horse.stock("armor", GOLD, 1));
        click(40, horse.stock("inventory", GOLD, 1));
        buffer.drain();
        assertEquals(3, submitted.size());
        assertEquals(List.of(first, second), submitted.getFirst().facts());
        assertEquals("armor", submitted.get(1).facts().getFirst().target().part());
    }

    @Test void differentWorldSamplesOrShipInstancesCannotBeCoalesced() {
        var p = new Position(LEFT.dimension(), "test:ship", "one", 0, 2, 3);
        var q = new Position(LEFT.dimension(), "test:ship", "two", 0, 2, 3);
        click(10, stock(p, IRON, 5).withWorldSample(LEFT));
        click(20, stock(p, IRON, 5).withWorldSample(RIGHT));
        click(30, stock(q, IRON, 5).withWorldSample(RIGHT));
        var future = buffer.beforeQuery(Query.incidentAt(RIGHT), null);
        assertEquals(3, submitted.size());
        assertEquals(LEFT, submitted.getFirst().facts().getFirst().worldSample());
        receipts.getFirst().accept(CommitResult.COMMITTED);
        assertTrue(future.isDone());
    }

    @Test void onlyRelevantAuthorizedQueriesFlushAndAwaitTheCommit() {
        click(100, TAKE);
        click(200, TAKE);
        for (var query : List.of(Query.at(RIGHT), Query.at(LEFT).actor("executor", B.toString()),
                Query.all().source("create"), Query.all().type("worldscribe:block_place"),
                Query.all().range(201L, null), Query.all().range(null, 200L),
                Query.at(LEFT).typeGroup(Set.of("worldscribe:block_place"), false),
                Query.all().after(new Cursor(1, 2, 3)))) {
            assertTrue(buffer.beforeQuery(query, null).isDone());
        }
        assertTrue(buffer.beforeQuery(Query.at(LEFT), Set.of("test:other")).isDone());
        assertTrue(submitted.isEmpty());
        var done = buffer.beforeQuery(Query.at(LEFT).typeGroup(Set.of("worldscribe:block_place"), true),
                Set.of(LEFT.dimension()));
        assertFalse(done.isDone());
        assertEquals(1, submitted.size());
        receipts.getFirst().accept(CommitResult.COMMITTED);
        assertDoesNotThrow(() -> { done.join(); });
    }

    @Test void rejectionAndFailedReceiptsCompleteTheQueryWithoutSilentSuccess() {
        var full = new ContainerBuffer(1000, 65536, (draft, observer) -> new Admission.Rejected(Admission.Reason.OVERLOADED));
        full.record(A, 1, List.of(TAKE));
        assertThrows(CompletionException.class, () -> full.beforeQuery(Query.all(), null).join());
        assertEquals(0, full.pendingClicks());
        click(10, TAKE);
        var done = buffer.beforeQuery(Query.all(), null);
        receipts.getFirst().accept(CommitResult.FAILED);
        assertThrows(CompletionException.class, done::join);
    }

    @Test void disabledAggregationOrCaptureAndMemoryLimitsDoNotLoseOrMergeClicks() {
        var disabled = new ContainerBuffer(0, 65536, this::write);
        disabled.record(A, 1, List.of(TAKE));
        disabled.record(A, 1, List.of(TAKE));
        assertEquals(2, submitted.size());
        assertEquals(0, disabled.pendingClicks());
        var off = new ContainerBuffer(1000, 65536, null);
        off.record(A, 1, List.of(TAKE));
        assertEquals(0, off.pendingBatches());
        var limited = new ContainerBuffer(1000, 5000, this::write);
        limited.record(A, 1, List.of(TAKE));
        limited.record(B, 2, List.of(stock(RIGHT, GOLD, -2)));
        assertTrue(limited.pendingBytes() <= 5000);
        assertEquals(3, submitted.size());
        limited.drain();
        assertEquals(4, submitted.size());
        assertTrue(submitted.stream().allMatch(e -> e.aggregation() == null));
    }
}
