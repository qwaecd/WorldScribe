package net.neoforged.fml.config;

import com.electronwill.nightconfig.core.CommentedConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** FML's sealed config interface has a package-private in-memory implementation. */
public final class ConfigFixture {
    private ConfigFixture() {}

    public static void load(ModConfigSpec spec, CommentedConfig config) {
        spec.correct(config);
        spec.acceptConfig(new LoadedConfig(config, null, null));
    }
}
