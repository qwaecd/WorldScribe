package cn.qwaecd.worldscribe.bootstrap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.UUID;

/** Stable save identity, independent of the session token and the folder's display name. */
record SaveScope(String id, Path database) {
    static SaveScope open(Path directory) throws IOException {
        Files.createDirectories(directory);
        Path identity = directory.resolve("scope");
        Path database = directory.resolve("events.db");
        if (Files.notExists(identity)) {
            if (!Files.notExists(database)) {
                throw new IOException("Missing scope next to existing audit database. Restore the matching scope file.");
            }
            Files.writeString(identity, UUID.randomUUID().toString(), StandardOpenOption.CREATE_NEW);
        }
        String scope = Files.readString(identity).strip();
        if (!UUID.fromString(scope).toString().equals(scope)) throw new IOException("Invalid scope");
        return new SaveScope(scope, database);
    }
}
