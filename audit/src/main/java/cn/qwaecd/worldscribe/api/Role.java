package cn.qwaecd.worldscribe.api;

/** The affected member belongs to Target.subject, not to the set of actors. */
public record Role(String key, Ref who, Evidence evidence, Ref relatedTo) {}
