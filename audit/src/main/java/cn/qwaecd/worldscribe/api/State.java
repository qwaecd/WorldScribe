package cn.qwaecd.worldscribe.api;

public record State(Value before, Value after) implements Change {}
