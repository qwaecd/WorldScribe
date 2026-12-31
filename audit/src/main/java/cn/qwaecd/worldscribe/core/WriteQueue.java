package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.Admission.Reason;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

/**
 * One bounded admission queue. Its monitor protects accounting only. Storage calls, retry
 * delays and caller code never run while an admitting thread holds the monitor.
 */
final class WriteQueue {
    private record Pending(AuditEvent event, int bytes, long admittedAt, Consumer<CommitResult> observer) {}

    private final String scope;
    private final AuditStore store;
    private final AuditConfig limits;
    private final Deque<Pending> queue = new ArrayDeque<>();
    private final ThreadPoolExecutor observers;
    private final Map<String, Map<Reason, Long>> rejected = new HashMap<>();
    private final Map<String, Health.WriteProblems> problems = new HashMap<>();
    private final EnumMap<CommitResult, Long> counts = new EnumMap<>(CommitResult.class);
    private volatile boolean accepting = true;
    private volatile boolean faulted;
    private volatile String lastFailure;
    private int pending;
    private long bytes;
    private int reservedObservers;
    private long observerFailures;
    private long retries;
    private Pending oldest;
    private Thread worker;
    private ReadService reads;

    WriteQueue(String scope, AuditStore store, AuditConfig limits) {
        this.scope = scope;
        this.store = store;
        this.limits = limits;
        this.observers = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(limits.maxEvents()),
                Thread.ofPlatform().daemon().name("WorldScribe-receipts").factory());
    }

    void start(ReadService reads) {
        this.reads = reads;
        worker = Thread.ofPlatform().daemon().name("WorldScribe-write").start(this::run);
    }

    boolean accepting() {
        return accepting;
    }

    String lastFailure() {
        return lastFailure;
    }

    Admission submit(String producer, TypeDef type, Draft draft, Consumer<CommitResult> observer) {
        if (!accepting) return reject(producer, stoppedReason());
        if (draft == null) return reject(producer, Reason.INVALID);
        if (draft.oversized()) return reject(producer, Reason.TOO_LARGE);
        AuditEvent event;
        int size;
        try {
            event = draft.snapshot(scope, producer, type);
            size = Validation.estimate(event);
        } catch (IllegalArgumentException | NullPointerException malformed) {
            return reject(producer, Reason.INVALID);
        }
        if (size == 0) return new Admission.Unchanged();
        if (size > limits.maxBytes() || size > Validation.MAX_EVENT_BYTES) {
            return reject(producer, Reason.TOO_LARGE);
        }
        synchronized (this) {
            if (!accepting) return reject(producer, stoppedReason());
            if (pending >= limits.maxEvents() || size > limits.maxBytes() - bytes
                    || observer != null && reservedObservers >= limits.maxEvents()) {
                return reject(producer, Reason.OVERLOADED);
            }
            Pending item = new Pending(event, size, System.nanoTime(), observer);
            if (pending == 0) oldest = item;
            pending++;
            bytes += size;
            if (observer != null) reservedObservers++;
            queue.addLast(item);
            // Only the writer waits here. Later arrivals do not change the oldest deadline.
            if (queue.size() == 1 || batchReady()) notify();
        }
        return new Admission.Accepted(event.key());
    }

    private Reason stoppedReason() {
        return faulted ? Reason.STORAGE_UNAVAILABLE : Reason.CLOSED;
    }

    private synchronized Admission reject(String producer, Reason reason) {
        rejected.computeIfAbsent(producer, unused -> new EnumMap<>(Reason.class)).merge(reason, 1L, Long::sum);
        return new Admission.Rejected(reason);
    }

    private boolean batchReady() {
        return queue.size() >= Math.min(limits.batchEvents(), limits.maxEvents())
                || bytes >= Math.min(limits.batchBytes(), limits.maxBytes());
    }

    /** Wait only for the oldest item's deadline. A constant trickle never resets the deadline. */
    private synchronized List<Pending> nextBatch() throws InterruptedException {
        while (queue.isEmpty() && accepting) wait();
        if (queue.isEmpty()) return List.of();
        while (accepting && !batchReady()) {
            long left = limits.batchWait().toNanos() - (System.nanoTime() - oldest.admittedAt());
            if (left <= 0) break;
            TimeUnit.NANOSECONDS.timedWait(this, left);
        }
        List<Pending> result = new ArrayList<>(Math.min(queue.size(), limits.batchEvents()));
        long total = 0;
        while (!queue.isEmpty() && result.size() < limits.batchEvents()) {
            if (!result.isEmpty() && total + queue.getFirst().bytes() > limits.batchBytes()) break;
            Pending next = queue.removeFirst();
            result.add(next);
            total += next.bytes();
        }
        // pending and bytes still include this batch until its outcome is known.
        return result;
    }

    private void run() {
        try {
            while (true) {
                List<Pending> batch = nextBatch();
                if (batch.isEmpty()) break;
                List<CommitResult> results = persist(batch.stream().map(Pending::event).toList(), 0);
                finish(batch, results);
            }
        } catch (Exception failure) {
            fault(failure);
        } finally {
            observers.shutdown();
            reads.shutdown();
            try {
                reads.awaitTermination();
                store.close();
            } catch (Exception failure) {
                fault(failure);
            }
        }
    }

    /**
     * Unknown commits must be checked by original key. Only confirmed-absent events may be
     * retried. Split rolled-back batches so one malformed event cannot starve healthy events.
     */
    private List<CommitResult> persist(List<AuditEvent> events, int attempt) {
        if (faulted) return Collections.nCopies(events.size(), CommitResult.FAILED);
        boolean busy = false;
        List<CommitResult> result;
        try {
            result = new ArrayList<>(store.write(events));
            if (result.size() != events.size() || result.contains(null)) {
                throw new IllegalStateException("Wrong number of storage outcomes");
            }
        } catch (Exception failure) {
            busy = failure instanceof AuditStore.Busy;
            noteFailure(failure);
            result = new ArrayList<>(Collections.nCopies(events.size(), CommitResult.UNKNOWN));
        }
        List<Integer> absent = new ArrayList<>();
        for (int i = 0; i < events.size(); i++) {
            if (result.get(i) != CommitResult.UNKNOWN) continue;
            try {
                Optional<CommitResult> known = store.verify(events.get(i));
                if (known.isPresent()) result.set(i, known.get());
                else {
                    result.set(i, CommitResult.FAILED);
                    absent.add(i);
                }
            } catch (Exception verificationFailed) {
                noteFailure(verificationFailed);
            }
        }
        if (absent.isEmpty() || faulted) return result;
        boolean split = !busy && events.size() > 1;
        if (!split && attempt >= limits.retries()) return result;
        if (!split) {
            try {
                Thread.sleep(Math.min(100L, 5L * (attempt + 1)));
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return result;
            }
        }
        int width = split ? (absent.size() + 1) / 2 : absent.size();
        for (int start = 0; start < absent.size(); start += width) {
            List<Integer> group = absent.subList(start, Math.min(absent.size(), start + width));
            synchronized (this) {
                retries += group.size();
                for (int i : group) problem(events.get(i), null);
            }
            List<CommitResult> outcomes = persist(group.stream().map(events::get).toList(),
                    split ? 0 : attempt + 1);
            for (int i = 0; i < group.size(); i++) result.set(group.get(i), outcomes.get(i));
        }
        return result;
    }

    private void noteFailure(Exception failure) {
        lastFailure = failure.toString();
        if (failure instanceof AuditStore.Unavailable) fault(failure);
    }

    // Called under the accounting lock only on exceptional paths. Null means a retry, not a result.
    private void problem(AuditEvent event, CommitResult outcome) {
        String producer = event.key().producer();
        var prior = problems.getOrDefault(producer, new Health.WriteProblems(0, 0, 0, 0, null, null));
        problems.put(producer, new Health.WriteProblems(
                prior.retries() + (outcome == null ? 1 : 0),
                prior.failed() + (outcome == CommitResult.FAILED ? 1 : 0),
                prior.unknown() + (outcome == CommitResult.UNKNOWN ? 1 : 0),
                prior.conflicts() + (outcome == CommitResult.CONFLICT ? 1 : 0),
                outcome == null ? prior.lastEventId() : event.key().eventId(),
                outcome == null ? prior.lastOutcome() : outcome));
    }

    private void finish(List<Pending> batch, List<CommitResult> results) {
        synchronized (this) {
            for (int i = 0; i < batch.size(); i++) {
                pending--;
                bytes -= batch.get(i).bytes();
                counts.merge(results.get(i), 1L, Long::sum);
                switch (results.get(i)) {
                    case FAILED, UNKNOWN, CONFLICT -> problem(batch.get(i).event(), results.get(i));
                    default -> { }
                }
            }
            oldest = queue.peekFirst();
        }
        for (int i = 0; i < batch.size(); i++) {
            Consumer<CommitResult> observer = batch.get(i).observer();
            CommitResult result = results.get(i);
            if (observer != null) observers.execute(() -> notifyObserver(observer, result));
        }
    }

    private void notifyObserver(Consumer<CommitResult> observer, CommitResult result) {
        try {
            observer.accept(result);
        } catch (RuntimeException failure) {
            synchronized (this) {
                observerFailures++;
            }
        } finally {
            synchronized (this) {
                reservedObservers--;
            }
        }
    }

    synchronized Health health() {
        Map<String, Map<Reason, Long>> snapshot = new HashMap<>();
        rejected.forEach((source, values) -> snapshot.put(source, Map.copyOf(values)));
        long wait = oldest == null ? 0 : TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - oldest.admittedAt());
        return new Health(accepting, faulted, pending, bytes, wait, count(CommitResult.COMMITTED),
                count(CommitResult.ALREADY_COMMITTED), count(CommitResult.CONFLICT),
                count(CommitResult.FAILED), count(CommitResult.UNKNOWN), retries, observerFailures,
                Map.copyOf(snapshot), Map.copyOf(problems));
    }

    private long count(CommitResult result) {
        return counts.getOrDefault(result, 0L);
    }

    private void fault(Exception failure) {
        lastFailure = failure.toString();
        faulted = true;
        stop();
    }

    synchronized void stop() {
        accepting = false;
        notifyAll();
        reads.shutdown();
    }

    void close() {
        stop();
        long started = System.nanoTime();
        try {
            if (!worker.join(limits.shutdownWait())) {
                fault(new TimeoutException("Audit shutdown timed out, check outstanding records"));
                return;
            }
            long left = limits.shutdownWait().toNanos() - (System.nanoTime() - started);
            if (left > 0) observers.awaitTermination(left, TimeUnit.NANOSECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fault(interrupted);
        }
    }
}
