package cn.qwaecd.worldscribe.core;

import cn.qwaecd.worldscribe.api.TypeDef;

import cn.qwaecd.worldscribe.api.TypeRef;
import java.util.*;

/**
 * Process-scoped type declarations. Only the host can associate a producer with a definition.
 * Loading finishes before opening a server. Existing handles are checked against this frozen set.
 */
public final class Registry {
    private final Map<TypeRef, TypeDef> definitions = new LinkedHashMap<>();
    private final Map<String, Set<TypeRef>> grants = new HashMap<>();
    private final Set<TypeRef> conflicts = new HashSet<>();
    private boolean frozen;

    public synchronized TypeDef define(String producer, String key, int revision, String name) {
        return define(producer, new TypeDef(key, revision, name, List.of(), null));
    }

    public synchronized TypeDef define(String producer, TypeDef type) {
        requireOpen();
        Validation.type(type);
        TypeRef id = new TypeRef(type.key(), type.revision());
        String owner = type.key().substring(0, type.key().indexOf(':'));
        if (!owner.equals(producer)) {
            throw new IllegalArgumentException(producer + " cannot define " + id + " owned by " + owner);
        }
        if (conflicts.contains(id) || definitions.putIfAbsent(id, type) != null) {
            definitions.remove(id);
            conflicts.add(id);
            throw new IllegalArgumentException("Duplicate declaration " + id
                    + " by " + owner + " and " + producer + ", both definitions disabled");
        }
        grants.computeIfAbsent(producer, key -> new HashSet<>()).add(id);
        return type;
    }

    /** Reuse an already registered definition with permission granted by the host. */
    public synchronized TypeDef use(String producer, String key, int revision) {
        requireOpen();
        Validation.producer(producer);
        TypeRef id = new TypeRef(key, revision);
        TypeDef type = definitions.get(id);
        if (type == null) throw new IllegalArgumentException("Unavailable type " + id);
        grants.computeIfAbsent(producer, unused -> new HashSet<>()).add(id);
        return type;
    }

    public synchronized List<TypeDef> freeze() {
        frozen = true;
        return List.copyOf(definitions.values());
    }

    synchronized TypeDef resolve(String producer, TypeRef id) {
        TypeDef type = definitions.get(id);
        if (type == null || !grants.getOrDefault(producer, Set.of()).contains(id)) {
            throw new IllegalArgumentException("Producer " + producer + " cannot use " + id);
        }
        return type;
    }

    synchronized void requireGrant(String producer, TypeDef type) {
        TypeRef id = new TypeRef(type.key(), type.revision());
        if (!type.equals(resolve(producer, id))) {
            throw new IllegalArgumentException("Producer " + producer + " cannot use " + id);
        }
    }

    private void requireOpen() {
        if (frozen) throw new IllegalStateException("Type registry is frozen");
    }
}
