package cn.qwaecd.worldscribe.api;

import java.util.function.Consumer;

@FunctionalInterface
public interface AuditWriter {
    /** An observer, if supplied, runs asynchronously only for accepted submissions. */
    Admission trySubmit(Draft draft, Consumer<CommitResult> observer);

    default Admission trySubmit(Draft draft) {
        return trySubmit(draft, null);
    }
}
