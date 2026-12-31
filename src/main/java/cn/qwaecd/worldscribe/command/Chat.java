package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.bridge.CommandAccess;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.util.List;

import static net.minecraft.ChatFormatting.*;
import static net.minecraft.network.chat.ClickEvent.Action.*;

/** Only server-owned commands are attached to chat. Data from events is always literal. */
final class Chat {
    private Chat() {}

    static MutableComponent text(String value, ChatFormatting color) {
        return Component.literal(value).withStyle(color);
    }

    static MutableComponent hover(MutableComponent label, Component tip) {
        return label.withStyle(s -> s.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, tip)));
    }

    static MutableComponent run(MutableComponent label, String command) {
        return label.withStyle(s -> s.withClickEvent(new ClickEvent(RUN_COMMAND, "/worldscribe " + command)));
    }

    static MutableComponent button(String label, String command, String tip) {
        return hover(run(text("[" + label + "]", AQUA), command), text(tip, GRAY));
    }

    static MutableComponent exit() {
        return button("退出查点", "inspect off", "恢复正常挖掘和使用方块");
    }

    private static MutableComponent suggest(String label, String command, String tip) {
        return hover(text("[" + label + "]", AQUA), text(tip, GRAY)).withStyle(
                s -> s.withClickEvent(new ClickEvent(SUGGEST_COMMAND, "/worldscribe " + command)));
    }

    static MutableComponent title(String label) {
        return text("WorldScribe", GOLD).append(text("  ·  ", DARK_GRAY)).append(text(label, WHITE));
    }

    static List<Component> help(boolean active) {
        return List.of(title("操作历史").append("    ").append(active ? exit()
                        : button("开启查点", "inspect on", "左键查放置与破坏，右键查存取与交互")),
                text("  ", GRAY).append(button("最近记录", "recent", "查看最近 5 条操作"))
                        .append("  ").append(suggest("按玩家", "recent player=", "输入在线玩家名或 UUID"))
                        .append("  ").append(suggest("按坐标", "at ", "填写 x y z，可用 Tab 补全"))
                        .append("  ").append(button("运行状态", "status", "查看写入、积压与异常")),
                text("  移动空间   ", GRAY).append(suggest("事发地点", "incident ", "包含地面记录和当时已采样的目标"))
                        .append("  ").append(suggest("局部坐标", "local ", "填写定位方案、实例和局部坐标")),
                text("  按 T 打开聊天，悬停看信息，点击执行。", GRAY));
    }

    static List<Component> mode(boolean on) {
        if (!on) return List.of(title("已退出查点").append(text("  已恢复正常操作", GRAY)));
        return List.of(title("查点已开启").append("    ").append(exit()),
                text("  左键  ", GREEN).append(text("放置与破坏     ", WHITE))
                        .append(text("右键  ", AQUA)).append(text("存取与交互", WHITE)),
                text("  潜行点击查相邻格。建议空手短按。", GRAY));
    }

    static List<Component> status(CommandAccess.Summary h) {
        var state = h.faulted() ? text("故障", RED) : h.accepting() ? text("运行中", GREEN) : text("已关闭", RED);
        return List.of(title("审计服务").append("  ").append(state).append("    ")
                        .append(button("完整状态", "status full", "展开写入统计、定位方案和异常详情")),
                text("  已提交 ", GRAY).append(text("" + h.committed(), WHITE))
                        .append(hover(text("    待写入 ", GRAY).append(count(h.pendingEvents(), YELLOW)),
                                text(h.pendingBytes() + " B   最早已等待 " + h.oldestMillis() + " ms", GRAY)))
                        .append(hover(text("    容器缓冲 ", GRAY).append(count(h.bufferedClicks(), YELLOW)),
                                text(h.bufferedBatches() + " 批操作尚未进入写入队列", GRAY))),
                text("  拒绝 ", GRAY).append(count(h.rejected(), RED))
                        .append(text("    失败 ", GRAY)).append(count(h.failed(), RED))
                        .append(text("    未知 ", GRAY)).append(count(h.unknown(), RED))
                        .append(text("    冲突 ", GRAY)).append(count(h.conflicts(), RED)));
    }

    private static Component count(long n, ChatFormatting warning) {
        return text(Long.toString(n), n == 0 ? GREEN : warning);
    }
}
