package cn.qwaecd.worldscribe.bootstrap;

import cn.qwaecd.worldscribe.api.CommitResult;
import cn.qwaecd.worldscribe.core.Health;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ServerAuditsTest {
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
