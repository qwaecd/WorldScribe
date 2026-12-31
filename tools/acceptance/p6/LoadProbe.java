package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.core.*;

import java.io.PrintStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

import static cn.qwaecd.worldscribe.storage.sqlite.ProbeData.*;

/** End-to-end disk benchmark. Never used during a game or a regular build. */
public final class LoadProbe {
    private static final int SEED = 50_000;
    private static final long SECOND = 1_000_000_000L;
    private final Path file;
    private final Mode mode;
    private final PrintStream out;
    private final AuditEngine engine;
    private final MeasuredStore store;
    private final AuditWriter[] writers;
    private final AuditReader reader;
    private long peakWal;
    private int issued;
    private final BitSet rejected = new BitSet();

    private LoadProbe(Path root, Mode mode, PrintStream out) throws Exception {
        this.mode = mode;
        this.out = out;
        file = root.resolve(mode + ".db");
        store = new MeasuredStore(new SqliteStorage(file));
        engine = new AuditEngine(SCOPE, registry(), store, AuditConfig.defaults());
        writers = writers(engine);
        reader = engine.session("worldscribe", Access.full()).readerFor(Access.full());
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        var root = folder("load");
        try (var out = new PrintStream(Files.newOutputStream(root.resolve("metrics.txt")), true)) {
            out.println("Java " + Runtime.version() + " " + System.getProperty("os.name") +
                    " heapLimit=" + Runtime.getRuntime().maxMemory() + " " + AuditConfig.defaults());
            boolean met = true;
            var modes = args.length == 0 ? List.of(Mode.values()) : Arrays.stream(args).map(Mode::valueOf).distinct().toList();
            for (var mode : modes) met &= new LoadProbe(root, mode, out).run();
            check(met, "Performance threshold missed. See " + root);
        }
    }

    private void log(String format, Object... fields) {
        String line = mode + " " + format.formatted(fields);
        out.println(line);
        System.out.println(line);
    }

    private boolean run() throws Exception {
        long empty;
        boolean met;
        try (engine) {
            try (var db = new Database(file, true)) {
                empty = db.scalar("PRAGMA page_count") * db.scalar("PRAGMA page_size");
                try (var row = db.query("SELECT sqlite_version()")) {
                    check(row.next(), "SQLite version unavailable");
                    log("SQLite=%s emptyBytes=%d", row.getString(1), empty);
                }
            }
            long start = System.nanoTime();
            for (; issued < SEED; issued++) {
                while (engine.health().pendingEvents() >= 4096) {
                    check(engine.health().accepting() && System.nanoTime() - start < 120 * SECOND, "Seed stalled");
                    Thread.sleep(1);
                }
                check(writers[issued % 4].trySubmit(draft(mode, issued)) instanceof Admission.Accepted, "seed rejected");
            }
            while (engine.health().pendingEvents() != 0) {
                check(System.nanoTime() - start < 120 * SECOND, "Seed drain timeout");
                Thread.sleep(1);
            }
            check(engine.health().committed() == SEED, "seed not committed");
            log("unpacedSeed=%d throughput=%.1f/s", SEED, SEED * (double) SECOND / (System.nanoTime() - start));
            met = phase(1000, 30);
            met &= phase(5000, 10);
            try (var db = new Database(file, false)) {
                long checkpoint = System.nanoTime();
                try (var row = db.query("PRAGMA wal_checkpoint(TRUNCATE)")) {
                    check(row.next() && row.getInt(1) == 0, "checkpoint busy");
                }
                double ms = (System.nanoTime() - checkpoint) / 1e6;
                long facts = db.scalar("SELECT count(*) FROM fact");
                long samples = db.scalar("SELECT count(*) FROM world_sample");
                int accepted = issued - rejected.cardinality();
                long pairs = issued / 4 - rejected.stream().filter(i -> i % 4 == 0).count();
                check(facts == accepted + pairs && samples == (mode == Mode.SAMPLED ? facts : 0), "fact/sample counts");
                long bytes = Files.size(file) - empty;
                double each = (double) bytes / accepted;
                log("events=%d facts=%d samples=%d dbGrowth=%d B/event=%.2f B/fact=%.2f " +
                                "peakObservedWal=%d checkpointMs=%.3f GiB30daysAt1eps=%.3f avgEps10GiB=%.3f",
                        accepted, facts, samples, bytes, each, (double) bytes / facts, peakWal, ms,
                        each * 2592000 / (1L << 30), ((10L << 30) - empty - peakWal) / each / 2592000);
            }
        }
        check(!engine.health().faulted(), "close failed: " + engine.lastFailure());
        verify(file, mode, issued, rejected);
        log("all events verified on reopen");
        return met;
    }

    private static double percentile(long[] nanos, double p) {
        return nanos[(int) Math.ceil(nanos.length * p) - 1] / 1e6;
    }

    private static long gcMillis() {
        return ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(bean -> Math.max(0, bean.getCollectionTime())).sum();
    }

    // Single writer, read out only after all receipts. No instrumentation in the production path.
    private record MeasuredStore(SqliteStorage storage, List<Long> nanos) implements AuditStore {
        MeasuredStore(SqliteStorage storage) { this(storage, new ArrayList<>()); }

        public List<CommitResult> write(List<AuditEvent> batch) throws Exception {
            long start = System.nanoTime();
            var results = storage.write(batch);
            nanos.add(System.nanoTime() - start);
            return results;
        }

        public void register(List<TypeDef> types) throws Exception { storage.register(types); }
        public Optional<CommitResult> verify(AuditEvent e) throws Exception { return storage.verify(e); }
        public Page find(String scope, Query q) throws Exception { return storage.find(scope, q); }
        public int purge(String scope, long before) throws Exception { return storage.purge(scope, before); }
        public void close() throws Exception { storage.close(); }
    }

    private boolean phase(int rate, int seconds) throws Exception {
        store.nanos().clear();
        int count = rate * seconds;
        var commits = new long[count];
        var submit = new long[count];
        var receipts = new CountDownLatch(count);
        int refused = 0, facts = 0;
        var failed = new AtomicReference<CommitResult>();
        long peakEvents = 0, peakBytes = 0, oldest = 0, heap = 0;
        var wal = Path.of(file + "-wal");
        long gc = gcMillis();
        long start = System.nanoTime();
        boolean readsMet;
        try (var executor = Executors.newSingleThreadExecutor()) {
            var reads = executor.submit(() -> queries(rate, start + seconds * SECOND));
            // Independent wall-clock schedule in 10 ms slices. Never throttle the input to match the disk.
            for (int n = 0; n < count; n++) {
                if (n % (rate / 100) == 0) {
                    long due = start + n * SECOND / rate;
                    while (due > System.nanoTime()) LockSupport.parkNanos(due - System.nanoTime());
                }
                int index = n;
                int i = issued++;
                Draft input = draft(mode, i);
                long sent = System.nanoTime();
                var result = writers[i % 4].trySubmit(input, outcome -> {
                    commits[index] = System.nanoTime() - sent;
                    if (outcome != CommitResult.COMMITTED) failed.compareAndSet(null, outcome);
                    receipts.countDown();
                });
                submit[n] = System.nanoTime() - sent;
                if (result instanceof Admission.Rejected r && r.reason() == Admission.Reason.OVERLOADED) {
                    rejected.set(i);
                    refused++;
                    receipts.countDown();
                } else {
                    check(result instanceof Admission.Accepted, "unexpected admission " + result);
                    facts += i % 4 == 0 ? 2 : 1;
                }
                if ((n + 1) % (rate / 100) == 0) {
                    Health h = engine.health();
                    peakEvents = Math.max(peakEvents, h.pendingEvents());
                    peakBytes = Math.max(peakBytes, h.pendingBytes());
                    oldest = Math.max(oldest, h.oldestMillis());
                    peakWal = Math.max(peakWal, Files.size(wal));
                    var mem = Runtime.getRuntime();
                    heap = Math.max(heap, mem.totalMemory() - mem.freeMemory());
                    if ((n + 1) % rate == 0) out.printf("%s rate=%d n=%d pending=%d bytes=%d committed=%d oldestMs=%d%n",
                            mode, rate, n + 1, h.pendingEvents(), h.pendingBytes(), h.committed(), h.oldestMillis());
                }
            }
            long last = System.nanoTime();
            check(receipts.await(60, TimeUnit.SECONDS), "drain timeout");
            long end = System.nanoTime();
            readsMet = reads.get(15, TimeUnit.SECONDS);
            Health h = engine.health();
            check(h.committed() == issued - rejected.cardinality() && h.pendingEvents() == 0
                            && h.rejected() == rejected.cardinality() && failed.get() == null,
                    "write mismatch " + h);
            var measured = Arrays.stream(commits).filter(t -> t > 0).sorted().toArray();
            check(measured.length == count - refused && measured.length > 0, "missing receipts");
            Arrays.sort(submit);
            double p99 = percentile(measured, .99);
            boolean pass = refused == 0 && p99 <= 250 && readsMet && last - start <= seconds * SECOND * 1.01;
            long[] batches = store.nanos().stream().mapToLong(Long::longValue).sorted().toArray();
            log("rate=%d batches=%d avgBatch=%.2f sqliteWriteMs p50=%.3f p99=%.3f max=%.3f retries=%d",
                    rate, batches.length, (double) measured.length / batches.length, percentile(batches,.5),
                    percentile(batches,.99), percentile(batches,1), h.retries());
            if (refused > 0) {
                Files.write(file.resolveSibling(mode + "-rejected.bits"), rejected.toByteArray());
                log("cumulative rejections=%s", h.rejections());
            }
            log("rate=%d duration=%ds committed=%d facts=%d rejected=%d elapsedMs=%.2f drainMs=%.2f " +
                            "commitMs p50=%.3f p95=%.3f p99=%.3f max=%.3f submitP99us=%.2f " +
                            "peakPending=%d peakBytes=%d oldestMs=%d sampledHeapMiB=%.1f gcMs=%d pass=%b",
                    rate, seconds, count - refused, facts, refused, (last - start) / 1e6, (end - last) / 1e6,
                    percentile(measured,.50), percentile(measured,.95), p99, percentile(measured,1),
                    percentile(submit,.99) * 1000, peakEvents, peakBytes, oldest, heap / 1048576.0,
                    gcMillis() - gc, pass);
            return pass;
        }
    }

    private boolean queries(int rate, long until) throws Exception {
        var cases = new LinkedHashMap<String, Query>();
        cases.put("hot", Query.at(cell(mode, 0, 0)));
        cases.put("sparse", Query.at(cell(mode, 3, 0)));
        cases.put("nether", Query.at(cell(mode, 2, 0)));
        cases.put("miss", Query.at(cell(mode, 3, 1000000)));
        cases.put("range", Query.all().range(START, START + 86_400_000L));
        cases.put("actor", Query.all().actor("executor", "player", PLAYER));
        cases.put("incident", Query.incidentAt(cell(Mode.GROUND, 0, 0)));
        Map<String, List<Long>> times = new LinkedHashMap<>();
        while (System.nanoTime() < until) {
            for (var entry : cases.entrySet()) {
                String name = entry.getKey();
                var q = entry.getValue().limit(5);
                long sent = System.nanoTime();
                var page = reader.find(q).toCompletableFuture().get(10, TimeUnit.SECONDS);
                times.computeIfAbsent(name, k -> new ArrayList<>()).add(System.nanoTime() - sent);
                int want = name.equals("miss") || name.equals("incident") && mode == Mode.LOCAL ? 0 :
                        name.equals("sparse") ? 1 : 5;
                check(page.events().size() == want, name + " wrong hit count");
                for (var row : page.events()) {
                    int i = Math.toIntExact(row.event().occurredMillis() - START);
                    check(row.event().equals(draft(mode, i).snapshot(SCOPE, producer(i), type(i))), "query contents");
                    if (q.position() != null) {
                        check(row.event().facts().stream().anyMatch(f -> q.position().equals(f.target().object().position())
                                || q.incident() && q.position().equals(f.worldSample())), "wrong target " + name);
                    }
                    if (q.actorId() != null) check(type(i) != DRILL, "wrong actor");
                }
                Thread.sleep(10);
            }
        }
        boolean met = times.size() == cases.size();
        for (var e : times.entrySet()) {
            long[] ns = e.getValue().stream().mapToLong(Long::longValue).sorted().toArray();
            log("rate=%d query=%s n=%d p50ms=%.3f p95ms=%.3f p99ms=%.3f", rate, e.getKey(), ns.length,
                    percentile(ns,.5), percentile(ns,.95), percentile(ns,.99));
            met &= ns.length >= 20 && percentile(ns,.95) <= 100;
        }
        return met;
    }
}
