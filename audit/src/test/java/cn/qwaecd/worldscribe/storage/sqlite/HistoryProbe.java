package cn.qwaecd.worldscribe.storage.sqlite;

import cn.qwaecd.worldscribe.api.Amount;
import cn.qwaecd.worldscribe.api.Query;

import java.nio.file.Path;

/** Launched by SqliteStorageTest without any type declarations, producer or JUnit runtime. */
public final class HistoryProbe {
    public static void main(String[] args) throws Exception {
        try (var storage = new SqliteStorage(Path.of(args[0]))) {
            var history = storage.find("save", Query.all()).events();
            var event = history.getFirst().event();
            if (history.size() != 1 || !event.type().fallbackName().equals("仓储搬运")
                    || event.type().revision() != 1 || !event.type().unit().equals("件")
                    || !event.roles().getFirst().who().id().equals("sorter-42")
                    || !event.facts().getFirst().worldSample().isWorld()
                    || ((Amount) event.facts().getFirst().change()).signedDelta() != 12) {
                throw new AssertionError(history);
            }
        }
    }
}
