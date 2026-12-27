package cn.qwaecd.worldscribe.capture.items;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ItemLedgerTest {
    private record Item(String id, int damage) {}
    private static final Item IRON = new Item("minecraft:iron_ingot", 0);
    private static final Item SWORD = new Item("minecraft:iron_sword", 0);
    private static final Item WORN = new Item("minecraft:iron_sword", 12);

    @Test void viewFailedClicksOrMovingWithinOneInventoryDoNotTransferStock() {
        var click = new ItemLedger<String, Item>();
        assertTrue(click.changes().isEmpty());
        click.contribute("chest", IRON, 0);
        click.contribute("chest", SWORD, -1);
        click.contribute("chest", SWORD, 1);
        click.contribute("chest", IRON, -32);
        click.contribute("chest", IRON, 16);
        click.contribute("chest", IRON, 16);
        assertTrue(click.changes().isEmpty());
    }

    @Test void quickMoveSplitsBetweenBothPhysicalChestHalves() {
        var click = new ItemLedger<String, Item>();
        click.contribute("left", IRON, -60);
        click.contribute("left", IRON, 64);
        click.contribute("right", IRON, 26);
        assertEquals(Map.of(new ItemLedger.Entry<>("left", IRON), 4L,
                new ItemLedger.Entry<>("right", IRON), 26L), click.changes());
    }

    @Test void exchangingVariantsIsNotANoOpEvenIfTheIdentifierAndCountMatch() {
        var click = new ItemLedger<String, Item>();
        click.contribute("chest", WORN, -1);
        click.contribute("chest", SWORD, 1);
        assertEquals(Map.of(new ItemLedger.Entry<>("chest", WORN), -1L,
                new ItemLedger.Entry<>("chest", SWORD), 1L), click.changes());
    }

    @Test void successiveClicksAndAnotherViewerCannotCancelEachOther() {
        var first = new ItemLedger<String, Item>();
        var second = new ItemLedger<String, Item>();
        first.contribute("chest", IRON, -16);
        second.contribute("chest", IRON, 16);
        var target = new ItemLedger.Entry<>("chest", IRON);
        assertEquals(-16L, first.changes().get(target));
        assertEquals(16L, second.changes().get(target));
    }

    @Test void pickupUsesTheAcceptedAmountAndHandlesAnEmptyRemainingStack() {
        assertEquals(1, ItemLedger.pickedUp(64, 63, true));
        assertEquals(64, ItemLedger.pickedUp(64, 0, false));
        assertEquals(0, ItemLedger.pickedUp(64, 64, true));
        assertEquals(0, ItemLedger.pickedUp(2, 64, true));
        assertEquals(0, ItemLedger.pickedUp(2, 1, false));
        assertEquals(0, ItemLedger.pickedUp(2, -1, true));
    }
}
