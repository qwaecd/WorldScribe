package cn.qwaecd.worldscribe.api;

/** A versioned name. Only a session granted this type can bind it. */
public record TypeRef(String key, int revision) {}
