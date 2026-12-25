package cn.qwaecd.worldscribe.api;

/** The scope and producer are assigned by the host, never by a submitted draft. */
public record EventKey(String scope, String producer, String eventId) {}
