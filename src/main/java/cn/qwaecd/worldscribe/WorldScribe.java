package cn.qwaecd.worldscribe;

import org.slf4j.Logger;

import com.mojang.logging.LogUtils;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;

@Mod(WorldScribe.MODID)
public class WorldScribe {
    public static final String MODID = "worldscribe";
    public static final Logger LOGGER = LogUtils.getLogger();

    public WorldScribe(IEventBus modEventBus, ModContainer modContainer) {
    }
}
