package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.EventKey;
import cn.qwaecd.worldscribe.api.Query;

import java.util.LinkedHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Keep only bounded, connection-local keys. No player, event payload or user text in a click command. */
final class Browser {
    private final LinkedHashMap<Long, EventKey> links = new LinkedHashMap<>();
    private long sequence = ThreadLocalRandom.current().nextLong(1L << 48);
    long request;
    int number;
    Query next;

    long start(int page) {
        number = page;
        next = null;
        return request = ++sequence;
    }

    long link(EventKey key) {
        if (links.size() == 100) links.pollFirstEntry();
        links.put(++sequence, key);
        return sequence;
    }

    EventKey key(long link) {
        return links.get(link);
    }
}
