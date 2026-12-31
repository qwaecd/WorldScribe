package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.core.*;
import org.sqlite.SQLiteConnection;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.locks.LockSupport;

import static cn.qwaecd.worldscribe.storage.sqlite.ProbeData.*;

/** The parent only terminates its own isolated probe JVM. Never accepts a world path or PID. */
public final class RecoveryProbe {
    private static final Mode MODE = Mode.SAMPLED;
    private static final AuditConfig LIMITS = AuditConfig.defaults();

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        if (args.length != 0) {
            check(args.length == 2 && args[0].equals("--worker"), "No command line parameters expected");
            child(Path.of("events.db"), Integer.parseInt(args[1]));
            return;
        }
        var dir = folder("recovery");
        try (var out = new PrintStream(Files.newOutputStream(dir.resolve("metrics.txt")), true)) {
            for (int rate : List.of(1000, 5000, 0)) crash(dir, rate, out);
            overload(dir, true, out);
            overload(dir, false, out);
            drainAndRestore(dir, out);
        }
    }

    private static void log(PrintStream out, String format, Object... values) {
        String line = format.formatted(values);
        out.println(line);
        System.out.println(line);
    }

    private static void drainAndRestore(Path root, PrintStream out) throws Exception {
        Path save = Files.createDirectory(root.resolve("original"));
        Path db = save.resolve("events.db");
        Files.writeString(save.resolve("scope"), SCOPE);
        var engine = new AuditEngine(SCOPE, registry(), new SqliteStorage(db), LIMITS);
        int pending;
        long start;
        try (engine) {
            var writers = writers(engine);
            for (int i = 0; i < LIMITS.maxEvents(); i++) {
                check(writers[i % 4].trySubmit(draft(MODE, i)) instanceof Admission.Accepted, "pre-shutdown submit");
            }
            pending = engine.health().pendingEvents();
            start = System.nanoTime();
        }
        long elapsed = System.nanoTime() - start;
        var status = engine.health();
        check(pending > 0 && elapsed <= LIMITS.shutdownWait().toNanos() && !status.faulted()
                && status.pendingEvents() == 0 && status.committed() == LIMITS.maxEvents(), "drain " + status);
        Path backup = copy(save, root.resolve("backup"));
        Path restored = copy(backup, root.resolve("restored"));
        check(Files.readString(restored.resolve("scope")).equals(SCOPE), "restore identity");
        verify(restored.resolve("events.db"), MODE, LIMITS.maxEvents());
        verify(db, MODE, LIMITS.maxEvents());
        log(out, "close pending=%d elapsedMs=%.3f committed=%d restored=verified", pending, elapsed / 1e6, status.committed());
    }

    private static Path copy(Path source, Path dest) throws Exception {
        Files.createDirectory(dest);
        try (var paths = Files.list(source)) {
            for (var p : paths.toList()) Files.copy(p, dest.resolve(p.getFileName()));
        }
        return dest;
    }

    // Hold a real WAL writer lock, fill the queue, then release before the retry budget expires.
    private static void overload(Path root, boolean bytes, PrintStream out) throws Exception {
        Path db = root.resolve(bytes ? "bytes.db" : "count.db");
        var engine = new AuditEngine(SCOPE, registry(), new SqliteStorage(db), LIMITS);
        int accepted = 0;
        try (engine; var lock = new Database(db, false)) {
            var writer = engine.session("worldscribe").bind(STOCK);
            var payload = new Payload("p6:data", 1, new byte[65536]);
            lock.exec("BEGIN IMMEDIATE");
            long start = System.nanoTime();
            Health full;
            try {
                for (int i = 0; i <= LIMITS.maxEvents(); i++) {
                    Draft draft = draft(MODE, i * 4);
                    if (bytes) draft.payload(payload);
                    var result = writer.trySubmit(draft);
                    if (result instanceof Admission.Rejected r) {
                        check(r.reason() == Admission.Reason.OVERLOADED, "unexpected rejection " + r);
                        break;
                    }
                    check(result instanceof Admission.Accepted, "unexpected admission");
                    accepted++;
                }
                full = engine.health();
                check(full.rejections().get("worldscribe").get(Admission.Reason.OVERLOADED) == 1
                        && full.pendingEvents() == accepted && full.pendingBytes() <= LIMITS.maxBytes()
                        && (bytes ? accepted < LIMITS.maxEvents() : accepted == LIMITS.maxEvents()), "accounting " + full);
                // Batch preparation, the SQLite busy timeout and thread scheduling all vary.
                // Release on an observed retry so the test cannot accidentally skip contention.
                long deadline = System.nanoTime() + LIMITS.shutdownWait().toNanos();
                while (engine.health().retries() == 0 && System.nanoTime() < deadline) {
                    check(engine.health().accepting(), "writer stopped under lock: " + engine.lastFailure());
                    Thread.sleep(2);
                }
                check(engine.health().retries() > 0, "no retry under the held writer lock");
            } finally {
                lock.exec("ROLLBACK");
            }
            long unlock = System.nanoTime();
            while (engine.health().pendingEvents() > 0 && System.nanoTime() - unlock < LIMITS.shutdownWait().toNanos()) {
                Thread.sleep(5);
            }
            Health h = engine.health();
            check(h.committed() == accepted && h.retries() > 0 && h.failed() == 0 && h.pendingEvents() == 0,
                    "drain after contention " + h);
            var diagnostics = h.writeProblems().get("worldscribe");
            check(diagnostics.retries() == h.retries() && diagnostics.lastOutcome() == null, "retry diagnostics");
            log(out, "limit=%s pending=%d bytes=%d rejected=%d retries=%d lockMs=%.2f drainMs=%.2f",
                    bytes ? "bytes" : "count", accepted, full.pendingBytes(), h.rejected(), h.retries(),
                    (unlock - start) / 1e6, (System.nanoTime() - unlock) / 1e6);
        }
        integrity(db);
        try (var read = new Database(db, true)) {
            check(read.scalar("SELECT count(*) FROM event") == accepted
                    && read.scalar("SELECT count(*) FROM fact") == accepted * 2L
                    && read.scalar("SELECT count(*) FROM world_sample") == accepted * 2L
                    && read.scalar("SELECT count(*) FROM event WHERE event_id=?", id(5000 + accepted * 4)) == 0,
                    "rejected or partial event");
        }
    }

    private static void crash(Path root, int rate, PrintStream out) throws Exception {
        Path dir = Files.createDirectory(root.resolve("cut-" + rate));
        Path ledger = dir.resolve("receipts.txt");
        Path db = dir.resolve("events.db");
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx256m", "-cp", System.getProperty("java.class.path"), RecoveryProbe.class.getName(),
                "--worker", Integer.toString(rate)).directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        // Each accepted key and confirmed commit leaves the child process before the cut.
        var done = new CompletableFuture<Void>();
        Thread.ofPlatform().daemon().start(() -> {
            try (var lines = process.inputReader(); var log = Files.newBufferedWriter(ledger)) {
                String line;
                while ((line = lines.readLine()) != null) {
                    log.write(line);
                    log.newLine();
                    if (line.equals("CUT")) {
                        log.flush();
                        process.destroyForcibly();
                    }
                }
                done.complete(null);
            } catch (Exception failure) {
                done.completeExceptionally(failure);
            }
        });
        try {
            check(process.waitFor(30, TimeUnit.SECONDS), "child timeout");
            done.get(5, TimeUnit.SECONDS);
        } finally {
            if (process.isAlive()) process.destroyForcibly().waitFor();
        }

        var lines = Files.readAllLines(ledger);
        check(lines.contains("CUT") && process.exitValue() != 0, "child not cut");
        Map<String, Long> accepted = new LinkedHashMap<>();
        Set<String> confirmed = new HashSet<>();
        for (String line : lines) {
            if (line.equals("CUT")) continue;
            String[] fields = line.split(" ");
            if (fields[0].equals("A")) {
                check(fields[1].equals(id(5000 + accepted.size())), "unexpected admission");
                accepted.put(fields[1], Long.parseLong(fields[2]));
            } else {
                check(fields[0].equals("COMMITTED") && confirmed.add(fields[1]), "unexpected receipt " + line);
            }
        }
        check(!confirmed.isEmpty() && accepted.keySet().containsAll(confirmed), "no confirmed prefix");
        Set<String> recovered = new HashSet<>();
        try (var store = new SqliteStorage(db); var reader = new Database(db, true);
             var rows = reader.query("SELECT event_id FROM event")) {
            while (rows.next()) recovered.add(rows.getString(1));
        }
        check(accepted.keySet().containsAll(recovered) && recovered.containsAll(confirmed), "lost confirmed / unexpected key");
        verify(db, MODE, recovered.size());
        var lost = accepted.entrySet().stream().filter(e -> !recovered.contains(e.getKey())).toList();
        double span = lost.isEmpty() ? 0 : (lost.getLast().getValue() - lost.getFirst().getValue()) / 1e6;
        check(rate != 0 || recovered.size() == 1024 && !lost.isEmpty(), "transaction not interrupted");
        log(out, "cut=%s accepted=%d confirmed=%d recovered=%d unconfirmedRecovered=%d lost=%d lossSpanMs=%.3f confirmedLost=0",
                rate == 0 ? "inside transaction" : rate + "/s", accepted.size(), confirmed.size(), recovered.size(),
                recovered.size() - confirmed.size(), lost.size(), span);
    }

    private static void child(Path file, int rate) throws Exception {
        check(Files.notExists(file), "existing database");
        var store = new SqliteStorage(file);
        var engine = new AuditEngine(SCOPE, registry(), store, LIMITS);
        var writers = writers(engine);
        int count = rate == 0 ? 1024 : rate + 37;
        long start = System.nanoTime();
        for (int i = 0; i < count; i++) {
            if (rate > 0) {
                long due = start + i * 1_000_000_000L / rate;
                while (due > System.nanoTime()) LockSupport.parkNanos(due - System.nanoTime());
            }
            send(writers, i);
        }
        if (rate == 0) {
            while (engine.health().committed() != count) Thread.sleep(1);
            // Stop just after the final event header, before the two facts and samples are inserted.
            var writer = SqliteStorage.class.getDeclaredField("writer");
            writer.setAccessible(true);
            var connection = Database.class.getDeclaredField("connection");
            connection.setAccessible(true);
            var sqlite = (SQLiteConnection) connection.get(writer.get(store));
            var entered = new CountDownLatch(1);
            var hold = new CountDownLatch(1);
            sqlite.addUpdateListener((type, db, table, row) -> {
                if (table.equals("event")) {
                    entered.countDown();
                    try {
                        hold.await(20, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            });
            send(writers, count);
            check(entered.await(5, TimeUnit.SECONDS), "no open transaction");
        }
        System.out.println("CUT");
        Thread.sleep(20_000);
    }

    private static void send(AuditWriter[] writers, int i) {
        String key = id(i + 5000);
        var result = writers[i % 4].trySubmit(draft(MODE, i), outcome -> System.out.println(outcome + " " + key));
        check(result instanceof Admission.Accepted, "child admission");
        System.out.println("A " + key + " " + System.nanoTime());
    }
}
