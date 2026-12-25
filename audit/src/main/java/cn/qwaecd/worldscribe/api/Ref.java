package cn.qwaecd.worldscribe.api;

/** A reference needs an ID, a cell, or both. A model alone is not an identity. */
public record Ref(String kind, String id, String model, Position position) {
    public static Ref player(String id) {
        return new Ref("player", id, null, null);
    }

    public static Ref block(Position position, String model) {
        return new Ref("block", null, model, position);
    }
}
