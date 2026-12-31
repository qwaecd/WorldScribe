package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static cn.qwaecd.worldscribe.api.CommitResult.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class WriteQueueTest {
    private static final TypeDef TYPE = new TypeDef("test:change", 1, "change", List.of(), null);
    private static final Fact FACT = Fact.block(Position.world("minecraft:overworld", 1, 64, 1),
            "minecraft:stone", "minecraft:stone", "minecraft:air");

    private static Draft draft(String id) {
        return Draft.at(id, Instant.EPOCH).executor(Ref.player("P"), Evidence.DIRECT).add(FACT);
    }

    private static AuditConfig limits(int events, long bytes, int batch, long batchBytes, Duration wait) {
        return new AuditConfig(events, bytes, batch, batchBytes, wait, Duration.ofSeconds(2), 1, 4, 20, 1);
    }

    private static AuditEngine open(MemoryStore store, AuditConfig config) throws Exception {
        var registry = new Registry();
        registry.define("test", TYPE);
        return new AuditEngine("save", registry, store, config);
    }

    private static AuditWriter writer(AuditEngine engine) {
        return engine.session("test").bind(TYPE);
    }

    private static CompletableFuture<CommitResult> submit(AuditWriter writer, String id) {
        var receipt = new CompletableFuture<CommitResult>();
        assertInstanceOf(Admission.Accepted.class, writer.trySubmit(draft(id), receipt::complete));
        return receipt;
    }

    @Test
    void reachableLimitWakesWriterEvenWhenConfiguredBatchIsLargerThanQueue() throws Exception {
        int bytes = Validation.estimate(draft("x").snapshot("save", "test", TYPE));
        for (var config : List.of(limits(2, 100000, 512, 50000, Duration.ofMinutes(1)),
                limits(10, 2L * bytes, 512, 50000, Duration.ofMinutes(1)))) {
            var store = new MemoryStore();
            try (var engine = open(store, config)) {
                var writer = writer(engine);
                var first = submit(writer, "x");
                var second = submit(writer, "y");
                assertEquals(COMMITTED, first.get(2, TimeUnit.SECONDS));
                assertEquals(COMMITTED, second.get(2, TimeUnit.SECONDS));
                assertEquals(2, store.batches.getFirst().size());
            }
        }
    }

    @Test
    void firstLimitReachedFlushesByAgeCountOrBytes() throws Exception {
        for (AuditConfig config : List.of(
                limits(10, 100000, 10, 100000, Duration.ofMillis(20)),
                limits(10, 100000, 2, 100000, Duration.ofMinutes(1)),
                limits(10, 100000, 10, 100, Duration.ofMinutes(1)))) {
            var store = new MemoryStore();
            try (var engine = open(store, config)) {
                var writer = writer(engine);
                var first = submit(writer, "x");
                if (config.batchEvents() == 2) submit(writer, "y");
                assertEquals(COMMITTED, first.get(2, TimeUnit.SECONDS));
                assertEquals(config.batchEvents() == 2 ? 2 : 1, store.batches.getFirst().size());
            }
        }
    }

    static final class Paused extends MemoryStore {
        final CountDownLatch entered = new CountDownLatch(1);
        final CountDownLatch resume = new CountDownLatch(1);
        volatile Thread writer;

        @Override
        public List<CommitResult> write(List<AuditEvent> batch) throws Exception {
            writer = Thread.currentThread();
            entered.countDown();
            if (!resume.await(5, TimeUnit.SECONDS)) throw new IOException("Test stalled");
            return super.write(batch);
        }
    }

    @Test
    void dequeuedEventsRemainChargedAgainstBothLimitsUntilCommit() throws Exception {
        int bytes = Validation.estimate(draft("x").snapshot("save", "test", TYPE));
        for (AuditConfig config : List.of(limits(1, 100000, 1, 50000, Duration.ofMillis(50)),
                limits(5, bytes, 1, 50000, Duration.ofMillis(50)))) {
            var store = new Paused();
            try (var engine = open(store, config)) {
                try {
                    var writer = writer(engine);
                    var thread = new AtomicReference<Thread>();
                    var receipt = new CompletableFuture<CommitResult>();
                    assertInstanceOf(Admission.Accepted.class, writer.trySubmit(draft("x"), result -> {
                        thread.set(Thread.currentThread());
                        receipt.complete(result);
                    }));
                    assertTrue(store.entered.await(2, TimeUnit.SECONDS));
                    assertFalse(receipt.isDone());
                    assertEquals(1, engine.health().pendingEvents());
                    assertEquals(bytes, engine.health().pendingBytes());
                    assertEquals(new Admission.Rejected(Admission.Reason.OVERLOADED), writer.trySubmit(draft("y")));
                    assertEquals(1, engine.health().rejected());
                    store.resume.countDown();
                    assertEquals(COMMITTED, receipt.get(2, TimeUnit.SECONDS));
                    assertNotSame(thread.get(), store.writer);
                    assertNotSame(thread.get(), Thread.currentThread());
                    assertEquals(0, engine.health().pendingEvents());
                    assertEquals(0, engine.health().pendingBytes());
                } finally {
                    store.resume.countDown();
                }
            }
        }
    }

    @Test
    void tracksRetryAndTerminalOutcomeBySubmittingProducer() throws Exception {
        var store = new MemoryStore() {
            @Override
            public List<CommitResult> write(List<AuditEvent> events) throws Busy {
                batches.add(events);
                if (batches.size() == 1) throw new Busy(new IOException("locked"));
                return events.stream().map(e -> switch (e.key().eventId()) {
                    case "failed" -> FAILED;
                    case "conflict" -> CONFLICT;
                    default -> COMMITTED;
                }).toList();
            }
        };
        var registry = new Registry();
        registry.define("test", TYPE);
        registry.use("other", TYPE.key(), TYPE.revision());
        try (var engine = new AuditEngine("save", registry, store,
                limits(10, 100000, 3, 50000, Duration.ofMinutes(1)))) {
            var other = engine.session("other").bind(TYPE);
            var failed = submit(writer(engine), "failed");
            var conflict = submit(other, "conflict");
            var ok = submit(other, "ok");
            assertEquals(FAILED, failed.get(2, TimeUnit.SECONDS));
            assertEquals(CONFLICT, conflict.get(2, TimeUnit.SECONDS));
            assertEquals(COMMITTED, ok.get(2, TimeUnit.SECONDS));
            var problems = engine.health().writeProblems();
            assertEquals(new Health.WriteProblems(1, 1, 0, 0, "failed", FAILED), problems.get("test"));
            assertEquals(new Health.WriteProblems(2, 0, 0, 1, "conflict", CONFLICT), problems.get("other"));
            assertThrows(UnsupportedOperationException.class, problems::clear);
        }
    }

    @Test
    void slowObserverLimitsOnlyReceiptRequestsAndNeverBlocksWriter() throws Exception {
        var store = new MemoryStore();
        var gate = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        var engine = open(store, limits(1, 50000, 1, 50000, Duration.ofSeconds(1)));
        try (engine) {
            var writer = writer(engine);
            writer.trySubmit(draft("slow"), result -> {
                started.countDown();
                try {
                    gate.await(3, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                throw new IllegalStateException("faulty addon");
            });
            try {
                assertTrue(started.await(2, TimeUnit.SECONDS));
                assertEquals(new Admission.Rejected(Admission.Reason.OVERLOADED),
                        writer.trySubmit(draft("with-callback"), ignored -> {}));
                assertInstanceOf(Admission.Accepted.class, writer.trySubmit(draft("ordinary")));
            } finally {
                gate.countDown();
            }
        }
        assertEquals(2, engine.health().committed());
        assertEquals(1, engine.health().observerFailures());
    }

    @Test
    void verifiesLostCommitAndNeverResubmitsUnverifiableOutcomes() throws Exception {
        var incoming = new AtomicInteger();
        var store = new MemoryStore() {
            @Override
            public List<CommitResult> write(List<AuditEvent> batch) throws Exception {
                incoming.incrementAndGet();
                if (batch.getFirst().key().eventId().equals("lost-commit")) {
                    super.write(batch);
                    throw new IOException("ack lost");
                }
                return List.of(UNKNOWN);
            }

            @Override
            public Optional<CommitResult> verify(AuditEvent event) throws Exception {
                if (event.key().eventId().equals("uncertain")) throw new IOException("unreadable");
                return super.verify(event);
            }
        };
        try (var engine = open(store, limits(10, 100000, 1, 50000, Duration.ofSeconds(1)))) {
            var writer = writer(engine);
            assertEquals(ALREADY_COMMITTED, submit(writer, "lost-commit").get(2, TimeUnit.SECONDS));
            assertEquals(UNKNOWN, submit(writer, "uncertain").get(2, TimeUnit.SECONDS));
            assertEquals(2, incoming.get());
            assertEquals(0, engine.health().retries());
            assertEquals(1, engine.health().unknown());
            assertEquals(new Health.WriteProblems(0, 0, 1, 0, "uncertain", UNKNOWN),
                    engine.health().writeProblems().get("test"));
        }
        assertEquals(1, store.saved.size());
    }

    @Test
    void confirmedRollbackIsIsolatedAndOnlyAbsentKeysRetried() throws Exception {
        var attempts = new AtomicInteger();
        var store = new MemoryStore() {
            @Override
            public List<CommitResult> write(List<AuditEvent> batch) throws Exception {
                attempts.incrementAndGet();
                if (batch.stream().anyMatch(event -> event.key().eventId().equals("bad"))) {
                    throw new IOException("Rolled back because of a bad event");
                }
                return super.write(batch);
            }
        };
        try (var engine = open(store, limits(10, 100000, 3, 50000, Duration.ofMinutes(1)))) {
            var writer = writer(engine);
            var one = submit(writer, "one");
            var bad = submit(writer, "bad");
            var two = submit(writer, "two");
            assertEquals(COMMITTED, one.get(2, TimeUnit.SECONDS));
            assertEquals(FAILED, bad.get(2, TimeUnit.SECONDS));
            assertEquals(COMMITTED, two.get(2, TimeUnit.SECONDS));
            assertEquals(1, engine.health().failed());
            assertTrue(engine.health().retries() > 0 && attempts.get() <= 8);
            assertTrue(engine.health().accepting());
        }
        assertEquals(List.of("one", "two"), store.saved.keySet().stream().map(EventKey::eventId).toList());
    }

    @Test
    void temporaryContentionRetriesWholeBatchWithABoundedAttemptCount() throws Exception {
        var store = new MemoryStore() {
            @Override
            public List<CommitResult> write(List<AuditEvent> batch) throws Busy {
                batches.add(batch);
                throw new Busy(new IOException("temporarily locked"));
            }
        };
        try (var engine = open(store, limits(10, 100000, 3, 50000, Duration.ofMinutes(1)))) {
            var writer = writer(engine);
            var first = submit(writer, "x");
            var second = submit(writer, "y");
            var third = submit(writer, "z");
            assertEquals(FAILED, first.get(2, TimeUnit.SECONDS));
            assertEquals(FAILED, second.get(2, TimeUnit.SECONDS));
            assertEquals(FAILED, third.get(2, TimeUnit.SECONDS));
            assertEquals(2, store.batches.size());
            assertEquals(store.batches.getFirst(), store.batches.getLast());
            assertTrue(engine.health().accepting());
        }
    }

    @Test
    void permanentFaultDisablesAdmissionAndCompletesOutstandingReceipts() throws Exception {
        var store = new MemoryStore() {
            @Override
            public List<CommitResult> write(List<AuditEvent> events) throws Unavailable {
                throw new Unavailable(new IOException("disk full"));
            }
        };
        try (var engine = open(store, limits(10, 100000, 2, 50000, Duration.ofMinutes(1)))) {
            var writer = writer(engine);
            var first = submit(writer, "x");
            var second = submit(writer, "y");
            assertEquals(FAILED, second.get(2, TimeUnit.SECONDS));
            assertEquals(FAILED, first.get(2, TimeUnit.SECONDS));
            assertTrue(engine.health().faulted());
            assertFalse(engine.health().accepting());
            assertTrue(engine.lastFailure().contains("disk full"));
            assertEquals(new Admission.Rejected(Admission.Reason.STORAGE_UNAVAILABLE), writer.trySubmit(draft("z")));
        }
    }

    @Test
    void stopRejectsOldHandlesButDrainsAlreadyAcceptedEvents() throws Exception {
        var store = new MemoryStore();
        var engine = open(store, limits(10, 100000, 6, 50000, Duration.ofMinutes(1)));
        try (engine) {
            var session = engine.session("test");
            var writer = session.bind(TYPE);
            var receipt = submit(writer, "old");
            engine.stopAccepting();
            assertEquals(new Admission.Rejected(Admission.Reason.CLOSED), writer.trySubmit(draft("late")));
            assertThrows(IllegalStateException.class, () -> session.bind(TYPE));
            assertThrows(IllegalStateException.class, () -> engine.session("test"));
            assertEquals(COMMITTED, receipt.get(2, TimeUnit.SECONDS));
        }
        assertTrue(store.closed);
        assertEquals(0, engine.health().pendingEvents());
    }

    @Test
    void shutdownTimeoutKeepsInflightRecordVisibleUntilWriterReturns() throws Exception {
        var store = new Paused();
        var config = new AuditConfig(10, 100000, 1, 50000, Duration.ofSeconds(1),
                Duration.ofMillis(30), 1, 4, 20, 0);
        var engine = open(store, config);
        var receipt = submit(writer(engine), "x");
        try {
            assertTrue(store.entered.await(2, TimeUnit.SECONDS));
            engine.close();
            assertTrue(engine.health().faulted());
            assertEquals(1, engine.health().pendingEvents());
            assertFalse(store.closed);
            assertFalse(receipt.isDone());
        } finally {
            store.resume.countDown();
        }
        assertEquals(COMMITTED, receipt.get(2, TimeUnit.SECONDS));
        engine.close();
        assertEquals(0, engine.health().pendingEvents());
    }
}
