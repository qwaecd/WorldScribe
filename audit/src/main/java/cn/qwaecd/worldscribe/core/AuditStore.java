package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;

import java.util.List;
import java.util.Optional;

/** Internal storage port. All mutations run on the sole writer, queries may run concurrently. */
public interface AuditStore extends AutoCloseable {
    /** Temporary contention affects the whole batch. Avoid treating every row as malformed. */
    final class Busy extends Exception {
        private static final long serialVersionUID = 1L;

        public Busy(Throwable cause) {
            super(cause);
        }
    }

    /** Permanent store failure. Halt admission and account for every outstanding event. */
    final class Unavailable extends Exception {
        private static final long serialVersionUID = 1L;

        public Unavailable(Throwable cause) {
            super(cause);
        }
    }

    void register(List<TypeDef> types) throws Exception;

    /** One result per input in input order. A thrown error may leave the commit outcome unknown. */
    List<CommitResult> write(List<AuditEvent> batch) throws Exception;

    /** Empty only when the key is known to be absent. Otherwise compare the complete event. */
    Optional<CommitResult> verify(AuditEvent event) throws Exception;

    /** Apply dimension and same-fact restrictions before paging. The core masks expanded events. */
    Page find(String scope, Query query) throws Exception;

    int purge(String scope, long beforeMillis) throws Exception;

    @Override
    void close() throws Exception;
}
