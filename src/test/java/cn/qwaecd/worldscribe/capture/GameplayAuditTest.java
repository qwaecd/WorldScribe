package cn.qwaecd.worldscribe.capture;

import cn.qwaecd.worldscribe.api.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GameplayAuditTest {
    private final Ref block = Ref.block(Position.world("minecraft:overworld", 1, 2, 3), "minecraft:oak_sign");

    @Test void queryAndUnclassifiedCommandsNeverBecomeChanges() {
        for (var nodes : List.of(List.of("time", "query"), List.of("data", "get"), List.of("gamerule", "doDaylightCycle"),
                List.of("list"), List.of("clear", "", "", ""), List.of("tag", "", "list"),
                List.of("worldscribe", "recent"), List.of("login", ""), List.of("example:edit"))) {
            assertNull(CommandAudit.mutation(nodes));
        }
    }

    @Test void onlyClassifiedPathRetained() {
        assertEquals("data modify", CommandAudit.mutation(List.of("data", "modify", "block", "", "set", "value", "")));
        assertEquals("gamerule", CommandAudit.mutation(List.of("gamerule", "keepInventory", "")));
        assertEquals("tag add", CommandAudit.mutation(List.of("tag", "", "add", "")));
        assertEquals("give", CommandAudit.mutation(List.of("give", "", "")));
    }

    @Test void opaqueChangesPreserveEvidenceWithoutLeakingCommandsOrInventoryContents() {
        var old = new CompoundTag();
        old.putString("Command", "secret");
        old.putInt("power", 1);
        var after = old.copy();
        assertTrue(BlockEdits.diff(block, old, after, false).isEmpty());
        after.putString("Command", "other secret");
        after.putInt("power", 4);
        var diff = BlockEdits.diff(block, old, after, false);
        assertEquals(2, diff.size());
        assertEquals("Command", diff.getFirst().target().part());
        assertInstanceOf(Occurrence.class, diff.getFirst().change());
        assertFalse(diff.toString().contains("secret"));
        assertEquals(new State(Value.of("1"), Value.of("4")), diff.getLast().change());
    }

    @Test void changedSignFieldsIncludeTheSideAndCanClearText() {
        var before = new CompoundTag();
        before.putString("front.1", "你好");
        before.putString("back.1", "不变");
        var after = before.copy();
        after.putString("front.1", "");
        var diff = BlockEdits.diff(block, before, after, true);
        assertEquals(1, diff.size());
        assertEquals("front.1", diff.getFirst().target().part());
        assertEquals(new State(Value.of("你好"), Value.of("")), diff.getFirst().change());
    }

    @Test void gameplayTypeKeysAreStableAndDoNotOverlapPlacement() {
        var keys = Arrays.stream(Action.values()).map(a -> a.type().key()).toList();
        assertEquals(keys.size(), keys.stream().distinct().count());
        assertTrue(keys.stream().allMatch(key -> key.matches("worldscribe:[a-z_]+")));
        assertFalse(keys.contains("worldscribe:block_place"));
        assertTrue(keys.contains("worldscribe:bucket_fill"));
    }
}
