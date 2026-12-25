package cn.qwaecd.worldscribe.api;

import java.util.HashSet;
import java.util.Set;

/** Null dimensions permit all targets. An empty set grants no access. */
public record Access(Set<String> dimensions, boolean privatePayload) {
    public Access {
        if (dimensions != null) dimensions = Set.copyOf(dimensions);
    }

    public static Access none() { return dimensions(Set.of()); }
    /** All public history. Both parties must explicitly opt in to private payloads. */
    public static Access full() { return new Access(null, false); }
    public static Access dimensions(Set<String> allowed) { return new Access(Set.copyOf(allowed), false); }

    public boolean denied() { return dimensions != null && dimensions.isEmpty(); }

    public Access intersect(Access other) {
        Set<String> result = dimensions;
        if (result == null) {
            result = other.dimensions;
        } else if (other.dimensions != null) {
            result = new HashSet<>(result);
            result.retainAll(other.dimensions);
        }
        return new Access(result, privatePayload && other.privatePayload);
    }
}
