package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.core.AuditStore;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** SQLite implementation of the session's storage port. The core owns batching, retries and read concurrency. */
public final class SqliteStorage implements AuditStore {
    private final Path file;
    private final Database writer;
    private final Set<TypeDef> registered = new HashSet<>();
    private volatile boolean closed;

    public SqliteStorage(Path file) throws SQLException, IOException {
        this.file = file.toAbsolutePath().normalize();
        Files.createDirectories(this.file.getParent());
        writer = new Database(this.file, false);
        try {
            Schema.open(writer, this.file);
        } catch (Throwable failure) {
            writer.close();
            throw failure;
        }
    }

    @Override
    public synchronized void register(List<TypeDef> types) throws SQLException {
        ensureOpen();
        writer.transaction(() -> {
            var batch = new EventWriter(writer);
            for (TypeDef type : types) batch.register(type);
            return null;
        });
        registered.addAll(types);
    }

    @Override
    public synchronized List<CommitResult> write(List<AuditEvent> events) throws SQLException, Unavailable, Busy {
        ensureOpen();
        try {
            return writer.transaction(() -> {
                var batch = new EventWriter(writer);
                List<CommitResult> results = new ArrayList<>(events.size());
                for (AuditEvent event : events) {
                    if (!registered.contains(event.type()) || event.facts().isEmpty()) {
                        throw new SQLException("Unknown type or empty event: " + event.key());
                    }
                    results.add(batch.insert(event));
                }
                return List.copyOf(results);
            });
        } catch (SQLException failure) {
            // SQLite stores the primary result code in the least significant byte.
            switch (failure.getErrorCode() & 255) {
                case 5, 6 -> throw new Busy(failure); // BUSY, LOCKED
                case 8, 10, 11, 13, 14, 26 -> throw new Unavailable(failure); // READONLY, IOERR, CORRUPT, FULL, CANTOPEN, NOTADB
                default -> throw failure;
            }
        }
    }

    @Override
    public Optional<CommitResult> verify(AuditEvent event) throws SQLException {
        ensureOpen();
        try (var reader = new Database(file, true)) {
            return EventReader.verify(reader, event);
        }
    }

    @Override
    public Page find(String scope, Query query) throws SQLException {
        ensureOpen();
        try (var reader = new Database(file, true)) {
            return EventReader.find(reader, scope, query);
        }
    }

    @Override
    public synchronized int purge(String scope, long beforeMillis) throws SQLException {
        ensureOpen();
        // Cascades remove the whole group. Type and space IDs remain valid for all survivors.
        return writer.transaction(() ->
                writer.update("DELETE FROM event WHERE scope=? AND occurred_ms<?", scope, beforeMillis));
    }

    private void ensureOpen() throws SQLException {
        if (closed) throw new SQLException("Session storage is closed");
    }

    @Override
    public synchronized void close() throws SQLException {
        if (closed) return;
        closed = true;
        writer.close();
    }
}
