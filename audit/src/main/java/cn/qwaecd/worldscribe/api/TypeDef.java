package cn.qwaecd.worldscribe.api;

import java.util.List;

/** A historical definition travels with each read event, even after an addon is removed. */
public record TypeDef(String key, int revision, String fallbackName, List<String> tags, String unit) {
    public TypeDef {
        tags = List.copyOf(tags);
    }
}
