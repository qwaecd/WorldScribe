package cn.qwaecd.worldscribe.api;

public sealed interface Change permits State, Amount, Occurrence {}
