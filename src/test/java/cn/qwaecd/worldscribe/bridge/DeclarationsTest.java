package cn.qwaecd.worldscribe.bridge;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.core.Registry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DeclarationsTest {
    @Test void unchangedIsDecidedBeforeAnyContactWithTheGameOrSession() {
        var addon = new Declarations("test");
        var fields = addon.forMod("other");
        var n = fields.intSetting("test:n", "转速", "RPM");
        var b = fields.booleanSetting("test:b", "开关");
        var k = fields.keySetting("test:k", "模式");
        addon.seal();
        assertInstanceOf(Admission.Unchanged.class, n.changed(null, null, null, 900, 900));
        assertInstanceOf(Admission.Unchanged.class, b.changed(null, null, null, true, true));
        assertInstanceOf(Admission.Unchanged.class, k.changed(null, null, null, "a:b", new String("a:b")));
        assertThrows(IllegalStateException.class, () -> fields.keySetting("test:x", "late"));
        assertThrows(IllegalStateException.class, () -> addon.onReady(s -> {}));
        assertThrows(IllegalStateException.class, () -> addon.use("test:n", 1));
        assertThrows(IllegalStateException.class, () -> addon.registerResolver("test:r", (l,p) -> null));
        var registry = new Registry();
        Addons.register(registry, List.of(addon));
        assertEquals(3, registry.freeze().size());
        for (var def : registry.freeze()) assertEquals(List.of("worldscribe:block_setting"), def.tags());
        assertEquals("RPM", registry.freeze().getFirst().unit());
    }

    @Test void duplicateOwnerOrTypeCannotWinByLoadingFirstOrLast() {
        for (boolean reverse : List.of(false, true)) {
            var a = new Declarations("a");
            var b = new Declarations("a");
            var other = new Declarations("b");
            a.define("a:x", 1, "one");
            b.define("a:x", 1, "two");
            other.define("b:x", 1, "ok");
            a.seal();
            b.seal();
            other.seal();
            var registry = new Registry();
            var inputs = List.of(a, other, b);
            Addons.register(registry, reverse ? inputs.reversed() : inputs);
            assertEquals(List.of("b:x"), registry.freeze().stream().map(TypeDef::key).toList());
        }
        var bad = new Declarations("bad");
        bad.define("bad:x", 1, "one");
        bad.define("bad:x", 1, "two");
        bad.seal();
        var registry = new Registry();
        Addons.register(registry, List.of(bad));
        assertTrue(registry.freeze().isEmpty());
    }

    @Test void foreignNamespaceDoesNotInvalidateBuiltinOrAllowPartialRegistration() {
        var reg = new Registry();
        var builtin = reg.define("worldscribe", "worldscribe:block_break", 1, "破坏");
        var foreign = new Declarations("other");
        foreign.define("other:x", 1, "x");
        foreign.define(builtin);
        foreign.seal();
        Addons.register(reg, List.of(foreign));
        assertEquals(List.of(builtin), reg.freeze());
        assertThrows(IllegalStateException.class, () -> reg.use("other", builtin.key(), 1));
    }
}
