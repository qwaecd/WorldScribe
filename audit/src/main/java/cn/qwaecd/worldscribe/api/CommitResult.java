package cn.qwaecd.worldscribe.api;

/** UNKNOWN means the outcome could not be established, never a reason to change keys. */
public enum CommitResult {
    COMMITTED, ALREADY_COMMITTED, CONFLICT, FAILED, UNKNOWN
}
