package p6game;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class Metrics {
    public interface Timestamp {
        long p6game$admittedAt();
    }
    private record Batch(int step, long done, long[] admitted) {}
    private static final ConcurrentLinkedQueue<Batch> batches = new ConcurrentLinkedQueue<>();
    private static volatile int step;
    private static long sustained, burst, end;

    static void begin(int tick, long now) {
        step = tick;
        if (tick == 100) sustained = now;
        if (tick == 700) burst = now;
        if (tick == 900) end = now;
    }

    public static void observe(List<?> pending) {
        long done = System.nanoTime();
        int tick = step;
        long[] admitted = new long[pending.size()];
        for (int i = 0; i < admitted.length; i++) {
            admitted[i] = ((Timestamp) pending.get(i)).p6game$admittedAt();
        }
        batches.add(new Batch(tick, done, admitted));
    }

    static void dump() {
        var snapshot = List.copyOf(batches);
        for (var batch : snapshot) {
            System.out.println("P6 B " + batch.step + " " + batch.admitted.length + " "
                    + (batch.done - batch.admitted[0]));
        }
        latency(snapshot, 100, sustained, burst);
        latency(snapshot, 700, burst, end);
    }

    private static void latency(List<Batch> snapshot, int tick, long start, long stop) {
        long[] ns = snapshot.stream().flatMapToLong(b -> Arrays.stream(b.admitted)
                .filter(t -> t >= start && t < stop).map(t -> b.done - t)).sorted().toArray();
        if (ns.length > 0) {
            System.out.println("P6 L " + tick + " " + ns.length + " " + ns[(int) Math.ceil(ns.length * .99) - 1]);
        }
    }
}
