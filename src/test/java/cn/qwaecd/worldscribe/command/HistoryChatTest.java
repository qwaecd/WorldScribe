package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.*;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class HistoryChatTest {
    private static final Position CELL = Position.world("minecraft:overworld", 15, 62, -9);
    private static final UUID ALEX = UUID.randomUUID();
    private static final Instant AT = Instant.parse("2026-12-30T16:00:00Z");
    private final HistoryChat chat = new HistoryChat(AT.toEpochMilli() + 300_000, ZoneId.of("Asia/Shanghai"),
            uuid -> uuid.equals(ALEX) ? "Alex" : null, CELL.dimension(), key -> null);

    private EventView view(String type, String label, Fact... facts) {
        var draft = Draft.at("test-id", AT).sourceMod("minecraft").executor(Ref.player(ALEX.toString()), Evidence.DIRECT);
        for (var fact : facts) draft.add(fact);
        return new EventView(draft.snapshot("save", "worldscribe",
                new TypeDef("worldscribe:" + type, 1, label, List.of(), null)), List.of(facts.length - 1));
    }

    @Test void playerFirstTimeLastAndTechnicalFieldsOnlyOnHover() {
        var door = Fact.block(CELL, "minecraft:oak_door", "minecraft:oak_door[facing=north,open=false]",
                "minecraft:oak_door[facing=north,open=true]");
        var view = view("interact", "方块交互", door);
        var entry = chat.row(view, 17);
        var row = entry.label();
        String line = row.getString();
        assertTrue(line.startsWith("Alex  打开"), line);
        assertTrue(line.endsWith("5min"), line);
        for (String raw : List.of("facing", "test-id", ALEX.toString(), "worldscribe:", "2026/")) {
            assertFalse(line.contains(raw), line);
        }
        assertTrue(entry.tip().getString().contains("2026/12/31-00:00:00"));
        assertTrue(entry.tip().getString().contains(ALEX.toString()));
        assertTrue(entry.tip().getString().contains("test-id"));
        assertEquals(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/worldscribe detail 17"), row.getStyle().getClickEvent());
        assertTrue(chat.detail(view.event(), 0).tip().getString().contains("facing=north"));
        assertEquals(ChatFormatting.GRAY.getColor(), row.getSiblings().getLast().getStyle().getColor().getValue());
    }

    @Test void matchedCellControlsSummaryAndAllChangesAreAvailableThroughDetails() {
        var chest = Target.of(Ref.block(CELL, "minecraft:chest"), "worldscribe:inventory");
        var diamond = new Resource("item", "minecraft:diamond", null);
        var put = Fact.amount(chest, diamond, "item", 5, Measure.STOCK, Basis.BEFORE_AFTER);
        var take = Fact.amount(chest, diamond, "item", -3, Measure.STOCK, Basis.BEFORE_AFTER);
        var view = view("container", "容器存取", put, put, put, put, put, take);
        String line = chat.row(view, 22).label().getString();
        assertTrue(line.startsWith("Alex  取出"), line);
        assertTrue(line.endsWith("×3  5min"), line);
        assertTrue(chat.detail(view.event(), 0).label().getString().contains("放入"));
        assertTrue(chat.detail(view.event(), 5).label().getString().contains("取出"));
        assertTrue(chat.details(view, 22, Integer.MAX_VALUE).getFirst().getString().contains("没有"));
    }

    @Test void aggregatedAmountsStayReadableWithCountsAndDurationInDetails() {
        var chest = Target.of(Ref.block(CELL, "minecraft:chest"), "worldscribe:inventory");
        var draft = Draft.at("batch", AT).sourceMod("minecraft").executor(Ref.player(ALEX.toString()), Evidence.DIRECT)
                .aggregateSince(AT.minusMillis(228), 7);
        for (String item : List.of("iron_ingot", "gold_ingot", "copper_ingot")) {
            draft.add(Fact.amount(chest, new Resource("item", "minecraft:" + item, null), "item", -128,
                    Measure.STOCK, Basis.BEFORE_AFTER));
        }
        var event = draft.snapshot("save", "worldscribe",
                new TypeDef("worldscribe:container", 1, "容器存取", List.of(), null));
        var view = new EventView(event, List.of(0, 1, 2));
        var row = chat.row(view, 3);
        String line = row.label().getString();
        assertTrue(line.startsWith("Alex  取出") && line.contains("×128、") && line.endsWith("×128  +1  5min"), line);
        String note = "共 7 次操作，持续 0.228 秒";
        assertTrue(row.tip().getString().contains(note));
        assertEquals(note, HistoryChat.aggregateNote(event));
        assertTrue(chat.detail(event, 2).tip().getString().contains("minecraft:copper_ingot -128 item STOCK"));
        assertTrue(HistoryText.render(view, true).getFirst().contains("aggregationStart=" + AT.minusMillis(228)
                + " operationCount=7"));
        assertFalse(chat.row(new EventView(event, List.of(1)), 4).label().getString().contains("、"));
    }

    @Test void noFabricatedActorOrUntrustedClickCommands() {
        var type = new TypeDef("mod:speed", 1, "转速", List.of(), "RPM");
        var event = Draft.at("id\n/stop", AT).sourceMod("create")
                .add(Fact.state(Target.of(Ref.block(CELL, "mod:motor"), "mod:speed"),
                        Value.of(16), Value.of(64), Basis.BEFORE_AFTER)).snapshot("save", "mod", type);
        var row = chat.row(new EventView(event, List.of(0)), 123).label();
        assertEquals("create  转速  16 → 64 RPM  5min", row.getString());
        assertEquals("/worldscribe detail 123", row.getStyle().getClickEvent().getValue());
        var missing = new HistoryChat(AT.toEpochMilli(), ZoneId.of("UTC"), uuid -> null, CELL.dimension(), key -> null);
        var broken = view("block_break", "破坏", Fact.block(CELL, "minecraft:stone", "stone", "air"));
        assertTrue(missing.row(broken, 44).label().getString().startsWith("未知玩家  破坏"));
    }

    @Test void localCoordinatesPrefillOnlyASafeSameDimensionQuery() {
        var cell = new Position(CELL.dimension(), "test:plot", "ship-a", -1, 3, 5);
        var line = chat.detail(view("block_place", "放置", Fact.block(cell, "minecraft:stone", "air", "stone")).event(), 0);
        var click = line.label().getSiblings().getLast().getStyle().getClickEvent();
        assertEquals(ClickEvent.Action.SUGGEST_COMMAND, click.getAction());
        assertEquals("/worldscribe local test:plot ship-a -1 3 5", click.getValue());
        for (var invalid : List.of(new Position("test:other", "test:plot", "ship-a", 1, 2, 3),
                new Position(CELL.dimension(), "test:plot", "ship-a\n/stop", 1, 2, 3))) {
            var e = view("block_place", "放置", Fact.block(invalid, "minecraft:stone", "air", "stone")).event();
            assertNull(chat.detail(e, 0).label().getSiblings().getLast().getStyle().getClickEvent());
        }
    }

    @Test void timeBoundariesAndFilterCompletion() {
        assertEquals("刚刚", HistoryChat.age(59_999));
        assertEquals("1min", HistoryChat.age(60_000));
        assertEquals("1h", HistoryChat.age(3_600_000));
        assertEquals("3d", HistoryChat.age(3 * 86_400_000));
        var base = Query.at(CELL);
        var q = Filters.apply(base, "from=1h until=5min", n -> null, AT);
        assertEquals(base.limit(5).range(AT.minusSeconds(3600).toEpochMilli(), AT.minusSeconds(300).toEpochMilli()), q);
        assertThrows(IllegalArgumentException.class, () -> Filters.apply(base, "from=9999999999999999999d", n -> null));
        assertEquals(List.of("player=Alex"), Filters.suggestions("from=1h player=a", key -> Stream.of("Bob", "Alex")));
        assertFalse(Filters.suggestions("player=Alex ", key -> Stream.empty()).contains("player="));
        assertTrue(Filters.suggestions("limit=5 from=", key -> Stream.empty()).contains("from=1h"));
    }

    @Test void linksAreBoundedAndIndependentOfThePageCursor() {
        var browser = new Browser();
        long page = browser.start(1);
        var key = new EventKey("save", "addon", "id");
        long link = browser.link(key);
        assertEquals(key, browser.key(link));
        assertNull(new Browser().key(link));
        assertEquals(page, browser.request);
        for (int i = 0; i < 100; i++) browser.link(key);
        assertNull(browser.key(link));
        assertNotEquals(page, browser.start(2));
    }

    @Test void bothButtonsKeepLocalPositionAndSuppressOnlyRepeatedClicks() {
        var pos = new Position(CELL.dimension(), "addon:ship", "ship", 3, 2, 1);
        var left = Inspection.query(pos, false);
        var right = Inspection.query(pos, true);
        assertEquals(pos, left.position());
        assertEquals(pos, right.position());
        assertEquals("block", right.objectKind());
        assertFalse(left.types().exclude());
        assertTrue(right.types().exclude());
        assertEquals(left.types().group(), right.types().group());
        assertTrue(left.types().group().contains("worldscribe:block_break"));
        assertFalse(left.types().group().contains("worldscribe:interact"));
        var hit = new Inspection.Click(BlockPos.ZERO, true, 1);
        assertTrue(new Inspection.Click(BlockPos.ZERO, true, 2).repeats(hit));
        assertFalse(new Inspection.Click(BlockPos.ZERO, false, 2).repeats(hit));
        assertFalse(new Inspection.Click(BlockPos.ZERO, true, 6).repeats(hit));
    }
}
