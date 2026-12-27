package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.*;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ResultBatchTest {
    private static ItemLedger.Entry<String, String> input(String item) {
        return new ItemLedger.Entry<>("input", item);
    }

    private static ItemLedger.Entry<String, String> output(String item) {
        return new ItemLedger.Entry<>("result", item);
    }

    @Test void aPreviewOrARejectedTradeCannotGenerateIncome() {
        var batch = new ResultBatch<String>();
        assertTrue(batch.changes().isEmpty());
        var payment = Map.of("emerald", 3L);
        batch.take(payment, payment, "bread", 6);
        batch.take(payment, Map.of("emerald", 4L), "bread", 6);
        batch.take(payment, Map.of(), "bread", 0);
        assertTrue(batch.changes().isEmpty());
    }

    @Test void quickMoveReportsTheUnmovedRemainderWhileDirectTakeReportsTheAcceptedStack() {
        assertEquals(4, ResultBatch.accepted(4, 4, false));
        assertEquals(4, ResultBatch.accepted(4, 0, true));
        assertEquals(1, ResultBatch.accepted(4, 3, true));
        assertEquals(0, ResultBatch.accepted(4, 4, true));
        assertEquals(0, ResultBatch.accepted(4, 5, true));
        assertEquals(0, ResultBatch.accepted(4, 0, false));
    }

    @Test void shiftCraftCollectsTheQuantitiesOfCompletedRecipesOnly() {
        var batch = new ResultBatch<String>();
        batch.take(Map.of("log", 3L), Map.of("log", 2L), "plank", 4);
        batch.take(Map.of("log", 2L), Map.of("log", 1L), "plank", 4);
        batch.take(Map.of("log", 1L), Map.of("log", 1L), "plank", 4);
        assertEquals(Map.of(input("log"), -2L, output("plank"), 8L), batch.changes());
    }

    @Test void recordsBothRealCostsOfATradeRatherThanTheOfferedPrice() {
        var batch = new ResultBatch<String>();
        batch.take(Map.of("emerald", 8L, "book", 2L), Map.of("emerald", 5L, "book", 1L), "enchanted_book", 1);
        assertEquals(Map.of(input("emerald"), -3L, input("book"), -1L, output("enchanted_book"), 1L),
                batch.changes());
    }

    @Test void retainedRecipeRemaindersAreDistinctFromTheActualProduct() {
        var batch = new ResultBatch<String>();
        batch.take(Map.of("milk_bucket", 3L), Map.of("bucket", 3L), "cake", 1);
        assertEquals(Map.of(input("milk_bucket"), -3L, input("bucket"), 3L, output("cake"), 1L),
                batch.changes());
    }

    @Test void separatesConfirmedOutputFromObservedGridChanges() {
        var point = Position.world("minecraft:overworld", 1, 2, 3);
        var table = new ItemEndpoint(Ref.block(point, "minecraft:crafting_table"), null);
        var log = new Resource("item", "minecraft:oak_log", null);
        var planks = new Resource("item", "minecraft:oak_planks", null);
        var used = table.process("input", log, -3);
        var made = table.process("result", planks, 12);
        assertEquals(Basis.BEFORE_AFTER, used.basis());
        assertEquals(Basis.CONFIRMED, made.basis());
        assertEquals("result", made.target().part());
        assertEquals(new Amount(planks, "item", 12, Measure.HANDLED, null), made.change());
    }
}
