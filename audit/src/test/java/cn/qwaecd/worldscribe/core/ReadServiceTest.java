package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@Timeout(10)
class ReadServiceTest {
    private static final String SURFACE = "minecraft:overworld";
    private static final String NETHER = "minecraft:the_nether";
    private static final Position CELL = Position.world(SURFACE, 1, 65, 1);
    private static final Position OTHER = Position.world(NETHER, 1, 65, 1);
    private static final Access SURFACE_ONLY = Access.dimensions(Set.of(SURFACE));
    private static final Access FULL = new Access(null, true);
    private static final AuditEvent EVENT = Draft.at("two-worlds", Instant.EPOCH)
            .executor(Ref.player("P"), Evidence.DIRECT)
            .role(new Role("proxy", Ref.block(OTHER, "test:machine"), Evidence.DIRECT, null))
            .role(new Role("owner", Ref.player("Q"), Evidence.DIRECT, Ref.block(OTHER, "test:machine")))
            .add(Fact.block(OTHER, "test:block", "in", "out"))
            .add(Fact.block(CELL, "test:block", "before", "after"))
            .payload(new Payload("secret", 1, new byte[]{42}))
            .snapshot("save", "test", new TypeDef("test:block", 1, "changed", List.of(), null));

    static class Results extends MemoryStore {
        volatile Query effective;
        final AtomicReference<Thread> reader = new AtomicReference<>();

        @Override
        public Page find(String scope, Query query) throws Exception {
            assertEquals("save", scope);
            effective = query;
            reader.set(Thread.currentThread());
            return new Page(List.of(new EventView(EVENT, List.of(0, 1))), new Cursor(10, 1000, 2));
        }
    }

    private static AuditEngine open(MemoryStore store) throws Exception {
        return new AuditEngine("save", new Registry(), store, AuditConfig.defaults());
    }

    private static Page read(AuditReader reader, Query query) throws Exception {
        return reader.find(query).toCompletableFuture().get(2, TimeUnit.SECONDS);
    }

    private static void fails(Class<? extends Throwable> type, AuditReader reader, Query query) {
        var failure = assertThrows(ExecutionException.class, () -> read(reader, query));
        assertInstanceOf(type, failure.getCause());
    }

    @Test
    void toolAndUserGrantsIntersectBeforePagingAndHiddenTargetsAreRemovedAfterExpansion() throws Exception {
        var store = new Results();
        try (var engine = open(store)) {
            var session = engine.session("tool", Access.dimensions(Set.of(SURFACE, NETHER)));
            assertThrows(SecurityException.class, () -> engine.session("write_only").readerFor(FULL));
            assertThrows(SecurityException.class, () -> session.readerFor(Access.none()));
            var reader = session.readerFor(SURFACE_ONLY);
            var page = read(reader, Query.at(CELL));
            assertNotSame(Thread.currentThread(), store.reader.get());
            assertEquals(Set.of(SURFACE), store.effective.dimensions());
            EventView view = page.events().getFirst();
            assertEquals(List.of(0), view.matchedFactOrdinals());
            assertEquals(List.of(EVENT.facts().getLast()), view.event().facts());
            assertEquals(List.of(EVENT.roles().getFirst()), view.event().roles());
            assertNull(view.event().payload());
            fails(SecurityException.class, reader, Query.at(OTHER));
            fails(SecurityException.class, reader, Query.all().dimensions(Set.of(NETHER)));
            fails(SecurityException.class, reader, Query.all().key(new EventKey("other", "test", "x")));
            assertNull(read(session.readerFor(FULL), Query.all()).events().getFirst().event().payload());
            var privileged = engine.session("tool", FULL).readerFor(FULL);
            assertEquals(EVENT, privileged.get(EVENT.key()).toCompletableFuture()
                    .get(2, TimeUnit.SECONDS).orElseThrow().event());
        }
    }

    @Test
    void cursorIsValidOnlyForSameSessionAndEffectiveQuery() throws Exception {
        var query = Query.at(CELL).type("test:block", 1).limit(5);
        Query next;
        AuditReader old;
        try (var engine = open(new Results())) {
            old = engine.session("tool", FULL).readerFor(FULL);
            next = query.after(read(old, query).next());
            assertEquals(1, read(old, next).events().size());
            fails(IllegalArgumentException.class, old, next.type("test:other"));
            fails(IllegalArgumentException.class, old, next.dimensions(Set.of(SURFACE)));
            fails(IllegalArgumentException.class, old, query.after(new Cursor(10, 1000, 2)));
            fails(IllegalArgumentException.class, old, query.limit(0));
            fails(IllegalArgumentException.class, old, query.limit(101));
            fails(IllegalArgumentException.class, old, query.range(5L, 4L));
            fails(IllegalArgumentException.class, old, query.actor("executor", "x".repeat(4097)));
            fails(IllegalArgumentException.class, old, Query.all().dimensions(java.util.stream.IntStream.range(0, 257)
                    .mapToObj(i -> "test:dim_" + i).collect(java.util.stream.Collectors.toSet())));
        }
        fails(IllegalStateException.class, old, next);
        try (var restarted = open(new Results())) {
            var reader = restarted.session("tool", FULL).readerFor(FULL);
            fails(IllegalArgumentException.class, reader, next);
        }
    }

    @Test
    void lateResultFromClosingSessionNeverReachesTheCaller() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch resume = new CountDownLatch(1);
        Results store = new Results() {
            @Override
            public Page find(String scope, Query query) throws Exception {
                started.countDown();
                if (!resume.await(4, TimeUnit.SECONDS)) throw new IOException("Test stalled");
                return super.find(scope, query);
            }
        };
        try (var engine = open(store)) {
            var reader = engine.session("tool", FULL).readerFor(FULL);
            var result = reader.find(Query.all()).toCompletableFuture();
            try {
                assertTrue(started.await(2, TimeUnit.SECONDS));
                engine.stopAccepting();
            } finally {
                resume.countDown();
            }
            var failure = assertThrows(ExecutionException.class, () -> result.get(2, TimeUnit.SECONDS));
            assertInstanceOf(IllegalStateException.class, failure.getCause());
        }
    }

    @Test
    void failedRegistrationClosesStoreAndNeverPublishesTheSession() {
        MemoryStore store = new MemoryStore() {
            @Override
            public void register(List<TypeDef> types) throws IOException {
                throw new IOException("invalid catalog");
            }
        };
        assertThrows(IOException.class, () -> open(store));
        assertTrue(store.closed);
    }
}
