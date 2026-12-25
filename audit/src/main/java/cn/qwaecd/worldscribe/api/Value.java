package cn.qwaecd.worldscribe.api;

/** Distinguish unknown or absent data from literal text with the same spelling. */
public record Value(Kind kind, String text) {
    public enum Kind { TEXT, KEY, INTEGER, BOOLEAN, ABSENT, UNKNOWN }

    public static final Value ABSENT = new Value(Kind.ABSENT, null);
    public static final Value UNKNOWN = new Value(Kind.UNKNOWN, null);

    public static Value of(String value) {
        return new Value(Kind.TEXT, value);
    }

    public static Value of(long value) {
        return new Value(Kind.INTEGER, Long.toString(value));
    }

    public static Value of(boolean value) {
        return new Value(Kind.BOOLEAN, Boolean.toString(value));
    }
}
