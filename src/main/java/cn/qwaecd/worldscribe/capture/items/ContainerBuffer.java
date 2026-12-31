package cn.qwaecd.worldscribe.capture.items;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.capture.Action;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static java.util.concurrent.CompletableFuture.completedFuture;

/** Server-thread only. Buffers confirmed click deltas, never menus, players, stacks or live inventories. */
public final class ContainerBuffer {
    private static final int MAX_BYTES = 4 << 20;
    private static final int MAX_BATCH_BYTES = 256 << 10;
    private final long windowNanos;
    private final int budget;
    private final AuditWriter writer;
    private final LinkedHashMap<UUID, Batch> batches = new LinkedHashMap<>();
    private final Map<Object, UUID> viewers = new HashMap<>();
    private int bytes;
    private int clicks;

    public ContainerBuffer(int windowMs, long maxBytes, AuditWriter writer) {
        windowNanos = TimeUnit.MILLISECONDS.toNanos(windowMs);
        budget = (int) Math.min(MAX_BYTES, maxBytes);
        this.writer = writer;
    }

    public int pendingBatches() { return batches.size(); }
    public int pendingClicks() { return clicks; }
    public int pendingBytes() { return bytes; }

    public void record(UUID player, int menu, List<Fact> facts) {
        record(player, menu, facts, System.currentTimeMillis(), System.nanoTime());
    }

    void record(UUID player, int menu, List<Fact> facts, long millis, long nanos) {
        if (writer == null || facts.isEmpty()) return;
        if (windowNanos == 0) {
            submit(player, millis, facts);
            return;
        }

        Fact first = facts.getFirst();
        boolean deposit = positive(first);
        boolean compatible = true;
        int cost = 0;
        for (Fact fact : facts) {
            UUID other = viewers.get(inventory(fact.target()));
            if (other != null && !other.equals(player)) flush(other);
            // Never split a single swap, a click spanning both halves of a chest, or an oversized click.
            if (!first.target().equals(fact.target()) || !java.util.Objects.equals(first.worldSample(), fact.worldSample())
                    || deposit != positive(fact)) compatible = false;
            cost += weight(fact);
        }

        Batch previous = batches.get(player);
        if (previous != null && (!compatible || previous.expired(nanos) || previous.menu != menu
                || previous.lastMillis > millis || previous.deposit != deposit
                || !previous.target.equals(first.target())
                || !java.util.Objects.equals(previous.sample, first.worldSample())
                || previous.totals.size() + facts.size() > Draft.MAX_FACTS
                || previous.bytes + cost > MAX_BATCH_BYTES || previous.count == Integer.MAX_VALUE)) {
            flush(player);
        }
        if (!compatible || facts.size() > Draft.MAX_FACTS || cost + Batch.BASE > Math.min(budget, MAX_BATCH_BYTES)) {
            submit(player, millis, facts);
            return;
        }
        // Under pressure, release oldest complete batches to normal admission and overload accounting.
        while (bytes + cost + (batches.containsKey(player) ? 0 : Batch.BASE) > budget) {
            flush(batches.firstEntry().getKey());
        }
        Batch batch = batches.computeIfAbsent(player, id -> {
            viewers.put(inventory(first.target()), id);
            bytes += Batch.BASE;
            return new Batch(menu, first, millis, nanos);
        });
        for (Fact fact : facts) {
            var amount = (Amount) fact.change();
            if (!batch.totals.containsKey(amount.resource())) {
                int weight = weight(fact);
                bytes += weight;
                batch.bytes += weight;
            }
            batch.totals.merge(amount.resource(), amount.signedDelta(), Math::addExact);
        }
        batch.lastMillis = millis;
        batch.count++;
        clicks++;
    }

    private static boolean positive(Fact fact) {
        return ((Amount) fact.change()).signedDelta() > 0;
    }

    // The same entity can move. A different viewer must still end the previous viewer's run.
    private static Object inventory(Target target) {
        var ref = target.object();
        return ref.id() == null ? ref.position() : ref.id();
    }

    // Conservative upper bound for the fixed fields plus variable text of ItemEndpoint.stock.
    private static int weight(Fact fact) {
        var ref = fact.target().object();
        var item = ((Amount) fact.change()).resource();
        var pos = ref.position();
        int chars = length(ref.id()) + length(ref.model()) + length(fact.target().part())
                + pos.dimension().length() + pos.scheme().length() + pos.instance().length()
                + length(item.variant()) + item.key().length();
        if (fact.worldSample() != null) chars += fact.worldSample().dimension().length();
        return 1536 + 3 * chars;
    }

    private static int length(String value) { return value == null ? 0 : value.length(); }

    private static Draft draft(UUID player, long millis) {
        return Draft.at(Instant.ofEpochMilli(millis)).sourceMod("minecraft")
                .executor(Ref.player(player.toString()), Evidence.DIRECT);
    }

    private void submit(UUID player, long millis, List<Fact> facts) {
        var draft = draft(player, millis);
        facts.forEach(draft::add);
        writer.trySubmit(draft);
    }

    public void tick() {
        expire(System.nanoTime());
    }

    void expire(long nanos) {
        while (!batches.isEmpty() && batches.firstEntry().getValue().expired(nanos)) {
            flush(batches.firstEntry().getKey());
        }
    }

    public void drain() {
        while (!batches.isEmpty()) flush(batches.firstEntry().getKey());
    }

    public void flush(UUID player) {
        if (batches.containsKey(player)) publish(player, null);
    }

    private void publish(UUID player, CompletableFuture<Void> receipt) {
        var batch = batches.remove(player);
        viewers.remove(inventory(batch.target));
        bytes -= batch.bytes;
        clicks -= batch.count;
        var draft = draft(player, batch.lastMillis);
        if (batch.count > 1) draft.aggregateSince(Instant.ofEpochMilli(batch.firstMillis), batch.count);
        batch.totals.forEach((item, delta) -> draft.add(Fact.amount(batch.target, item, "item", delta,
                Measure.STOCK, Basis.BEFORE_AFTER).withWorldSample(batch.sample)));
        if (receipt == null) {
            writer.trySubmit(draft);
            return;
        }
        var admission = writer.trySubmit(draft, result -> {
            if (result == CommitResult.COMMITTED || result == CommitResult.ALREADY_COMMITTED) receipt.complete(null);
            else receipt.completeExceptionally(new IllegalStateException("Container commit: " + result));
        });
        if (!(admission instanceof Admission.Accepted)) {
            receipt.completeExceptionally(new IllegalStateException("Container admission: " + admission));
        }
    }

    /** Only a new, relevant command query can end a window. Keep existing cursor snapshots stable. */
    public CompletableFuture<Void> beforeQuery(Query query, Set<String> dimensions) {
        if (batches.isEmpty() || query.cursor() != null || query.key() != null
                || query.sourceMod() != null && !"minecraft".equals(query.sourceMod())
                || query.tag() != null || !matchesType(query)) return completedFuture(null);
        var matching = new ArrayList<UUID>();
        batches.forEach((id, batch) -> {
            var pos = batch.target.object().position();
            if (dimensions != null && !dimensions.contains(pos.dimension())) return;
            if (query.actorId() != null && !id.toString().equals(query.actorId())) return;
            if (query.objectKind() != null && !query.objectKind().equals(batch.target.object().kind())) return;
            if (query.position() != null && !query.position().equals(pos)
                    && !(query.incident() && query.position().equals(batch.sample))) return;
            if (query.fromMillis() != null && batch.lastMillis < query.fromMillis()) return;
            if (query.untilMillis() != null && batch.lastMillis >= query.untilMillis()) return;
            matching.add(id);
        });
        var receipts = new CompletableFuture<?>[matching.size()];
        for (int i = 0; i < matching.size(); i++) {
            var receipt = new CompletableFuture<Void>();
            receipts[i] = receipt;
            publish(matching.get(i), receipt);
        }
        return CompletableFuture.allOf(receipts);
    }

    private static boolean matchesType(Query q) {
        String type = Action.CONTAINER.type().key();
        if (q.typeKey() != null && !type.equals(q.typeKey())) return false;
        return q.types().group() == null || q.types().group().contains(type) != q.types().exclude();
    }

    private final class Batch {
        static final int BASE = 1536;
        final int menu;
        final Target target;
        final Position sample;
        final boolean deposit;
        final long firstMillis, openedNanos;
        final Map<Resource, Long> totals = new LinkedHashMap<>();
        int count;
        int bytes = BASE;
        long lastMillis;

        Batch(int menu, Fact first, long millis, long nanos) {
            this.menu = menu;
            this.target = first.target();
            this.sample = first.worldSample();
            this.deposit = positive(first);
            this.firstMillis = millis;
            this.openedNanos = nanos;
        }

        boolean expired(long now) {
            return now - openedNanos >= windowNanos;
        }
    }
}
