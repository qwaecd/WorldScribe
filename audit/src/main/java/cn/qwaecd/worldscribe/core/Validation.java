package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/** Validation is linear in the bounded draft size. No encoding, I/O or game callbacks here. */
final class Validation {
    private static final Pattern MOD = Pattern.compile("[a-z0-9_.-]+");
    private static final Pattern KEY = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");
    static final int MAX_EVENT_BYTES = 256 * 1024;

    private Validation() {}

    static void producer(String value) {
        text(value);
        require(MOD.matcher(value).matches());
    }

    static void type(TypeDef type) {
        key(type.key());
        require(type.revision() > 0 && type.tags().size() <= 64);
        text(type.fallbackName());
        optional(type.unit());
        type.tags().forEach(Validation::key);
    }

    static void query(Query query) {
        require(query.targets() != null && query.actors() != null && query.types() != null);
        if (query.position() != null) position(query.position());
        if (query.key() != null) identity(query.key());
        optional(query.role());
        optional(query.actorId());
        optional(query.actorKind());
        optional(query.typeKey());
        var group = query.types().group();
        if (group != null) {
            require(!group.isEmpty() && group.size() <= 256);
            group.forEach(Validation::key);
        }
        optional(query.objectKind());
        optional(query.sourceMod());
        optional(query.tag());
        optional(query.resource());
        optional(query.objectId());
        optional(query.subjectId());
        if (query.revision() != null) require(query.revision() > 0 && query.typeKey() != null);
        if (query.dimensions() != null) {
            require(query.dimensions().size() <= 256);
            query.dimensions().forEach(Validation::key);
        }
    }

    /** Returns zero only when all facts are verified no-op state changes. */
    static int estimate(AuditEvent event) {
        int bytes = 256 + identity(event.key()) + optional(event.sourceMod()) + optional(event.correlationId());
        if (event.parent() != null) {
            require(event.key().scope().equals(event.parent().scope()) && !event.key().equals(event.parent()));
            bytes += identity(event.parent());
        }
        if (event.payload() != null) {
            Payload payload = event.payload();
            require(payload.version() > 0);
            bytes += text(payload.codec()) + payload.size();
        }
        boolean observation = event.observationStartMillis() != null;
        if (observation) require(event.observationStartMillis() <= event.occurredMillis());
        if (event.aggregation() != null) {
            require(!observation && event.aggregation().operationCount() >= 2
                    && event.aggregation().startMillis() <= event.occurredMillis());
            bytes += 32;
        }
        for (Role role : event.roles()) {
            if (bytes > MAX_EVENT_BYTES) return bytes;
            require(role.evidence() != null);
            bytes += 48 + text(role.key()) + ref(role.who());
            if (role.relatedTo() != null) bytes += ref(role.relatedTo());
        }
        require(!event.facts().isEmpty());
        Map<Integer, Fact> movements = null;
        int unchanged = 0;
        for (Fact fact : event.facts()) {
            if (bytes > MAX_EVENT_BYTES) return bytes;
            require(fact.basis() != null && observation == (fact.basis() == Basis.OBSERVATION));
            Target target = fact.target();
            bytes += 128 + ref(target.object()) + text(target.facet()) + optional(target.part());
            if (target.subject() != null) bytes += ref(target.subject());
            if (fact.worldSample() != null) {
                Position primary = target.object().position();
                Position sample = fact.worldSample();
                require(primary != null && !primary.isWorld() && sample.isWorld()
                        && primary.dimension().equals(sample.dimension()));
                bytes += position(sample);
            }
            switch (fact.change()) {
                case State state -> {
                    bytes += value(state.before()) + value(state.after());
                    if (state.before().equals(state.after())) {
                        require(!Value.UNKNOWN.equals(state.before()));
                        unchanged++;
                    }
                    if (fact.basis() == Basis.BEFORE_AFTER) {
                        require(!Value.UNKNOWN.equals(state.before()) && !Value.UNKNOWN.equals(state.after()));
                    }
                }
                case Amount amount -> {
                    Resource resource = amount.resource();
                    bytes += 64 + text(resource.kind()) + text(resource.key()) + optional(resource.variant())
                            + text(amount.unit());
                    require(amount.measure() != null && amount.signedDelta() != 0
                            && amount.signedDelta() != Long.MIN_VALUE);
                    if (amount.movementNo() != null) {
                        require(!observation && amount.movementNo() >= 0 && amount.measure() == Measure.STOCK);
                        if (movements == null) movements = new HashMap<>();
                        pair(movements, fact, amount);
                    }
                }
                case Occurrence ignored -> require(fact.basis() == Basis.CONFIRMED);
            }
        }
        if (movements != null) require(movements.values().stream().allMatch(java.util.Objects::isNull));
        require(unchanged == 0 || unchanged == event.facts().size());
        return unchanged == 0 ? bytes : 0;
    }

    // A present key mapped to null marks a completed pair. A third endpoint is invalid.
    private static void pair(Map<Integer, Fact> pairs, Fact fact, Amount amount) {
        Integer id = amount.movementNo();
        if (!pairs.containsKey(id)) {
            pairs.put(id, fact);
            return;
        }
        Fact first = pairs.put(id, null);
        require(first != null && !first.target().equals(fact.target()));
        Amount opposite = (Amount) first.change();
        require(opposite.resource().equals(amount.resource()) && opposite.unit().equals(amount.unit())
                && opposite.signedDelta() == -amount.signedDelta());
    }

    private static int identity(EventKey id) {
        return text(id.scope()) + text(id.producer()) + text(id.eventId());
    }

    private static int position(Position pos) {
        int bytes = 40 + key(pos.dimension()) + key(pos.scheme());
        if (pos.isWorld()) {
            require("".equals(pos.instance()));
            return bytes;
        }
        return bytes + text(pos.instance());
    }

    private static int ref(Ref ref) {
        require(ref.id() != null || ref.position() != null);
        return 48 + text(ref.kind()) + optional(ref.id()) + optional(ref.model())
                + (ref.position() != null ? position(ref.position()) : 0);
    }

    private static int value(Value value) {
        String s = value.text();
        return switch (value.kind()) {
            case UNKNOWN, ABSENT -> {
                require(s == null);
                yield 24;
            }
            case TEXT -> 24 + checkedString(s);
            case KEY -> 24 + key(s);
            case BOOLEAN -> {
                require("true".equals(s) || "false".equals(s));
                yield 64;
            }
            case INTEGER -> {
                int bytes = text(s);
                require(Long.toString(Long.parseLong(s)).equals(s));
                yield 24 + bytes;
            }
        };
    }

    private static int key(String value) {
        int bytes = text(value);
        require(KEY.matcher(value).matches());
        return bytes;
    }

    private static int optional(String value) {
        return value == null ? 0 : text(value);
    }

    private static int text(String value) {
        int bytes = checkedString(value);
        require(!value.isBlank());
        return bytes;
    }

    private static int checkedString(String value) {
        require(value != null && value.length() <= 4096);
        // Malformed UTF-16 would be replaced by the JDBC UTF-8 encoder on round trip.
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            require(c != 0);
            if (Character.isSurrogate(c)) {
                require(Character.isHighSurrogate(c) && ++i < value.length()
                        && Character.isLowSurrogate(value.charAt(i)));
            }
        }
        return 40 + value.length() * 3;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid audit fields");
    }
}
