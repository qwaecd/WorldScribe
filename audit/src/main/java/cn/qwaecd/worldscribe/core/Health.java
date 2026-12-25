package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.Admission;

import java.util.Map;

/** Totals are per server session. Pending includes the batch currently being persisted. */
public record Health(boolean accepting, boolean faulted, int pendingEvents, long pendingBytes,
                     long oldestMillis, long committed, long alreadyCommitted, long conflicts,
                     long failed, long unknown, long retries, long observerFailures,
                     Map<String, Map<Admission.Reason, Long>> rejections) {
    public long rejected() {
        return rejections.values().stream().flatMap(counts -> counts.values().stream())
                .mapToLong(Long::longValue).sum();
    }
}
