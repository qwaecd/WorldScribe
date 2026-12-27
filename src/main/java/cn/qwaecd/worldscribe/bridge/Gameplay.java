package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.Draft;
import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import cn.qwaecd.worldscribe.capture.Action;
import net.minecraft.server.level.ServerLevel;

/** Internal bridge for built-in, non-addon gameplay hooks. */
public final class Gameplay {
    private Gameplay() {}

    public static void submit(ServerLevel level, Action action, Draft draft) {
        var service = ServerAudits.current(level.getServer());
        if (service != null) service.submit(action, draft);
    }
}
