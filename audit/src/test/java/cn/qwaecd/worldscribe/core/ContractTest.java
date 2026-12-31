package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static cn.qwaecd.worldscribe.api.Admission.Reason.*;
import static org.junit.jupiter.api.Assertions.*;

class ContractTest {
    private static final Ref PLAYER = Ref.player("P");
    private static final Ref MACHINE = new Ref("machine", "sorter", null, null);
    private static final Target A = Target.of(new Ref("inventory", "A", null, null), "inventory");
    private static final Target B = Target.of(new Ref("inventory", "B", null, null), "inventory");
    private static final Resource IRON = new Resource("item", "minecraft:iron_ingot", null);
    private static final TypeDef MOVE = new TypeDef("warehouse:transfer", 1, "搬运",
            List.of("warehouse:logistics"), "item");

    private static AuditEngine open(MemoryStore store) throws Exception {
        Registry registry = new Registry();
        registry.define("warehouse", MOVE);
        return new AuditEngine("save", registry, store, AuditConfig.defaults());
    }

    private static Draft move(String id) {
        return Draft.at(id, Instant.EPOCH).correlationId("task1").executor(MACHINE, Evidence.DIRECT)
                .role(new Role("owner", PLAYER, Evidence.DIRECT, MACHINE))
                .move(A, B, IRON, "item", 12);
    }

    @Test
    void versionReferencesRequireGrantsAndSampledMovesKeepBothEndpoints() throws Exception {
        var registry = new Registry();
        registry.define("warehouse", MOVE);
        registry.use("partner", MOVE.key(), 1);
        var store = new MemoryStore();
        var ref = new TypeRef(MOVE.key(), 1);
        var sample = Position.world("minecraft:overworld", 4, 5, 6);
        var from = Target.of(Ref.block(new Position(sample.dimension(), "test:ship", "A", 1, 2, 3),
                "test:barrel"), "inventory");
        var to = Target.of(Ref.block(sample, "test:barrel"), "inventory");
        AuditWriter writer;
        try (var engine = new AuditEngine("save", registry, store, AuditConfig.defaults())) {
            assertThrows(IllegalArgumentException.class, () -> engine.session("other").bind(ref));
            var session = engine.session("partner");
            assertThrows(IllegalArgumentException.class, () -> session.bind(new TypeRef(MOVE.key(), 2)));
            assertThrows(SecurityException.class, () -> session.readerFor(Access.full()));
            writer = session.bind(ref);
            var draft = Draft.at("transfer", Instant.EPOCH).move(from, to, IRON, "item", 12, sample, null);
            assertInstanceOf(Admission.Accepted.class, writer.trySubmit(draft));
            engine.stopAccepting();
            assertThrows(IllegalStateException.class, () -> session.bind(ref));
        }
        assertEquals(new Admission.Rejected(CLOSED), writer.trySubmit(move("late")));
        var event = store.saved.values().iterator().next();
        assertEquals(MOVE, event.type());
        assertEquals(sample, event.facts().getFirst().worldSample());
        assertNull(event.facts().getLast().worldSample());
    }

    @Test
    void declaredTypesAreVersionedAndReusableOnlyByGrantedProducers() throws Exception {
        Registry registry = new Registry();
        registry.define("warehouse", MOVE);
        assertThrows(IllegalArgumentException.class, () -> registry.define("intruder", MOVE));
        TypeDef v2 = registry.define("warehouse", "warehouse:transfer", 2, "新版");
        assertEquals(MOVE, registry.use("partner", MOVE.key(), 1));
        var store = new MemoryStore();
        try (var engine = new AuditEngine("save", registry, store, AuditConfig.defaults())) {
            var session = engine.session("partner");
            assertThrows(IllegalArgumentException.class, () -> session.bind(v2));
            assertThrows(IllegalStateException.class, () -> registry.use("partner", MOVE.key(), 2));
            assertThrows(IllegalStateException.class, () -> registry.define("partner", "partner:late", 1, "迟注册"));
            assertEquals(List.of(MOVE, v2), store.definitions);
            assertEquals(new Admission.Accepted(new EventKey("save", "partner", "x")),
                    session.bind(MOVE).trySubmit(move("x").sourceMod("other")));
        }
        assertEquals("other", store.saved.values().iterator().next().sourceMod());
        assertTrue(store.closed);
    }

    @Test
    void duplicateOwnedDefinitionsDisableBothRegardlessOfOrder() {
        Registry registry = new Registry();
        registry.define("warehouse", MOVE);
        var conflict = assertThrows(IllegalArgumentException.class,
                () -> registry.define("warehouse", MOVE.key(), 1, "替换"));
        assertTrue(conflict.getMessage().contains(MOVE.key()));
        assertTrue(registry.freeze().isEmpty());
    }

    @Test
    void oneMoveHasTwoEndpointsAndOwnerIsNotInitiator() throws Exception {
        var store = new MemoryStore();
        try (var engine = open(store)) {
            var writer = engine.session("warehouse").bind(MOVE);
            assertInstanceOf(Admission.Accepted.class, writer.trySubmit(move("step1")));
            assertInstanceOf(Admission.Accepted.class, writer.trySubmit(move("step2")));
            assertInstanceOf(Admission.Accepted.class, writer.trySubmit(move("step1")));
            writer.trySubmit(move("step1").sourceMod("different"));
        }
        assertEquals(2, store.saved.size());
        var event = store.saved.get(new EventKey("save", "warehouse", "step1"));
        assertEquals("task1", event.correlationId());
        assertEquals(List.of("executor", "owner"), event.roles().stream().map(Role::key).toList());
        assertEquals(MACHINE, event.roles().get(1).relatedTo());
        var endpoints = event.facts().stream().map(fact -> (Amount) fact.change()).toList();
        assertEquals(List.of(-12L, 12L), endpoints.stream().map(Amount::signedDelta).toList());
        assertEquals(endpoints.get(0).movementNo(), endpoints.get(1).movementNo());
        assertTrue(endpoints.stream().allMatch(amount -> amount.measure() == Measure.STOCK));
        assertEquals(12, endpoints.stream().mapToLong(Amount::signedDelta).filter(n -> n > 0).sum());
    }

    @Test
    void nonSpatialSubjectAndInterfaceOnlyAmountsStayDistinct() throws Exception {
        var registry = new Registry();
        var permission = registry.define("claims", "claims:member_changed", 1, "改权");
        var handled = registry.define("claims", "claims:accepted", 1, "已处理");
        var opened = registry.define("claims", "claims:opened", 1, "已打开");
        var store = new MemoryStore();
        Target member = Target.of(new Ref("claim", "C7", null, null), "permission").subject(Ref.player("M"));
        try (var engine = new AuditEngine("save", registry, store, AuditConfig.defaults())) {
            var session = engine.session("claims");
            session.bind(permission).trySubmit(Draft.at("permission", Instant.EPOCH).executor(PLAYER, Evidence.DIRECT)
                    .add(Fact.state(member, Value.of("guest"), Value.of("builder"), Basis.BEFORE_AFTER)));
            session.bind(handled).trySubmit(Draft.at("handled", Instant.EPOCH).add(
                    Fact.amount(B, IRON, "item", 12, Measure.HANDLED, Basis.INTERFACE_RESULT)));
            session.bind(opened).trySubmit(Draft.at("opened", Instant.EPOCH).add(Fact.occurrence(A, Basis.CONFIRMED)));
        }
        var events = List.copyOf(store.saved.values());
        assertEquals(3, events.size());
        assertEquals(PLAYER, events.getFirst().roles().getFirst().who());
        assertEquals(member, events.getFirst().facts().getFirst().target());
        assertNull(member.object().position());
        assertEquals(new State(Value.of("guest"), Value.of("builder")), events.getFirst().facts().getFirst().change());
        assertEquals(1, events.get(1).facts().size());
        assertEquals(new Amount(IRON, "item", 12, Measure.HANDLED, null), events.get(1).facts().getFirst().change());
        assertInstanceOf(Occurrence.class, events.get(2).facts().getFirst().change());
    }

    @Test
    void immutableSnapshotAndDeepPayloadIdentitySurviveCallerMutation() throws Exception {
        var store = new MemoryStore();
        try (var engine = open(store)) {
            AuditWriter writer = engine.session("warehouse").bind(MOVE);
            byte[] bytes = { 1, 2 };
            var payload = new Payload("test", 1, bytes);
            Draft draft = move("frozen").payload(payload);
            var committed = new CompletableFuture<CommitResult>();
            writer.trySubmit(draft, committed::complete);
            draft.add(Fact.occurrence(A, Basis.CONFIRMED)).sourceMod("changed");
            bytes[1] = 9;
            payload.bytes()[0] = 8;
            assertEquals(CommitResult.COMMITTED, committed.get(2, TimeUnit.SECONDS));
            var duplicate = new CompletableFuture<CommitResult>();
            writer.trySubmit(move("frozen").payload(new Payload("test", 1, new byte[]{1, 2})), duplicate::complete);
            assertEquals(CommitResult.ALREADY_COMMITTED, duplicate.get(2, TimeUnit.SECONDS));
            var conflict = new CompletableFuture<CommitResult>();
            writer.trySubmit(move("frozen").payload(new Payload("test", 1, bytes)), conflict::complete);
            assertEquals(CommitResult.CONFLICT, conflict.get(2, TimeUnit.SECONDS));
            assertEquals(1, engine.health().committed());
            assertEquals(1, engine.health().alreadyCommitted());
            assertEquals(1, engine.health().conflicts());
        }
        AuditEvent event = store.saved.values().iterator().next();
        assertEquals(2, event.facts().size());
        assertNull(event.sourceMod());
        assertArrayEquals(new byte[]{1, 2}, event.payload().bytes());
        assertThrows(UnsupportedOperationException.class, () -> event.facts().clear());
    }

    @Test
    void unchangedIsNotAnAdmissionAndMalformedTextCannotBeReencodedAsAnotherKey() throws Exception {
        var store = new MemoryStore();
        try (var engine = open(store)) {
            var writer = engine.session("warehouse").bind(MOVE);
            assertInstanceOf(Admission.Unchanged.class, writer.trySubmit(Draft.at("same", Instant.EPOCH)
                    .add(Fact.state(A, Value.of(8), Value.of(8), Basis.BEFORE_AFTER))));
            assertEquals(new Admission.Rejected(INVALID), writer.trySubmit(move("x\ud800")));
            assertInstanceOf(Admission.Accepted.class, writer.trySubmit(move("x\ud83d\ude80")));
            assertEquals(1, engine.health().rejected());
        }
        assertEquals(1, store.saved.size());
    }

    @Test
    void aggregatesRequireMultipleConfirmedOperationsInTimeOrder() throws Exception {
        var store = new MemoryStore();
        try (var engine = open(store)) {
            var writer = engine.session("warehouse").bind(MOVE);
            var rejected = new Admission.Rejected(INVALID);
            assertEquals(rejected, writer.trySubmit(move("single").aggregateSince(Instant.EPOCH, 1)));
            assertEquals(rejected, writer.trySubmit(move("backwards").aggregateSince(Instant.ofEpochMilli(1), 2)));
            assertEquals(rejected, writer.trySubmit(Draft.at("observed", Instant.EPOCH)
                    .observationSince(Instant.EPOCH).aggregateSince(Instant.EPOCH, 2)
                    .add(Fact.amount(A, IRON, "item", 1, Measure.STOCK, Basis.OBSERVATION))));
            assertInstanceOf(Admission.Accepted.class, writer.trySubmit(move("same-ms").aggregateSince(Instant.EPOCH, 2)));
        }
        assertEquals(1, store.saved.size());
    }

    @Test
    void malformedOrOversizedEventsAreRejectedAsAWhole() throws Exception {
        var store = new MemoryStore();
        try (var engine = open(store)) {
            AuditWriter writer = engine.session("warehouse").bind(MOVE);
            var rejected = new Admission.Rejected(INVALID);
            assertEquals(rejected, writer.trySubmit(Draft.at("empty", Instant.EPOCH)));
            assertEquals(rejected, writer.trySubmit(Draft.at("half", Instant.EPOCH)
                    .add(new Fact(A, Basis.BEFORE_AFTER, new Amount(IRON, "item", -12, Measure.STOCK, 0), null))));
            assertEquals(rejected, writer.trySubmit(move("same").move(A, A, IRON, "item", 2)));
            assertEquals(rejected, writer.trySubmit(move("zero")
                    .add(Fact.amount(A, IRON, "item", 0, Measure.STOCK, Basis.BEFORE_AFTER))));
            assertEquals(rejected, writer.trySubmit(move("bad-observation").observationSince(Instant.EPOCH)));
            assertEquals(rejected, writer.trySubmit(move("bad-sample").add(new Fact(A, Basis.CONFIRMED,
                    new Occurrence(), Position.world("minecraft:overworld", 0, 64, 0)))));
            assertEquals(rejected, writer.trySubmit(move("bad-parent")
                    .parent(new EventKey("another-save", "warehouse", "task"))));
            Draft tooMany = move("crowded");
            for (int i = 0; i < Draft.MAX_FACTS; i++) tooMany.add(Fact.occurrence(A, Basis.CONFIRMED));
            assertEquals(new Admission.Rejected(TOO_LARGE), writer.trySubmit(tooMany));
            assertEquals(new Admission.Rejected(TOO_LARGE), writer.trySubmit(move("huge")
                    .payload(new Payload("bytes", 1, new byte[Draft.MAX_PAYLOAD_BYTES + 1]))));
            assertEquals(9, engine.health().rejected());
            assertEquals(2L, engine.health().rejections().get("warehouse").get(TOO_LARGE));
        }
        assertTrue(store.saved.isEmpty());
    }
}
