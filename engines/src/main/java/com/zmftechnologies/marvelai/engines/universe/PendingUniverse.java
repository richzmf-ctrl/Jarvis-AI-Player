package com.zmftechnologies.marvelai.engines.universe;


import java.util.ArrayList;
import java.util.List;

/** Written by the Windows launcher's "Create AI SMP" wizard as zmf-marvel/next-universe.json; applied to the next new world. */
public final class PendingUniverse {
	public String name = "My Universe";
	public String template = "original_survival";
	public String mode = "SURVIVAL";
	public int population = 5;
	public boolean godEmperorAtStart = false;
	public String userHero = "";
	public String performancePreset = "PERFORMANCE";
	public List<CharacterProfile> characters = new ArrayList<>();
	public UniverseState.Rules rules = new UniverseState.Rules();
}
