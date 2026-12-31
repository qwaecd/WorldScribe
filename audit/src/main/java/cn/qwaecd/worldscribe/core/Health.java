package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.Admission;
import cn.qwaecd.worldscribe.api.CommitResult;

import java.util.Map;

/** Totals are per server session. Pending includes the batch currently being persisted. */
public record Health(boolean accepting, boolean faulted, int pendingEvents, long pendingBytes,
                     long oldestMillis, long committed, long alreadyCommitted, long conflicts,
                     long failed, long unknown, long retries, long observerFailures,
                     Map<String, Map<Admission.Reason, Long>> rejections,
                     Map<String, WriteProblems> writeProblems) {
    /** One entry per affected producer. A successful retry does not count as a lost event. */
    public record WriteProblems(long retries, long failed, long unknown, long conflicts,
                                String lastEventId, CommitResult lastOutcome) {}

    public long rejected() {
        return rejections.values().stream().flatMap(counts -> counts.values().stream())
                .mapToLong(Long::longValue).sum();
    }
}
