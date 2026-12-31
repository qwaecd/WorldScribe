package p6game;

import java.util.concurrent.ConcurrentLinkedQueue;

public final class Metrics {
    public interface Timestamp {
        long p6game$admittedAt();
    }
    public static final ConcurrentLinkedQueue<String> batches = new ConcurrentLinkedQueue<>();
    public static volatile int step;
}
