package cn.qwaecd.worldscribe.capture.items;

import java.util.LinkedHashMap;
import java.util.Map;

/** Only a click's net change to each real inventory. Component identity participates in the key. */
final class ItemLedger<C, I> {
    record Entry<C, I>(C container, I item) {}
    private final Map<Entry<C, I>, Long> changes = new LinkedHashMap<>();

    void contribute(C container, I item, long delta) {
        if (delta == 0) return;
        Entry<C, I> key = new Entry<>(container, item);
        if (changes.merge(key, delta, Math::addExact) == 0L) changes.remove(key);
    }

    Map<Entry<C, I>, Long> changes() {
        return changes;
    }

    static int pickedUp(int before, int remaining, boolean sameKind) {
        return before > remaining && remaining >= 0 && (remaining == 0 || sameKind) ? before - remaining : 0;
    }
}
