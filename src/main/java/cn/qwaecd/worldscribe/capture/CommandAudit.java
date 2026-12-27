package cn.qwaecd.worldscribe.capture;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/** One receipt for a successful, known write command dispatched by a real network player.
 * Never retain the command line, arbitrary argument values, chat or authentication data. */
public final class CommandAudit implements AutoCloseable {
    private static final ThreadLocal<CommandAudit> ACTIVE = new ThreadLocal<>();
    private final CommandAudit parent;
    private final ServerPlayer player;
    private boolean recorded;

    public CommandAudit(ServerPlayer player) {
        this.player = player;
        parent = ACTIVE.get();
        ACTIVE.set(this);
    }

    public static ServerPlayer current() {
        var scope = ACTIVE.get();
        return scope == null ? null : scope.player;
    }

    public static void success(CommandContext<?> context) {
        var session = ACTIVE.get();
        if (session == null || session.recorded || !(context.getSource() instanceof CommandSourceStack source)
                || source.getEntity() != session.player || source.source != session.player) return;
        Action.guard(() -> {
            var nodes = context.getNodes();
            String path = mutation(nodes.stream().map(n -> n.getNode() instanceof LiteralCommandNode<?>
                    ? n.getNode().getName() : "").toList());
            if (path == null) return;
            var level = session.player.serverLevel();
            var point = WorldScribeApi.world(level, session.player.blockPosition());
            var target = new Ref("command", "/" + path, null, point);
            session.recorded = true;
            Action.COMMAND.record(level, session.player,
                    Fact.occurrence(Target.of(target, "worldscribe:command"), Basis.CONFIRMED));
        });
    }

    // Unknown mod commands and mixed-purpose roots are excluded until their write branches are known.
    static String mutation(List<String> nodes) {
        if (nodes.isEmpty()) return null;
        String root = nodes.getFirst();
        String verb = nodes.size() > 1 ? nodes.get(1) : "";
        return switch (root) {
            case "setblock", "fill", "fillbiome", "clone", "summon", "give", "kill", "enchant",
                 "gamemode", "defaultgamemode", "tp", "teleport", "spawnpoint", "setworldspawn",
                 "weather", "damage", "ride", "ban", "ban-ip", "pardon", "pardon-ip", "kick",
                 "op", "deop", "place", "setidletimeout", "publish", "spreadplayers", "rotate",
                 "spectate", "loot", "stopsound" -> root;
            case "difficulty" -> nodes.size() > 1 ? root : null;
            case "gamerule" -> nodes.size() > 2 ? root : null;
            case "time", "data", "item", "effect", "experience", "xp", "advancement", "recipe",
                 "whitelist", "worldborder", "bossbar", "tag", "forceload", "team", "tick" -> {
                String op = root.equals("tag") && nodes.size() > 2 ? nodes.get(2) : verb;
                yield switch (op) {
                    case "set", "add", "remove", "merge", "modify", "replace", "give", "clear",
                         "grant", "revoke", "take", "on", "off", "reload", "join", "leave", "empty",
                         "center", "warning", "damage", "freeze", "unfreeze", "step", "sprint", "rate"
                            -> root + " " + op;
                    default -> null;
                };
            }
            default -> null;
        };
    }

    @Override public void close() {
        if (parent == null) ACTIVE.remove();
        else ACTIVE.set(parent);
    }
}
