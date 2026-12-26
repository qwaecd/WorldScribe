package cn.qwaecd.worldscribe.api.neoforge;

import cn.qwaecd.worldscribe.api.Position;

/** Immutable capture of one primary identity and an optional historical projection. */
public record BlockLocation(Position primary, Position worldSample) {
    /** An ambiguous input must abort the whole operation, never fall back to a world cell. */
    public static final class Unresolved extends IllegalStateException {
        public Unresolved(String reason) {
            super(reason);
        }
    }
}
