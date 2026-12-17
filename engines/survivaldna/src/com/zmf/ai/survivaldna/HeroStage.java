package com.zmf.ai.survivaldna;

public enum HeroStage {
    ORIGIN("Gather basic resources, food and shelter; craft initial equipment"),
    TRAINING("Improve tools and prepare specialised combat equipment"),
    IDENTITY("Obtain character-specific weapons and armour"),
    POWERS("Obtain the closest available abilities"),
    HEADQUARTERS("Establish and build the hero's permanent base"),
    AVENGER("Maintain the complete loadout and supplies; take on missions"),
    EVOLUTION("Detect superior equipment, upgrade the base, keep improving");

    public final String description;
    HeroStage(String d) { description = d; }

    public static HeroStage parse(String s) {
        for (HeroStage h : values()) if (h.name().equalsIgnoreCase(s)) return h;
        return ORIGIN;
    }
}
