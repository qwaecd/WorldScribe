package cn.qwaecd.worldscribe.config;

import cn.qwaecd.worldscribe.api.Access;
import cn.qwaecd.worldscribe.core.AuditConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import net.neoforged.fml.config.ConfigFixture;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AuditSettingsTest {
    private static AuditSettings load(String toml) {
        var spec = new AuditSettings.Spec();
        ConfigFixture.load(spec.config, new TomlParser().parse(toml));
        return spec.snapshot();
    }

    @Test void generatedDefaultsIncludeAllExistingSettings() {
        var s = load("");
        assertEquals(AuditConfig.defaults(), s.limits());
        assertEquals(Path.of("worldscribe"), s.databaseDirectory());
        assertEquals(2, s.permissionLevel());
        assertEquals(Access.full(), s.toolAccess());
        assertTrue(s.placements() && s.breaks());
        assertFalse(s.recordWorldSample());
        assertTrue(s.requiredResolvers().isEmpty());
        assertTrue(s.disabledActions().isEmpty());
        assertEquals(1000, s.containerAggregationMs());
    }

    @Test void typedTomlValuesReachTheSession() {
        var s = load("""
                [storage]
                databaseDirectory = "audit data/history"
                maxEvents = 16
                maxBytes = 65536
                batchEvents = 8
                batchBytes = 4096
                batchWaitMs = 42
                shutdownWaitMs = 9000
                [query]
                permissionLevel = 3
                readDimensions = ["minecraft:overworld"]
                [capture]
                breaks = false
                disabledActions = ["worldscribe:piston", "worldscribe:fire_spread"]
                containerAggregationMs = 0
                [locations]
                requiredResolvers = ["test:plot", "test:local"]
                recordWorldSample = true
                """);
        assertEquals(Path.of("audit data/history"), s.databaseDirectory());
        assertEquals(16, s.limits().maxEvents());
        assertEquals(65536, s.limits().maxBytes());
        assertEquals(8, s.limits().batchEvents());
        assertEquals(4096, s.limits().batchBytes());
        assertEquals(42, s.limits().batchWait().toMillis());
        assertEquals(9000, s.limits().shutdownWait().toMillis());
        assertEquals(3, s.permissionLevel());
        assertEquals(Access.dimensions(Set.of("minecraft:overworld")), s.toolAccess());
        assertEquals(Set.of("worldscribe:fire_spread", "worldscribe:piston"), s.disabledActions());
        assertTrue(s.placements());
        assertFalse(s.breaks());
        assertEquals(0, s.containerAggregationMs());
        assertTrue(s.recordWorldSample());
        assertEquals(Set.of("test:plot", "test:local"), s.requiredResolvers());
    }

    @Test void neoforgeAppliesRangesAndEmptyPermissionsDoNotGrantAccess() {
        assertEquals(60000, load("capture.containerAggregationMs = 60001").containerAggregationMs());
        assertEquals(1, load("query.permissionLevel = 0").permissionLevel());
        assertTrue(load("query.readDimensions = []").toolAccess().denied());
    }

    @Test void invalidIdsAndBlankPathsCannotSilentlySelectDefaults() {
        for (var setting : new String[]{"query.readDimensions = ['typo']", "query.readDimensions = ['*','mod:dim']",
                "locations.requiredResolvers = ['bad']", "capture.disabledActions = ['piston']",
                "storage.databaseDirectory = '  '"}) {
            assertThrows(IllegalArgumentException.class, () -> load(setting), setting);
        }
    }
}
