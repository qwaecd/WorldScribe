package cn.qwaecd.worldscribe.capture;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Function;

/** One game invocation. A position can have multiple snapshots as a block is initialized. */
final class PendingChanges<P, S> {
    private record Snapshot<S>(S before, S placed) {}

    @FunctionalInterface
    interface ChangeFactory<P, S, T> {
        T create(P position, S before, S after);
    }

    private final LinkedHashMap<P, Snapshot<S>> snapshots = new LinkedHashMap<>();
    private boolean finished;

    void removal(P position, S before) {
        snapshots.put(position, new Snapshot<>(before, null));
    }

    void placement(P position, S before, S placed) {
        snapshots.putIfAbsent(position, new Snapshot<>(before, placed));
    }

    <T> List<T> finish(boolean success, Function<P, S> current, BiPredicate<S, S> sameBlock,
                       ChangeFactory<P, S, T> change) {
        if (finished) return List.of();
        finished = true;
        if (!success || snapshots.isEmpty()) return List.of();

        var results = new ArrayList<T>(snapshots.size());
        for (var entry : snapshots.entrySet()) {
            var snapshot = entry.getValue();
            S after = current.apply(entry.getKey());
            if (Objects.equals(after, snapshot.before())) continue;
            // A listener may have replaced the newly placed block with an unrelated target.
            // Discard the whole group if we cannot attribute every change to this placement.
            if (snapshot.placed() != null && (Objects.equals(snapshot.before(), snapshot.placed())
                    || !sameBlock.test(snapshot.placed(), after))) {
                throw new IllegalStateException("Placement target changed during callbacks");
            }
            results.add(change.create(entry.getKey(), snapshot.before(), after));
        }
        return results;
    }
}
