package cn.qwaecd.worldscribe.api;

import java.util.Arrays;
import java.util.Objects;

public record Payload(String codec, int version, byte[] bytes) {
    public Payload {
        bytes = bytes.clone();
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }

    public int size() {
        return bytes.length;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof Payload other && Objects.equals(codec, other.codec)
                && version == other.version && Arrays.equals(bytes, other.bytes);
    }

    @Override
    public int hashCode() {
        return Objects.hash(codec, version, Arrays.hashCode(bytes));
    }
}
