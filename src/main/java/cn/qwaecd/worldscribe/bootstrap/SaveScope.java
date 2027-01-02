package cn.qwaecd.worldscribe.bootstrap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Stable save identity, independent of the session token and the folder's display name. */
record SaveScope(String id, Path database) {
    static SaveScope open(Path world, Path configuredDirectory) throws IOException {
        Path root = world.toAbsolutePath().normalize();
        Path home = root.resolve("worldscribe");
        Path directory = root.resolve(configuredDirectory).normalize();
        Files.createDirectories(home);
        String id = identity(home, null);
        // Keep a matching scope beside an external database for backup and offline tools.
        // The save's identity always wins. Never adopt another world's history on a path change.
        if (!directory.equals(home)) {
            Files.createDirectories(directory);
            identity(directory, id);
        }
        return new SaveScope(id, directory.resolve("events.db"));
    }

    private static String identity(Path directory, String expected) throws IOException {
        Path identity = directory.resolve("scope");
        if (Files.notExists(identity)) {
            if (!Files.notExists(directory.resolve("events.db"))) {
                throw new IOException("Missing scope next to existing audit database. Restore the matching scope file.");
            }
            Files.writeString(identity, expected == null ? UUID.randomUUID().toString() : expected, StandardOpenOption.CREATE_NEW);
        }
        String scope = Files.readString(identity).strip();
        if (!UUID.fromString(scope).toString().equals(scope)) throw new IOException("Invalid scope");
        if (expected != null && !expected.equals(scope)) {
            throw new IOException("Database directory belongs to a different save: " + directory);
        }
        return scope;
    }
}
