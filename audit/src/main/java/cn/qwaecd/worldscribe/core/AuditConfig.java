package cn.qwaecd.worldscribe.core;

import java.time.Duration;

/** Operational limits per server instance. Both byte and event limits include in-flight writes. */
public record AuditConfig(int maxEvents, long maxBytes, int batchEvents, long batchBytes,
                          Duration batchWait, Duration shutdownWait, int readThreads,
                          int readBacklog, int maxPageSize, int retries) {
    public AuditConfig {
        if (maxEvents <= 0 || maxBytes <= 0 || batchEvents <= 0 || batchBytes <= 0
                || !batchWait.isPositive() || !shutdownWait.isPositive() || readThreads <= 0
                || readBacklog <= 0 || maxPageSize <= 0 || retries < 0 || retries > 32) {
            throw new IllegalArgumentException("Invalid audit limits");
        }
        batchWait.toNanos();
        shutdownWait.toNanos();
    }

    public static AuditConfig defaults() {
        return new AuditConfig(8192, 32L << 20, 128, 512L << 10, Duration.ofMillis(50),
                Duration.ofSeconds(10), 2, 32, 100, 2);
    }
}
