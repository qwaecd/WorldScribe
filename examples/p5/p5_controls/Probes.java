package example.controls;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockSetting;
import com.mojang.logging.LogUtils;
import example.target.TestControls.Applied;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import org.slf4j.Logger;

import java.time.Instant;

/** Test-only negative cases. Not needed by a real addon. */
final class Probes {
    private static final Logger LOG = LogUtils.getLogger();

    static void checkGuards(BlockSetting<Boolean> field, Applied e, boolean before, boolean after) {
        var level = e.player.serverLevel();
        LOG.info("P5 unchanged={} fake={}",
                field.changed(e.player, level, e.pos, after, after),
                field.changed(FakePlayerFactory.getMinecraft(level), level, e.pos, before, after));
    }

    static void checkRead(AuditSession audit) {
        try {
            audit.readerFor(Access.full());
            throw new IllegalStateException("Unexpected history access");
        } catch (SecurityException expected) {
            LOG.info("P5 ready scope={} read=DENIED", audit.scope());
        }
    }

    static void checkClosed(AuditWriter writer) {
        var draft = Draft.at("late", Instant.EPOCH).add(Fact.occurrence(
                Target.of(new Ref("test", "late", null, null), "probe"), Basis.CONFIRMED));
        LOG.info("P5 after close {}", writer.trySubmit(draft));
    }
}
