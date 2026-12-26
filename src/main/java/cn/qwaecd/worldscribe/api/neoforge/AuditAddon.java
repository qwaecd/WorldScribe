package cn.qwaecd.worldscribe.api.neoforge;

import cn.qwaecd.worldscribe.api.AuditRegistry;
import cn.qwaecd.worldscribe.api.AuditSession;
import net.minecraft.server.MinecraftServer;

import java.util.function.Consumer;

/** Accessible during mod construction only. Keep the returned setting handles across saves. */
public interface AuditAddon extends AuditRegistry {
    Settings forMod(String sourceMod);
    void registerResolver(String scheme, BlockResolver resolver);
    void onReady(Consumer<Session> callback);
    void onClosing(Consumer<Session> callback);

    record Session(MinecraftServer server, AuditSession audit) {}

    interface Settings {
        BlockSetting<Integer> intSetting(String key, String name, String unit);
        BlockSetting<Boolean> booleanSetting(String key, String name);
        BlockSetting<String> keySetting(String key, String name);
    }
}
