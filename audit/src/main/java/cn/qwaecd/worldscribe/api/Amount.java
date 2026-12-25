package cn.qwaecd.worldscribe.api;

/** A movement number pairs two proven opposite STOCK changes within one event. */
public record Amount(Resource resource, String unit, long signedDelta, Measure measure,
                     Integer movementNo) implements Change {}
