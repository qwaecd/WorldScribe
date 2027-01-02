package cn.qwaecd.worldscribe.bootstrap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SaveScopeTest {
    private static final Path DEFAULT = Path.of("worldscribe");
    @TempDir Path folder;

    @Test void distinctSavesAndStableReopen() throws IOException {
        var first = SaveScope.open(folder.resolve("first"), DEFAULT);
        assertEquals(folder.resolve("first/worldscribe/events.db"), first.database());
        assertEquals(first, SaveScope.open(folder.resolve("first"), DEFAULT));
        assertNotEquals(first.id(), SaveScope.open(folder.resolve("second"), DEFAULT).id());
    }

    @Test void neverInventAnIdentityForAnExistingDatabase() throws IOException {
        for (var target : new Path[]{DEFAULT, Path.of("custom")}) {
            var world = folder.resolve("world-" + target);
            var directory = Files.createDirectories(world.resolve(target));
            Files.createFile(directory.resolve("events.db"));
            assertThrows(IOException.class, () -> SaveScope.open(world, target));
            assertFalse(Files.exists(directory.resolve("scope")));
        }
    }

    @Test void changesSelectADirectoryWithoutMovingOrMergingHistory() throws IOException {
        var original = SaveScope.open(folder, DEFAULT);
        Files.writeString(original.database(), "original");
        var selected = SaveScope.open(folder, Path.of("other folder/history"));
        assertEquals(folder.resolve("other folder/history/events.db"), selected.database());
        assertEquals(original.id(), selected.id());
        assertEquals(original.id(), Files.readString(selected.database().resolveSibling("scope")));
        assertFalse(Files.exists(selected.database()));
        Files.writeString(selected.database(), "other");
        assertEquals(original, SaveScope.open(folder, DEFAULT));
        assertEquals("original", Files.readString(original.database()));
        assertEquals("other", Files.readString(selected.database()));
    }

    @Test void absoluteDirectoryCannotMixWorldsOrFallBackSilently() throws IOException {
        Path external = folder.resolve("external");
        Path world = folder.resolve("save");
        var first = SaveScope.open(world, external);
        assertEquals(external.resolve("events.db"), first.database());
        assertEquals(first.id(), Files.readString(world.resolve("worldscribe/scope")));
        assertThrows(IOException.class, () -> SaveScope.open(folder.resolve("second"), external));
        assertEquals(first, SaveScope.open(world, external));
        Files.createFile(folder.resolve("file"));
        assertThrows(IOException.class, () -> SaveScope.open(world, folder.resolve("file")));
        assertFalse(Files.exists(world.resolve("worldscribe/events.db")));
    }
}
