package cn.qwaecd.worldscribe.api;

import java.util.List;

/** Immutable event in a server-assigned scope. Times are UTC epoch milliseconds. */
public record AuditEvent(EventKey key, TypeDef type, String sourceMod, long occurredMillis,
                         String correlationId, EventKey parent, Long observationStartMillis,
                         List<Role> roles, List<Fact> facts, Payload payload, Aggregation aggregation) {
    /** Multiple confirmed operations. occurredMillis is the time of the last operation. */
    public record Aggregation(long startMillis, int operationCount) {}

    public AuditEvent(EventKey key, TypeDef type, String sourceMod, long occurredMillis,
                      String correlationId, EventKey parent, Long observationStartMillis,
                      List<Role> roles, List<Fact> facts, Payload payload) {
        this(key, type, sourceMod, occurredMillis, correlationId, parent, observationStartMillis,
                roles, facts, payload, null);
    }

    public AuditEvent {
        roles = List.copyOf(roles);
        facts = List.copyOf(facts);
    }
}
