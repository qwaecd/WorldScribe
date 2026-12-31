package cn.qwaecd.worldscribe;

import cn.qwaecd.worldscribe.bootstrap.ServerAudits;
import cn.qwaecd.worldscribe.bridge.Gameplay;
import cn.qwaecd.worldscribe.command.AuditCommands;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.InterModProcessEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

@Mod(WorldScribe.MODID)
public final class WorldScribe {
    public static final String MODID = "worldscribe";

    public WorldScribe(IEventBus modBus) {
        modBus.addListener((InterModProcessEvent event) -> ServerAudits.collectAddons());
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(ServerAudits::start);
        bus.addListener(ServerAudits::tick);
        bus.addListener(ServerAudits::stop);
        bus.addListener((ServerStoppedEvent event) -> ServerAudits.close(event.getServer()));
        bus.addListener(AuditCommands::register);
        bus.addListener((PlayerContainerEvent.Open event) -> Gameplay.endContainer(event.getEntity()));
        bus.addListener((PlayerContainerEvent.Close event) -> Gameplay.endContainer(event.getEntity()));
        bus.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> Gameplay.endContainer(event.getEntity()));
    }
}
