package cn.qwaecd.worldscribe.api;

public sealed interface Admission {
    /** Accepted into memory. A crash may lose an uncommitted event. */
    record Accepted(EventKey key) implements Admission {}
    record Rejected(Reason reason) implements Admission {}
    record Unchanged() implements Admission {}

    enum Reason {
        CLOSED, INVALID, TOO_LARGE, OVERLOADED, STORAGE_UNAVAILABLE, FAKE_PLAYER, UNRESOLVED
    }
}
