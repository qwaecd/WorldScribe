package cn.qwaecd.worldscribe.api;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Caller-owned, single-threaded builder. The core freezes both lists on submission.
 * Use the same ID, time and contents on retry. Source and authorization are separate.
 */
public final class Draft {
    public static final int MAX_FACTS = 256;
    public static final int MAX_ROLES = 64;
    public static final int MAX_PAYLOAD_BYTES = 64 * 1024;

    private final String id;
    private final long occurredMillis;
    private final List<Role> roles = new ArrayList<>();
    private final List<Fact> facts = new ArrayList<>();
    private String sourceMod;
    private String correlationId;
    private EventKey parent;
    private Long observationStart;
    private AuditEvent.Aggregation aggregation;
    private Payload payload;
    private int movement;
    private boolean oversized;

    private Draft(String id, Instant occurredAt) {
        this.id = id;
        this.occurredMillis = occurredAt.toEpochMilli();
    }

    public static Draft at(String eventId, Instant occurredAt) {
        return new Draft(eventId, occurredAt);
    }

    /** New observation with a time-local UUIDv7. Reuse the draft on retry, never regenerate its key. */
    public static Draft now() {
        return at(Instant.now());
    }

    /** Assign a fresh key using the actual operation time, even if submission was delayed. */
    public static Draft at(Instant occurredAt) {
        long millis = occurredAt.toEpochMilli();
        UUID random = UUID.randomUUID();
        // Keep 12 random high bits and the RFC variant plus 62 random low bits.
        // No monotonicity assumption: history is ordered by occurrence time and storage sequence.
        long high = (millis << 16) | 0x7000L | (random.getMostSignificantBits() & 0xfffL);
        return at(new UUID(high, random.getLeastSignificantBits()).toString(), occurredAt);
    }

    public Draft sourceMod(String source) {
        sourceMod = source;
        return this;
    }

    public Draft correlationId(String id) {
        correlationId = id;
        return this;
    }

    public Draft parent(EventKey key) {
        parent = key;
        return this;
    }

    public Draft observationSince(Instant start) {
        observationStart = start.toEpochMilli();
        return this;
    }

    public Draft aggregateSince(Instant start, int operationCount) {
        aggregation = new AuditEvent.Aggregation(start.toEpochMilli(), operationCount);
        return this;
    }

    public Draft payload(Payload payload) {
        this.payload = payload;
        return this;
    }

    public Draft role(Role role) {
        if (roles.size() < MAX_ROLES) roles.add(role);
        else oversized = true;
        return this;
    }

    public Draft executor(Ref who, Evidence evidence) {
        return role(new Role("executor", who, evidence, null));
    }

    public Draft add(Fact fact) {
        if (facts.size() < MAX_FACTS) facts.add(fact);
        else oversized = true;
        return this;
    }

    /** Pair two observed inventory changes, never a request or an interface-only receipt. */
    public Draft move(Target from, Target to, Resource resource, String unit, long actual) {
        return move(from, to, resource, unit, actual, null, null);
    }

    public Draft move(Target from, Target to, Resource resource, String unit, long actual,
                      Position fromSample, Position toSample) {
        if (actual <= 0) throw new IllegalArgumentException("A movement requires a positive actual amount");
        int number = movement++;
        return add(new Fact(from, Basis.BEFORE_AFTER,
                new Amount(resource, unit, -actual, Measure.STOCK, number), fromSample))
            .add(new Fact(to, Basis.BEFORE_AFTER,
                new Amount(resource, unit, actual, Measure.STOCK, number), toSample));
    }

    public boolean oversized() {
        return oversized || payload != null && payload.size() > MAX_PAYLOAD_BYTES;
    }

    public AuditEvent snapshot(String scope, String producer, TypeDef type) {
        if (oversized()) throw new IllegalArgumentException("Oversized draft");
        return new AuditEvent(new EventKey(scope, producer, id), type, sourceMod, occurredMillis,
                correlationId, parent, observationStart, roles, facts, payload, aggregation);
    }
}
