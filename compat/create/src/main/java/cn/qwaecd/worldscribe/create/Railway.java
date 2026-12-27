package cn.qwaecd.worldscribe.create;

import cn.qwaecd.worldscribe.api.Fact;
import cn.qwaecd.worldscribe.api.Ref;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;
import cn.qwaecd.worldscribe.create.CreateEvents.Action;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.station.GlobalStation;
import com.simibubi.create.content.trains.station.StationBlockEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static cn.qwaecd.worldscribe.create.CreateEvents.*;

public final class Railway {
    private Railway() {}

    private static Map<String, String> trainSettings(Train train) {
        var result = new LinkedHashMap<String, String>();
        result.put("train_name", train.name.getString());
        result.put("train_icon", train.icon.getId().toString());
        result.put("map_color", Integer.toString(train.mapColorIndex));
        return result;
    }

    private static Map<String, String> stationSettings(StationBlockEntity block, GlobalStation station) {
        var result = new LinkedHashMap<String, String>();
        if (station != null) result.put("station_name", station.name);
        result.put("door_control", block.doorControls.mode.name());
        result.put("assembly_mode", Boolean.toString(block.isAssembling()));
        return result;
    }

    // TrainEditPacket identifies a global train, without an authoritative block position.
    public static Runnable train(Player player, UUID id) {
        if (player == null || !(player.level() instanceof ServerLevel level) || !online(player, level)) return null;
        Train train = Create.RAILWAYS.trains.get(id);
        if (train == null) return null;
        var before = trainSettings(train);
        var target = new Ref("train", id.toString(), "create:train", null);
        return () -> {
            if (Create.RAILWAYS.trains.get(id) == train)
                submit(level, Action.TRAIN_EDIT, player, Changes.settings(target, null, before, trainSettings(train)));
        };
    }

    // A train and its station can both change in one packet. Submit them under a single event key.
    public static Runnable station(Player player, StationBlockEntity block, boolean assembling) {
        if (!(block.getLevel() instanceof ServerLevel level) || !online(player, level)) return null;
        var pos = block.getBlockPos();
        var location = capture(level, pos);
        var target = Ref.block(location.primary(), model(block.getBlockState()));
        var station = block.getStation();
        var before = stationSettings(block, station);
        var old = station == null ? null : station.getPresentTrain();
        boolean registered = old != null && Create.RAILWAYS.trains.get(old.id) == old;
        return () -> {
            var type = Action.STATION_EDIT;
            var facts = new ArrayList<Fact>();
            if (registered && !Create.RAILWAYS.trains.containsKey(old.id)) {
                type = Action.TRAIN_DISASSEMBLE;
                facts.add(presence(location, old, false));
            }
            if (!block.isRemoved() && level.isLoaded(pos) && level.getBlockEntity(pos) == block) {
                var current = block.getStation();
                var next = current == null ? null : current.getPresentTrain();
                if (assembling && old == null && next != null && Create.RAILWAYS.trains.get(next.id) == next) {
                    type = Action.TRAIN_ASSEMBLE;
                    facts.add(presence(location, next, true));
                }
                facts.addAll(Changes.settings(target, location.worldSample(), before, stationSettings(block, current)));
            }
            submit(level, type, player, facts);
        };
    }

    private static Fact presence(BlockLocation location, Train train, boolean added) {
        return Changes.presence(location, "train", train.id.toString(), "create:train",
                train.name.getString() + " carriages=" + train.carriages.size(), added);
    }
}
