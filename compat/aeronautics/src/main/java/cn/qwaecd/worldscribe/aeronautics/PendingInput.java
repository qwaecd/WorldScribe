package cn.qwaecd.worldscribe.aeronautics;

import java.util.UUID;

/** Lives on one steering wheel. Never copied to NBT or carried over to a replacement block. */
public interface PendingInput {
    void wsAir$input(UUID actor, float angle);
}
