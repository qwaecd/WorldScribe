package cn.qwaecd.worldscribe.capture.items;

import java.util.Map;

/** One click can complete several recipes. A preview and an unsuccessful onTake have no receipt. */
final class ResultBatch<I> {
    private final ItemLedger<String, I> ledger = new ItemLedger<>();

    static int accepted(int preview, int stack, boolean quickMove) {
        // Vanilla supplies the untransferred remainder on quick moves, the taken stack otherwise.
        if (preview < 1 || stack < 0 || stack > preview) return 0;
        return quickMove ? preview - stack : stack;
    }

    void take(Map<I, Long> before, Map<I, Long> after, I product, int quantity) {
        if (quantity <= 0 || before.entrySet().stream().noneMatch(
                entry -> after.getOrDefault(entry.getKey(), 0L) < entry.getValue())) return;
        ledger.contribute("result", product, quantity);
        before.forEach((item, n) -> ledger.contribute("input", item, -n));
        after.forEach((item, n) -> ledger.contribute("input", item, n));
    }

    Map<ItemLedger.Entry<String, I>, Long> changes() {
        return ledger.changes();
    }
}
