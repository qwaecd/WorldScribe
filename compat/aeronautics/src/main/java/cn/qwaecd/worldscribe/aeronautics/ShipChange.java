package cn.qwaecd.worldscribe.aeronautics;

import cn.qwaecd.worldscribe.api.*;
import cn.qwaecd.worldscribe.api.neoforge.BlockLocation;

import java.time.Instant;
import java.util.UUID;

enum ShipChange {
    ASSEMBLE("assemble", "飞船装配"),
    DISASSEMBLE("disassemble", "飞船拆卸"),
    SPLIT("split", "飞船分裂"),
    MERGE("merge", "飞船合并"),
    IMPACT("impact", "碰撞破坏"),
    RENAME("rename", "铭牌改名"),
    LOCK("lock", "物理法杖锁定"),
    DRAG("drag", "法杖开始拖拽"),
    TRAIL("trail", "飞船位移采样");

    final String key;
    final String label;

    ShipChange(String key, String label) {
        this.key = AirAudit.ID + ":" + key;
        this.label = label;
    }

    static ShipChange transition(Position from, Position to, boolean assembly) {
        if (!from.dimension().equals(to.dimension()) || from.instance().equals(to.instance())) return null;
        if (assembly && !to.isWorld()) return from.isWorld() ? ASSEMBLE : SPLIT;
        if (!assembly && !from.isWorld()) return to.isWorld() ? DISASSEMBLE : MERGE;
        return null;
    }

    // Two searchable endpoints, one operation. Never transfer another ship's history to a new UUID.
    Draft moved(BlockLocation from, BlockLocation to, UUID player) {
        boolean assembly = this == ASSEMBLE || this == SPLIT;
        var draft = Draft.at(UUID.randomUUID().toString(), Instant.now()).sourceMod(assembly ? "sable" : "simulated");
        if (player != null) draft.executor(Ref.player(player.toString()), Evidence.DIRECT);
        String moved = (assembly ? to : from).primary().instance();
        draft.add(endpoint(from, moved, "origin"));
        draft.add(endpoint(to, moved, "destination"));
        return draft;
    }

    private Fact endpoint(BlockLocation location, String moved, String part) {
        var position = location.primary();
        var object = new Ref("ship", position.isWorld() ? moved : position.instance(), null, position);
        return Fact.occurrence(new Target(object, key, null, part), Basis.CONFIRMED)
                .withWorldSample(location.worldSample());
    }
}
