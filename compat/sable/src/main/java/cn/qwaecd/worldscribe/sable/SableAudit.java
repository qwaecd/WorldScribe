package cn.qwaecd.worldscribe.sable;

import cn.qwaecd.worldscribe.api.neoforge.WorldScribeApi;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod("ws_sable")
public final class SableAudit {
    public SableAudit(IEventBus bus, ModContainer self) {
        WorldScribeApi.attach(bus, self).registerResolver("ws_sable:plot_center_v1", PlotResolver::resolve);
    }
}
