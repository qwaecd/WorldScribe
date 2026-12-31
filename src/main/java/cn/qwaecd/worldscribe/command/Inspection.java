package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.Position;
import cn.qwaecd.worldscribe.api.Query;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import cn.qwaecd.worldscribe.bridge.CommandAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;

import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** Connection-scoped, server-thread only. Intercept before any world or item capture is opened. */
public final class Inspection {
    private static final Set<String> BLOCK_CHANGES = Set.of(
            "worldscribe:block_place", "worldscribe:block_break", "worldscribe:explosion",
            "worldscribe:piston", "worldscribe:fire_spread", "ws_create:machine_break",
            "ws_create:deployer", "ws_aeronautics:impact");
    private final Map<ServerPlayer, Click> enabled = new WeakHashMap<>();

    record Click(BlockPos pos, boolean right, int tick) {
        boolean repeats(Click last) {
            return last != null && right == last.right && pos.equals(last.pos) && tick - last.tick < 5;
        }
    }

    boolean active(ServerPlayer player) {
        return enabled.containsKey(player);
    }

    boolean toggle(ServerPlayer player, Boolean value) {
        boolean on = value == null ? !active(player) : value;
        if (on) enabled.put(player, null);
        else enabled.remove(player);
        return on;
    }

    static Query query(Position pos, boolean right) {
        return Query.at(pos).objectKind("block").typeGroup(BLOCK_CHANGES, right).limit(5);
    }

    static String title(Query query) {
        if (query.position() == null) return "最近记录";
        if (query.incident()) return "事发地点";
        if (query.types().group() == null) return "格位历史";
        return query.types().exclude() ? "存取与交互" : "放置与破坏";
    }

    private static AuditCommands current(ServerPlayer player) {
        var server = player.serverLevel().getServer();
        if (!server.isSameThread()) return null;
        var service = CommandAccess.current(server);
        return service != null && service.commands().inspection.active(player) ? service.commands() : null;
    }

    public static boolean left(ServerPlayer player, BlockPos pos, Direction face, boolean start) {
        var commands = current(player);
        if (commands == null) return false;
        if (start && reachable(player, pos)) {
            // Restore creative-mode prediction (including block entity rendering) on a vanilla client.
            var level = player.serverLevel();
            player.connection.send(new ClientboundBlockUpdatePacket(level, pos));
            var be = level.getBlockEntity(pos);
            if (be != null) {
                var update = be.getUpdatePacket();
                if (update != null) player.connection.send(update);
            }
            click(commands, player, pos, face, false);
        }
        return true;
    }

    public static boolean right(ServerPlayer player, InteractionHand hand, BlockPos pos, Direction face) {
        var commands = current(player);
        if (commands == null) return false;
        // A rejected use-on-block can be followed by use-in-air and an off-hand attempt.
        var held = player.getItemInHand(hand);
        if (!held.isEmpty()) {
            int slot = hand == InteractionHand.MAIN_HAND ? player.getInventory().selected : Inventory.SLOT_OFFHAND;
            player.connection.send(new ClientboundContainerSetSlotPacket(
                    ClientboundContainerSetSlotPacket.PLAYER_INVENTORY, 0, slot, held));
        }
        if (pos != null && reachable(player, pos)) click(commands, player, pos, face, true);
        return true;
    }

    private static boolean reachable(ServerPlayer player, BlockPos pos) {
        return player.canInteractWithBlock(pos, 1.0) && player.serverLevel().isLoaded(pos);
    }

    private static void click(AuditCommands commands, ServerPlayer player, BlockPos hit, Direction face, boolean right) {
        var source = player.createCommandSourceStack();
        var mode = commands.inspection;
        if (!WorldScribeApi.mayRead(source)) {
            mode.enabled.remove(player);
            source.sendFailure(Component.literal("查询权限已失效，已退出查点"));
            return;
        }
        var pos = player.isShiftKeyDown() ? hit.relative(face) : hit;
        var level = player.serverLevel();
        if (!level.isLoaded(pos)) return;
        var click = new Click(pos.immutable(), right, level.getServer().getTickCount());
        if (click.repeats(mode.enabled.get(player))) return;
        mode.enabled.put(player, click);
        try {
            commands.inspect(source, query(WorldScribeApi.position(level, pos), right));
        } catch (BlockLocation.Unresolved ex) {
            source.sendFailure(Component.literal("无法定位该格位，请检查审计服务和空间解析器"));
        }
    }
}
