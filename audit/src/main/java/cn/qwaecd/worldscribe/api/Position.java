package cn.qwaecd.worldscribe.api;

/** A world cell or a local cell within a versioned coordinate scheme and stable instance. */
public record Position(String dimension, String scheme, String instance, int x, int y, int z) {
    public static final String WORLD = "worldscribe:world";

    public static Position world(String dimension, int x, int y, int z) {
        return new Position(dimension, WORLD, "", x, y, z);
    }

    public boolean isWorld() {
        return WORLD.equals(scheme);
    }
}
