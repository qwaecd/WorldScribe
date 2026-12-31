package cn.qwaecd.worldscribe.command;

import cn.qwaecd.worldscribe.api.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Render only the public, already permission-filtered view. No registry or addon is needed. */
final class HistoryText {
    private HistoryText() {}

    static List<String> render(EventView view, boolean expand) {
        var e = view.event();
        String actors = e.roles().stream()
                .filter(r -> expand || r.key().equals("executor"))
                .map(r -> r.key() + "=" + ref(r.who()) + (r.evidence() == Evidence.DIRECT ? "" : " (推断)"))
                .collect(Collectors.joining(" "));
        if (actors.isEmpty()) actors = "执行者未知";
        var lines = new ArrayList<String>();
        String header = Instant.ofEpochMilli(e.occurredMillis()) + " " + e.type().fallbackName()
                + " " + e.type().key() + "@" + e.type().revision() + " " + actors
                + " · " + e.key().producer() + " " + e.key().eventId();
        if (e.aggregation() != null) {
            header += " aggregationStart=" + Instant.ofEpochMilli(e.aggregation().startMillis())
                    + " operationCount=" + e.aggregation().operationCount();
        }
        if (expand) {
            lines.add(header + " source=" + e.sourceMod());
            for (int i = 0; i < e.facts().size(); i++) {
                lines.add((view.matchedFactOrdinals().contains(i) ? "* " : "  ") + fact(e, i));
            }
        } else {
            int first = view.matchedFactOrdinals().getFirst();
            lines.add(header + " · " + fact(e, first)
                    + (e.facts().size() > 1 ? " (" + e.facts().size() + " 项)" : ""));
        }
        return lines;
    }

    static String fact(AuditEvent e, int ordinal) {
        Fact f = e.facts().get(ordinal);
        Target t = f.target();
        String unit = e.type().unit() == null ? "" : " " + e.type().unit();
        var pos = t.object().position();
        String sample = pos == null || pos.isWorld() ? "" : f.worldSample() == null
                ? " [无事发地样本]" : " [事发地 " + cell(f.worldSample()) + "]";
        return ref(t.object()) + sample + (t.subject() == null ? "" : " / " + ref(t.subject()))
                + (t.part() == null ? "" : " [" + t.part() + "]") + " " +
                switch (f.change()) {
                    case State state -> value(state.before()) + " → " + value(state.after()) + unit;
                    case Amount a -> a.resource().key()
                            + (a.resource().variant() == null ? "" : " [" + a.resource().variant() + "]")
                            + " " + a.signedDelta() + " " + a.unit() + " " + a.measure();
                    case Occurrence ignored -> "已发生";
                };
    }

    private static String value(Value v) {
        if (v.text() == null) return v.kind().name();
        return v.text().isEmpty() ? "\"\"" : v.text().replace("\n", "\\n").replace("\r", "\\r");
    }

    static String ref(Ref ref) {
        Position p = ref.position();
        String name = ref.id() != null ? ref.id() : ref.model() != null ? ref.model() : ref.kind();
        if (ref.id() != null && ref.model() != null) name = ref.model() + " " + name;
        if (p == null) return name;
        return name + " " + cell(p);
    }

    static String cell(Position p) {
        return p.dimension() + (p.isWorld() ? "" : "/" + p.scheme() + "/" + p.instance())
                + " (" + p.x() + "," + p.y() + "," + p.z() + ")";
    }
}
