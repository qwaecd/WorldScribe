package cn.qwaecd.worldscribe.api;

import java.util.List;

/** The next cursor is null on the final page. */
public record Page(List<EventView> events, Cursor next) {
    public Page {
        events = List.copyOf(events);
    }
}
