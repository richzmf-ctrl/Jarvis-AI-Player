package com.zmftechnologies.marvelai.engines.language;

/** A validated gameplay intent. Language never becomes code: only these enumerated actions exist. */
public record Intent(Type type, String argument) {
	public enum Type {
		BECOME_HERO, GOD_EMPEROR, UNLOCK_ALL_POWERS, RESEARCH_POWERS, BUILD, GATHER_CORES, GATHER_RESOURCE,
		PROTECT, HELP_VILLAGE, FIND_EQUIPMENT, AUTONOMOUS, MANUAL_CONTROL, FOLLOW_ME, STOP, CHAT
	}
	public static Intent of(Type t) { return new Intent(t, ""); }
}
