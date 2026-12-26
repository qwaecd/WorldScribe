package cn.qwaecd.worldscribe.api;

/** The optional historical projection never changes the identity of the primary cell. */
public record Fact(Target target, Basis basis, Change change, Position worldSample) {
    public Fact withWorldSample(Position sample) {
        return new Fact(target, basis, change, sample);
    }

    public static Fact block(Position cell, String model, String before, String after) {
        return state(Target.of(Ref.block(cell, model), "worldscribe:block_state"),
                Value.of(before), Value.of(after), Basis.BEFORE_AFTER);
    }

    public static Fact state(Target target, Value before, Value after, Basis basis) {
        return new Fact(target, basis, new State(before, after), null);
    }

    public static Fact occurrence(Target target, Basis basis) {
        return new Fact(target, basis, new Occurrence(), null);
    }

    public static Fact amount(Target target, Resource resource, String unit, long delta,
                              Measure measure, Basis basis) {
        return new Fact(target, basis, new Amount(resource, unit, delta, measure, null), null);
    }
}
