package cn.qwaecd.worldscribe.api;

import java.util.List;

/** Collect declarations at load time. Binding is per server, after all definitions are known. */
public interface AuditRegistry {
    TypeRef define(TypeDef type);
    TypeRef use(String key, int revision);

    default TypeRef define(String key, int revision, String name) {
        return define(new TypeDef(key, revision, name, List.of(), null));
    }
}
