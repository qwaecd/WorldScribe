package cn.qwaecd.worldscribe.api;

public record Target(Ref object, String facet, Ref subject, String part) {
    public static Target of(Ref object, String facet) {
        return new Target(object, facet, null, null);
    }

    public Target subject(Ref member) {
        return new Target(object, facet, member, part);
    }
}
