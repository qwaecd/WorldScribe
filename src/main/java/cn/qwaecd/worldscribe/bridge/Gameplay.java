package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.Draft;
import cn.qwaecd.worldscribe.api.Fact;
import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import cn.qwaecd.worldscribe.capture.Action;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.util.List;

/** Internal bridge for built-in, non-addon gameplay hooks. */
public final class Gameplay {
    private Gameplay() {}

    public static void containerClick(ServerPlayer player, int menuId, List<Fact> facts) {
        var service = ServerAudits.current(player.serverLevel().getServer());
        if (service != null) service.containers().record(player.getUUID(), menuId, facts);
    }

    public static void endContainer(Player entity) {
        if (!(entity instanceof ServerPlayer player)) return;
        var server = player.serverLevel().getServer();
        var service = ServerAudits.current(server);
        if (service != null && server.isSameThread()) {
            Action.guard(() -> service.containers().flush(player.getUUID()));
        }
    }

    public static void submit(ServerLevel level, Action action, Draft draft) {
        var service = ServerAudits.current(level.getServer());
        if (service != null) service.submit(action, draft);
    }
}
