package cn.qwaecd.worldscribe.bootstrap;

import cn.qwaecd.worldscribe.config.AuditSettings;
import cn.qwaecd.worldscribe.api.Access;
import cn.qwaecd.worldscribe.core.AuditConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SaveScopeTest {
    @TempDir Path folder;

    @Test void distinctSavesAndStableReopen() throws IOException {
        var first = SaveScope.open(folder.resolve("first"));
        assertEquals(first, SaveScope.open(folder.resolve("first")));
        assertNotEquals(first.id(), SaveScope.open(folder.resolve("second")).id());
    }

    @Test void neverInventAnIdentityForAnExistingDatabase() throws IOException {
        Files.createFile(folder.resolve("events.db"));
        assertThrows(IOException.class, () -> SaveScope.open(folder));
        assertFalse(Files.exists(folder.resolve("scope")));
    }

    @Test void defaultsAndExplicitLimits() throws IOException {
        var file = folder.resolve("worldscribe.properties");
        assertEquals(AuditConfig.defaults(), AuditSettings.load(file).limits());
        Files.writeString(file, "maxEvents=16\nbreaks=false\nreadDimensions=minecraft:overworld\n");
        var settings = AuditSettings.load(file);
        assertEquals(16, settings.limits().maxEvents());
        assertFalse(settings.breaks());
        assertEquals(Access.dimensions(Set.of("minecraft:overworld")), settings.toolAccess());
    }

    @Test void invalidAccessOrLimitsFailClosed() throws IOException {
        var file = folder.resolve("worldscribe.properties");
        for (String line : new String[]{"readDimensions=", "readDimension=*", "permissionLevel=0",
                "readDimensions=minecraft:overworld,", "placements=off", "maxBytes=-1"}) {
            Files.writeString(file, line);
            assertThrows(IllegalArgumentException.class, () -> AuditSettings.load(file));
        }
    }
}
