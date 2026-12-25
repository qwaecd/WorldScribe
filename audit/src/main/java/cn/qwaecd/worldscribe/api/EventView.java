package cn.qwaecd.worldscribe.api;

import java.util.List;

/** Matched ordinals refer to the visible facts, starting at zero. */
public record EventView(AuditEvent event, List<Integer> matchedFactOrdinals) {
    public EventView {
        matchedFactOrdinals = List.copyOf(matchedFactOrdinals);
    }
}
