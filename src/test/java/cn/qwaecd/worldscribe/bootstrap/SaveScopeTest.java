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
        assertFalse(AuditSettings.load(file).recordWorldSample());
        assertTrue(AuditSettings.load(file).requiredResolvers().isEmpty());
        Files.writeString(file, "maxEvents=16\nbreaks=false\nreadDimensions=minecraft:overworld\n");
        var settings = AuditSettings.load(file);
        assertEquals(16, settings.limits().maxEvents());
        assertFalse(settings.breaks());
        assertEquals(Access.dimensions(Set.of("minecraft:overworld")), settings.toolAccess());
        Files.writeString(file, "recordWorldSample=true\nrequiredResolvers=test:plot, test:local\n");
        assertTrue(AuditSettings.load(file).recordWorldSample());
        assertEquals(Set.of("test:plot", "test:local"), AuditSettings.load(file).requiredResolvers());
    }

    @Test void containerAggregationDefaultsToOneSecondAndZeroDisablesIt() throws IOException {
        var file = folder.resolve("worldscribe.properties");
        assertEquals(1000, AuditSettings.load(file).containerAggregationMs());
        for (int ms : new int[]{0, 250, 60_000}) {
            Files.writeString(file, "containerAggregationMs=" + ms);
            assertEquals(ms, AuditSettings.load(file).containerAggregationMs());
        }
        for (String value : new String[]{"-1", "60001", "abc", ""}) {
            Files.writeString(file, "containerAggregationMs=" + value);
            assertThrows(IllegalArgumentException.class, () -> AuditSettings.load(file));
        }
    }

    @Test void gameplayFiltersAreOptionalAndIndependentOfBlockCapture() throws IOException {
        var file = folder.resolve("worldscribe.properties");
        assertTrue(AuditSettings.load(file).disabledActions().isEmpty());
        Files.writeString(file, "disabledActions=worldscribe:fire_spread, worldscribe:piston\n");
        var settings = AuditSettings.load(file);
        assertEquals(Set.of("worldscribe:fire_spread", "worldscribe:piston"), settings.disabledActions());
        assertTrue(settings.placements() && settings.breaks());
    }

    @Test void invalidAccessOrLimitsFailClosed() throws IOException {
        var file = folder.resolve("worldscribe.properties");
        for (String line : new String[]{"readDimensions=", "readDimension=*", "permissionLevel=0",
                "readDimensions=minecraft:overworld,", "placements=off", "maxBytes=-1",
                "recordWorldSample=on", "requiredResolvers=unversioned", "disabledActions=piston"}) {
            Files.writeString(file, line);
            assertThrows(IllegalArgumentException.class, () -> AuditSettings.load(file));
        }
    }
}
