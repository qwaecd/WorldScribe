package cn.qwaecd.worldscribe.bootstrap;

import cn.qwaecd.worldscribe.api.CommitResult;
import cn.qwaecd.worldscribe.core.Health;
import cn.qwaecd.worldscribe.core.AuditConfig;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ServerAuditsTest {
    @Test
    void backlogAlertTracksBothLimitsAndAgeWithoutFlapping() {
        var limits = AuditConfig.defaults();
        int high = limits.maxEvents() * 3 / 4;
        long bytes = limits.maxBytes() * 3 / 4;
        assertFalse(ServerAudits.congested(false, high - 1, bytes - 1, 249, limits));
        assertTrue(ServerAudits.congested(false, high, 1, 0, limits));
        assertTrue(ServerAudits.congested(false, 1, bytes, 0, limits));
        assertTrue(ServerAudits.congested(false, 1, 1, 250, limits));
        assertTrue(ServerAudits.congested(true, high - 1, 1, 0, limits));
        assertTrue(ServerAudits.congested(true, 1, limits.maxBytes() / 2, 0, limits));
        assertTrue(ServerAudits.congested(true, 1, 1, 125, limits));
        assertFalse(ServerAudits.congested(true, 1, 1, 124, limits));
        assertFalse(ServerAudits.congested(true, 0, 0, 0, limits));
    }

    @Test
    void restrictsEventIdentifiersAndKeepsHealthOnOneLine() {
        var faults = Map.of("example", new Health.WriteProblems(2, 1, 0, 0, "lost\r\nkey", CommitResult.FAILED));
        String restricted = ServerAudits.writeProblems(faults, false);
        assertTrue(restricted.contains("example retries=2 failed=1"));
        assertTrue(restricted.contains("lastOutcome=FAILED"));
        assertFalse(restricted.contains("lost"));
        assertFalse(restricted.contains("lastEventId"));
        assertTrue(ServerAudits.writeProblems(faults, true).contains("lastEventId=lost\\r\\nkey"));
        assertEquals("", ServerAudits.writeProblems(Map.of(), true));
    }
}
