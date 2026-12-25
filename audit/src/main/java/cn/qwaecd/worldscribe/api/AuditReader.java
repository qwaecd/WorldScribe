package cn.qwaecd.worldscribe.api;

import java.util.Optional;
import java.util.concurrent.CompletionStage;

@FunctionalInterface
public interface AuditReader {
    CompletionStage<Page> find(Query query);

    default CompletionStage<Optional<EventView>> get(EventKey key) {
        return find(Query.all().key(key).limit(1)).thenApply(page -> page.events().stream().findFirst());
    }
}
