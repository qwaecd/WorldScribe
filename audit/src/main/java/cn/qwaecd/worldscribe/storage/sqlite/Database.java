package cn.qwaecd.worldscribe.storage.sqlite;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

/** One connection and its statements. The writer lives for one session, a reader for one page. */
final class Database implements AutoCloseable {
    private final Connection connection;
    private final Map<String, PreparedStatement> statements = new HashMap<>();

    Database(Path file, boolean reader) throws SQLException {
        try {
            // A nested mod dependency is not necessarily visible to JDBC service discovery.
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("Missing SQLite JDBC driver", e);
        }
        connection = DriverManager.getConnection("jdbc:sqlite:" + file.toUri()
                + (reader ? "?mode=ro" : ""));
        try {
            exec("PRAGMA busy_timeout = 250");
            exec("PRAGMA foreign_keys = ON");
            if (reader) {
                exec("PRAGMA query_only = ON");
                // Pin the same WAL snapshot for selecting a page and expanding its facts.
                connection.setAutoCommit(false);
            }
        } catch (SQLException failure) {
            close();
            throw failure;
        }
    }

    void exec(String sql) throws SQLException {
        try (var stmt = connection.createStatement()) {
            stmt.execute(sql);
        }
    }

    ResultSet query(String sql, Object... args) throws SQLException {
        return bind(sql, args).executeQuery();
    }

    int update(String sql, Object... args) throws SQLException {
        return bind(sql, args).executeUpdate();
    }

    Long scalar(String sql, Object... args) throws SQLException {
        try (var rows = query(sql, args)) {
            return rows.next() ? rows.getLong(1) : null;
        }
    }

    private PreparedStatement bind(String sql, Object... args) throws SQLException {
        PreparedStatement stmt = statements.get(sql);
        if (stmt == null) {
            stmt = connection.prepareStatement(sql);
            statements.put(sql, stmt);
        }
        for (int i = 0; i < args.length; i++) {
            stmt.setObject(i + 1, args[i] instanceof Enum<?> e ? e.name() : args[i]);
        }
        return stmt;
    }

    @FunctionalInterface
    interface Work<T> {
        T execute() throws SQLException;
    }

    <T> T transaction(Work<T> work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            T result = work.execute();
            connection.commit();
            return result;
        } catch (Throwable failure) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
                // Enabling auto-commit on a broken transaction could publish partial data.
                close();
            }
            throw failure;
        } finally {
            if (!connection.isClosed()) connection.setAutoCommit(true);
        }
    }

    @Override
    public void close() throws SQLException {
        try {
            for (var stmt : statements.values()) stmt.close();
        } finally {
            connection.close();
        }
    }
}
