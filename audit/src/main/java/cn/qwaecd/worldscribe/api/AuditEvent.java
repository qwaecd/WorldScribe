package cn.qwaecd.worldscribe.api;

import java.util.List;

/** Immutable event in a server-assigned scope. Times are UTC epoch milliseconds. */
public record AuditEvent(EventKey key, TypeDef type, String sourceMod, long occurredMillis,
                         String correlationId, EventKey parent, Long observationStartMillis,
                         List<Role> roles, List<Fact> facts, Payload payload) {
    public AuditEvent {
        roles = List.copyOf(roles);
        facts = List.copyOf(facts);
    }
}
