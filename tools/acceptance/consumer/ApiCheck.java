package acceptance;

import cn.qwaecd.worldscribe.api.TypeDef;
import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;

import java.util.List;

/** Only the host JAR is on javac's classpath. Never packaged into the mod. */
public final class ApiCheck {
    public static final Class<?> PLATFORM = WorldScribeApi.class;
    public static final TypeDef TYPE = new TypeDef("sample:test", 1, "Test", List.of(), null);
}
