package cn.qwaecd.worldscribe.capture;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.bridge.Gameplay;
import com.mojang.logging.LogUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/** Vanilla producers only. Addons continue to define their own types. */
public enum Action {
    CONTAINER("容器存取"), DROP("丢弃物品"), PICKUP("拾取物品"),
    TRADE("村民交易"), CRAFT("合成物品"),
    ARMOR_STAND("盔甲架装备"), ITEM_FRAME("物品展示框"),
    INTERACT("方块交互"), TOOL("工具改造"), HARVEST("采收"), FERTILIZE("施肥"),
    BUCKET_FILL("装桶"), BUCKET_EMPTY("倒桶"), IGNITE("点火"),
    TNT_PRIME("引燃炸药"), EXPLOSION("爆炸"), PISTON("活塞移动"),
    SIGN("编辑告示牌"), BLOCK_DATA("方块实体数据修改"), COMMAND("执行命令"),
    ENTITY_PLACE("放置实体"), ENTITY_DEATH("生物死亡"),
    FIRE_SPREAD("火焰蔓延与烧毁"), DISPENSE("发射器操作"), SPONGE("海绵吸水");

    private static final AtomicLong FAILURES = new AtomicLong();
    private final TypeDef type;

    Action(String label) {
        type = new TypeDef("worldscribe:" + name().toLowerCase(Locale.ROOT), 1, label, List.of(), null);
    }

    public TypeDef type() { return type; }

    public static boolean eligible(ServerLevel level, ServerPlayer player) {
        return player != null && !(player instanceof FakePlayer) && level.getServer().isSameThread()
                && player.serverLevel() == level && !player.hasDisconnected()
                && level.getServer().getPlayerList().getPlayer(player.getUUID()) == player;
    }

    public void record(ServerLevel level, ServerPlayer player, Fact... facts) {
        record(level, player, List.of(facts));
    }

    public void record(ServerLevel level, ServerPlayer player, List<Fact> facts) {
        if (eligible(level, player)) submit(level, Ref.player(player.getUUID().toString()), facts, null);
    }

    /** Non-player operations must supply their own executor, never a nearby player. */
    public void submit(ServerLevel level, Ref executor, List<Fact> facts, String correlation) {
        if (facts.isEmpty() || !level.getServer().isSameThread()) return;
        guard(() -> {
            Draft draft = Draft.at(UUID.randomUUID().toString(), Instant.now()).sourceMod("minecraft")
                    .correlationId(correlation);
            if (executor != null) draft.executor(executor, Evidence.DIRECT);
            facts.forEach(draft::add);
            Gameplay.submit(level, this, draft);
        });
    }

    /** Only surround audit reads and writes. Game calls must run outside this handler. */
    public static void guard(Runnable audit) {
        try {
            audit.run();
        } catch (BlockLocation.Unresolved ignored) {
            // Already diagnosed by the location service.
        } catch (RuntimeException | LinkageError problem) {
            report(problem);
        }
    }

    public static <T> T read(Supplier<T> probe) {
        try {
            return probe.get();
        } catch (RuntimeException | LinkageError problem) {
            report(problem);
            return null;
        }
    }

    private static void report(Throwable problem) {
        if (problem instanceof BlockLocation.Unresolved) return;
        long count = FAILURES.incrementAndGet();
        if (Long.bitCount(count) == 1) LogUtils.getLogger().warn("Skipped gameplay audit ({} failures)", count, problem);
    }
}
